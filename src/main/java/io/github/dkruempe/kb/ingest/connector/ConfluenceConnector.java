package io.github.dkruempe.kb.ingest.connector;

import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Confluence Data Center / Server connector using REST API v1.
 *
 * <p>Incremental runs use CQL ({@code lastmodified >= ...}) for bodies, but always
 * do a cheap metadata sweep of all page ids so deletions are still detected.
 * Tokens are read from an environment variable (or system property) named by
 * {@code configJson.tokenEnv}; they never enter Derby or logs.</p>
 */
@Component
public class ConfluenceConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(ConfluenceConnector.class);
    private static final String STORAGE_MIME = "application/vnd.confluence.storage+xml";
    private static final DateTimeFormatter CQL_DATE = DateTimeFormatter.ISO_LOCAL_DATE
            .withZone(ZoneOffset.UTC);
    private static final int MAX_PAGES = 10_000;
    private static final int MAX_REDIRECTS = 5;
    private static final long MAX_BODY_BYTES = 64L * 1024 * 1024;

    private final SourceConfigCodec configCodec;
    private final ObjectMapper json;
    private final HttpClient http;
    private final Map<String, RawDocument> bodyCache = new ConcurrentHashMap<>();
    private volatile boolean cleartextWarned;

    public ConfluenceConnector(SourceConfigCodec configCodec, ObjectMapper json) {
        this.configCodec = configCodec;
        this.json = json;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                // Redirects are resolved manually so a cross-origin or
                // scheme-changing hop can be rejected without a request.
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
    }

    @Override
    public SourceKind kind() {
        return SourceKind.CONFLUENCE;
    }

    @Override
    public synchronized Discovery discover(SourceRecord source) {
        SourceConfig config = configCodec.parse(source.configJson());
        String base = baseUrl(source);
        String token = tokenIfNeeded(config);
        warnOnCleartextCredentials(source, base, config);
        String spaceKey = require(config.spaceKey(), "configJson.spaceKey is required for Confluence");
        bodyCache.clear();

        String metadataUrl = base + "/rest/api/content?spaceKey=" + encode(spaceKey)
                + "&type=page&status=current&expand=version";
        Map<String, IngestCandidate> metadata = new LinkedHashMap<>();
        Set<String> allIds = new LinkedHashSet<>();
        for (JsonNode page : paged(base, metadataUrl, config, token)) {
            String id = page.path("id").asText();
            if (id.isBlank()) {
                continue;
            }
            allIds.add(id);
            metadata.put(id, candidate(source, config, base, page));
        }
        log.info("Confluence space '{}': {} pages upstream", spaceKey, allIds.size());

        boolean full = !config.incrementalEnabled() || source.lastSyncAt() == null;
        if (full) {
            return Discovery.complete(new ArrayList<>(metadata.values()));
        }

        String cql = cql(spaceKey, source.lastSyncAt(), config.cql());
        String searchUrl = base + "/rest/api/content/search?cql=" + encode(cql)
                + "&expand=body.storage,version,space,ancestors";
        Map<String, IngestCandidate> changed = new LinkedHashMap<>();
        for (JsonNode page : paged(base, searchUrl, config, token)) {
            String id = page.path("id").asText();
            if (id.isBlank()) {
                continue;
            }
            IngestCandidate candidate = metadata.getOrDefault(id, candidate(source, config, base, page));
            changed.put(id, candidate);
            JsonNode body = page.path("body").path("storage").path("value");
            if (!body.isMissingNode() && !body.asText().isBlank()) {
                bodyCache.put(id, new RawDocument(body.asText().getBytes(StandardCharsets.UTF_8),
                        STORAGE_MIME, candidate.uri()));
            }
        }
        log.info("Confluence space '{}': {} pages changed since {} (CQL)",
                spaceKey, changed.size(), cql);
        return Discovery.partial(new ArrayList<>(changed.values()), allIds);
    }

    @Override
    public RawDocument fetch(SourceRecord source, IngestCandidate candidate) {
        return fetch(source, candidate, null);
    }

    @Override
    public RawDocument fetch(SourceRecord source, IngestCandidate candidate,
            DocumentRecord previous) {
        RawDocument cached = bodyCache.get(candidate.externalId());
        if (cached != null) {
            return cached;
        }
        SourceConfig config = configCodec.parse(source.configJson());
        String base = baseUrl(source);
        String token = tokenIfNeeded(config);
        warnOnCleartextCredentials(source, base, config);
        String url = base + "/rest/api/content/" + encode(candidate.externalId())
                + "?expand=body.storage,version,space,ancestors";
        HttpResult result = send(base, url, config, token, previous);
        JsonNode page = result.json();
        String body = page.path("body").path("storage").path("value").asText("");
        if (body.isBlank()) {
            throw new ConnectorException("Confluence page " + candidate.externalId() + " has no storage body");
        }
        return new RawDocument(body.getBytes(StandardCharsets.UTF_8), STORAGE_MIME, candidate.uri(),
                result.etag(), result.lastModified());
    }

    private List<JsonNode> paged(String base, String url, SourceConfig config, String token) {
        List<JsonNode> results = new ArrayList<>();
        // Confluence Cloud caps limit at 100; larger values are rejected there.
        int pageSize = Math.min(100, Math.max(1, config.pageSizeOrDefault()));
        String separator = url.contains("?") ? "&" : "?";
        String next = url + separator + "limit=" + pageSize;
        Set<String> visited = new LinkedHashSet<>();
        for (int page = 0; page < MAX_PAGES; page++) {
            if (!visited.add(next)) {
                throw new ConnectorException("Confluence pagination loop detected for "
                        + HttpSupport.safeUrl(url));
            }
            JsonNode root = getJson(base, next, config, token);
            JsonNode pageResults = root.path("results");
            if (!pageResults.isArray()) {
                return results;
            }
            for (JsonNode result : pageResults) {
                results.add(result);
            }
            String nextLink = root.path("_links").path("next").asText("");
            if (!nextLink.isBlank()) {
                // Cloud returns a cursor in _links.next; follow it so pages that
                // shift during the sweep are still enumerated completely.
                next = resolveNext(base, url, nextLink);
                continue;
            }
            int size = root.path("size").asInt(pageResults.size());
            if (size == 0 || pageResults.size() < pageSize) {
                return results;
            }
            // Server/Data Center without _links.next uses start offsets.
            next = url + separator + "limit=" + pageSize + "&start=" + results.size();
        }
        // Returning a truncated ID sweep would make the caller delete documents
        // that still exist upstream; fail instead.
        throw new ConnectorException("Confluence pagination exceeded " + MAX_PAGES
                + " pages for " + HttpSupport.safeUrl(url));
    }

    /**
     * Resolves a {@code _links.next} cursor against the configured base and
     * refuses cross-origin hops, so a compromised or misconfigured instance
     * cannot redirect the token to another host.
     */
    private static String resolveNext(String base, String requestUrl, String nextLink) {
        URI baseUri;
        String candidate = nextLink.strip();
        try {
            baseUri = URI.create(base);
            if (candidate.startsWith("http://") || candidate.startsWith("https://")) {
                URI absolute = URI.create(candidate);
                if (!HttpSupport.sameOrigin(baseUri, absolute)) {
                    throw new ConnectorException("Confluence pagination link points to another "
                            + "origin: " + HttpSupport.safeUrl(candidate));
                }
                return absolute.toString();
            }
            String contextPath = baseUri.getPath();
            if (candidate.startsWith("/") && contextPath != null && !contextPath.isBlank()
                    && !"/".equals(contextPath)
                    && !candidate.startsWith(contextPath + "/")
                    && !candidate.equals(contextPath)) {
                // Some deployments omit the context path in _links.next.
                candidate = contextPath + candidate;
            }
            URI resolved = URI.create(requestUrl).resolve(candidate);
            if (!HttpSupport.sameOrigin(baseUri, resolved)) {
                throw new ConnectorException("Confluence pagination link points to another "
                        + "origin: " + HttpSupport.safeUrl(nextLink));
            }
            return resolved.toString();
        } catch (IllegalArgumentException e) {
            throw new ConnectorException("Confluence invalid pagination link: "
                    + HttpSupport.safeUrl(nextLink), e);
        }
    }

    private JsonNode getJson(String base, String url, SourceConfig config, String token) {
        return send(base, url, config, token, null).json();
    }

    private HttpResult send(String base, String url, SourceConfig config, String token,
            DocumentRecord previous) {
        URI origin;
        try {
            origin = URI.create(url);
        } catch (IllegalArgumentException e) {
            throw new ConnectorException("Confluence invalid request URL "
                    + HttpSupport.safeUrl(url), e);
        }
        String authorization = authorization(config, token);
        String ifNoneMatch = previous == null ? null : previous.etag();
        String ifModifiedSince = previous == null ? null : previous.lastModified();
        boolean conditional = notBlank(ifNoneMatch) || notBlank(ifModifiedSince);
        int lastStatus = -1;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpResponse<InputStream> response = null;
            try {
                response = sendFollowingRedirects(base, origin, config, authorization,
                        ifNoneMatch, ifModifiedSince);
                int status = response.statusCode();
                if (status == 304) {
                    HttpSupport.closeQuietly(response);
                    if (conditional) {
                        throw new NotModifiedException("Confluence page not modified: "
                                + HttpSupport.safeUrl(url));
                    }
                    throw new ConnectorException(
                            "Confluence returned HTTP 304 without conditional request for "
                                    + HttpSupport.safeUrl(url));
                }
                if (status / 100 == 2) {
                    String contentLength = header(response, "Content-Length");
                    if (contentLength != null) {
                        try {
                            long length = Long.parseLong(contentLength.strip());
                            if (length > MAX_BODY_BYTES) {
                                HttpSupport.closeQuietly(response);
                                throw new ConnectorException("Confluence response for "
                                        + HttpSupport.safeUrl(url) + " exceeds the "
                                        + MAX_BODY_BYTES + "-byte limit");
                            }
                        } catch (NumberFormatException e) {
                            // A malformed Content-Length is ignored; readBounded
                            // still enforces the limit while streaming.
                        }
                    }
                    byte[] body;
                    try (InputStream input = response.body()) {
                        body = HttpSupport.readBounded(input, MAX_BODY_BYTES,
                                "Confluence response for " + HttpSupport.safeUrl(url));
                    }
                    return new HttpResult(json.readTree(body),
                            header(response, "ETag"), header(response, "Last-Modified"));
                }
                String retryAfter = header(response, "Retry-After");
                HttpSupport.closeQuietly(response);
                if (status == 408 || status == 429 || status >= 500) {
                    lastStatus = status;
                    sleep(HttpSupport.retryAfterMillis(retryAfter, attempt));
                    continue;
                }
                if (status == 401 || status == 403) {
                    throw new ConnectorException("Confluence API " + status + " for "
                            + HttpSupport.safeUrl(url) + authHint(config));
                }
                throw new ConnectorException("Confluence API " + status + " for "
                        + HttpSupport.safeUrl(url));
            } catch (IOException e) {
                HttpSupport.closeQuietly(response);
                if (attempt == 3) {
                    // The client's own message can contain the full URI, so
                    // only the sanitized URL and the exception type are reported.
                    throw new TransientConnectorException("Confluence request failed for "
                            + HttpSupport.safeUrl(url) + " (" + e.getClass().getSimpleName() + ")", e);
                }
                sleep(500L * attempt);
            } catch (InterruptedException e) {
                HttpSupport.closeQuietly(response);
                Thread.currentThread().interrupt();
                throw new ConnectorException("Confluence request interrupted", e);
            }
        }
        throw new TransientConnectorException("Confluence request failed after retries (last HTTP status "
                + lastStatus + "): " + HttpSupport.safeUrl(url));
    }

    private HttpResponse<InputStream> sendFollowingRedirects(String base, URI origin,
            SourceConfig config, String authorization, String ifNoneMatch, String ifModifiedSince)
            throws IOException, InterruptedException {
        URI current = origin;
        // Validate the origin once before the first request.
        HttpSupport.originOf(origin);
        for (int redirects = 0;; redirects++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(current)
                    .timeout(Duration.ofSeconds(60))
                    .header("Accept", "application/json")
                    .header("User-Agent", config.userAgentOrDefault())
                    .GET();
            if (authorization != null) {
                builder.header("Authorization", authorization);
            }
            if (notBlank(ifNoneMatch)) {
                builder.header("If-None-Match", ifNoneMatch);
            }
            if (notBlank(ifModifiedSince)) {
                builder.header("If-Modified-Since", ifModifiedSince);
            }
            HttpResponse<InputStream> response = http.send(builder.build(),
                    HttpResponse.BodyHandlers.ofInputStream());
            int status = response.statusCode();
            if (status != 301 && status != 302 && status != 303 && status != 307
                    && status != 308) {
                return response;
            }
            String location = header(response, "Location");
            HttpSupport.closeQuietly(response);
            if (location == null || location.isBlank()) {
                throw new ConnectorException("Confluence redirect without Location for "
                        + HttpSupport.safeUrl(current.toString()));
            }
            if (redirects >= MAX_REDIRECTS) {
                throw new ConnectorException("Confluence exceeded " + MAX_REDIRECTS
                        + " redirects for " + HttpSupport.safeUrl(origin.toString()));
            }
            URI next;
            try {
                next = current.resolve(location.strip());
            } catch (RuntimeException e) {
                throw new ConnectorException("Confluence invalid redirect Location for "
                        + HttpSupport.safeUrl(current.toString()), e);
            }
            boolean same;
            try {
                same = HttpSupport.sameOrigin(origin, next);
            } catch (ConnectorException e) {
                throw new ConnectorException(redirectRefused(base, next), e);
            }
            if (!same) {
                throw new ConnectorException(redirectRefused(base, next));
            }
            current = next;
        }
    }

    private static String redirectRefused(String base, URI target) {
        return "Confluence refused a cross-origin or scheme-changing redirect to "
                + HttpSupport.safeUrl(target.toString())
                + "; set the configured baseUri to the HTTPS URL "
                + HttpSupport.safeUrl(base);
    }

    private static boolean notBlank(String value) {
        return value != null && !value.isBlank();
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    private IngestCandidate candidate(SourceRecord source, SourceConfig config, String base,
            JsonNode page) {
        String id = page.path("id").asText();
        String title = page.path("title").asText("Page " + id);
        String webui = page.path("_links").path("webui").asText("");
        String linkBase = page.path("_links").path("base").asText(base);
        String uri = webui.isBlank()
                ? base + "/pages/viewpage.action?pageId=" + encode(id)
                : (webui.startsWith("http") ? webui : linkBase + webui);
        String product = config.product() == null || config.product().isBlank()
                ? source.name()
                : config.product();
        return new IngestCandidate(id, uri, title, product, config.version(), config.lang(),
                STORAGE_MIME);
    }

    private static String cql(String spaceKey, Instant lastSync, String custom) {
        StringBuilder cql = new StringBuilder("space = \"")
                .append(cqlEscape(spaceKey))
                .append("\" AND type = page");
        if (lastSync != null) {
            cql.append(" AND lastmodified >= \"")
                    .append(CQL_DATE.format(lastSync.minus(Duration.ofDays(1))))
                    .append('"');
        }
        if (custom != null && !custom.isBlank()) {
            cql.append(" AND (").append(custom.strip()).append(')');
        }
        return cql.toString();
    }

    /**
     * Warns once per connector instance when credentials would cross a
     * non-loopback cleartext HTTP connection. Behavior is unchanged: the
     * request still carries the configured authorization header.
     */
    private void warnOnCleartextCredentials(SourceRecord source, String base, SourceConfig config) {
        if (cleartextWarned || !isCleartextNonLoopbackAuth(base, config.auth())) {
            return;
        }
        synchronized (this) {
            if (cleartextWarned) {
                return;
            }
            cleartextWarned = true;
            log.warn("Confluence source '{}' uses an HTTP baseUri with auth '{}'; credentials "
                            + "are sent in cleartext to {}",
                    source.name(), config.auth() == null ? "bearer" : config.auth().strip(),
                    HttpSupport.safeUrl(base));
        }
    }

    /** True when {@code auth} is enabled and {@code base} is plain HTTP off-loopback. */
    static boolean isCleartextNonLoopbackAuth(String base, String auth) {
        String mode = auth == null ? "bearer" : auth.strip().toLowerCase(Locale.ROOT);
        if ("none".equals(mode)) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(base);
        } catch (IllegalArgumentException e) {
            return false;
        }
        return "http".equalsIgnoreCase(uri.getScheme())
                && uri.getHost() != null
                && !isLoopbackHost(uri.getHost());
    }

    private static boolean isLoopbackHost(String host) {
        String value = host.toLowerCase(Locale.ROOT);
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        return "localhost".equals(value)
                || "127.0.0.1".equals(value)
                || "::1".equals(value)
                || "0:0:0:0:0:0:0:1".equals(value);
    }

    private static String authorization(SourceConfig config, String token) {
        String auth = config.auth() == null ? "bearer" : config.auth().strip().toLowerCase();
        return switch (auth) {
            case "none" -> null;
            case "bearer" -> "Bearer " + token;
            case "basic" -> {
                String username = config.username();
                if (username == null || username.isBlank()) {
                    username = property("CONFLUENCE_USER");
                }
                if (username == null || username.isBlank()) {
                    throw new ConnectorException(
                            "configJson.username is required for Confluence basic auth");
                }
                String raw = username + ":" + token;
                yield "Basic " + Base64.getEncoder().encodeToString(
                        raw.getBytes(StandardCharsets.UTF_8));
            }
            default -> throw new ConnectorException(
                    "Unsupported Confluence auth '" + config.auth() + "' (use bearer, basic or none)");
        };
    }

    private static String authHint(SourceConfig config) {
        String auth = config.auth() == null ? "bearer" : config.auth().strip().toLowerCase();
        if ("basic".equals(auth)) {
            return "; check configJson.username and the API token in " + config.tokenEnv()
                    + " (Confluence Cloud: username is the account email)";
        }
        return "; check the token in " + config.tokenEnv()
                + " (Confluence Cloud usually needs auth=basic with email + API token)";
    }

    private static String tokenIfNeeded(SourceConfig config) {
        if (config.auth() != null && "none".equalsIgnoreCase(config.auth().strip())) {
            return "";
        }
        return token(config);
    }

    private static String token(SourceConfig config) {
        String token = property(config.tokenEnv());
        if (token == null || token.isBlank()) {
            throw new ConnectorException("Confluence token not set: export " + config.tokenEnv());
        }
        return token;
    }

    private static String property(String name) {
        String value = System.getenv(name);
        if (value == null || value.isBlank()) {
            value = System.getProperty(name);
        }
        return value;
    }

    private static String baseUrl(SourceRecord source) {
        String base = source.baseUri();
        if (base == null || base.isBlank()) {
            throw new ConnectorException("Confluence source '" + source.name() + "' has no baseUri");
        }
        if (!base.startsWith("http://") && !base.startsWith("https://")) {
            throw new ConnectorException("Confluence baseUri must be http(s): "
                    + HttpSupport.safeUrl(base));
        }
        return base.endsWith("/") ? base.substring(0, base.length() - 1) : base;
    }

    private static String require(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new ConnectorException(message);
        }
        return value;
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String cqlEscape(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConnectorException("Confluence retry interrupted", e);
        }
    }

    private record HttpResult(JsonNode json, String etag, String lastModified) {
    }
}
