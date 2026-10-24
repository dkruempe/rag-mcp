package org.example.kb.ingest.connector;

import java.io.IOException;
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
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfig;
import org.example.kb.ingest.SourceConfigCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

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

    private final SourceConfigCodec configCodec;
    private final ObjectMapper json;
    private final HttpClient http;
    private final Map<String, RawDocument> bodyCache = new ConcurrentHashMap<>();

    public ConfluenceConnector(SourceConfigCodec configCodec, ObjectMapper json) {
        this.configCodec = configCodec;
        this.json = json;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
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
        String spaceKey = require(config.spaceKey(), "configJson.spaceKey is required for Confluence");
        bodyCache.clear();

        String metadataUrl = base + "/rest/api/content?spaceKey=" + encode(spaceKey)
                + "&type=page&status=current&expand=version,space,ancestors";
        Map<String, IngestCandidate> metadata = new LinkedHashMap<>();
        Set<String> allIds = new LinkedHashSet<>();
        for (JsonNode page : paged(metadataUrl, config, token)) {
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
        for (JsonNode page : paged(searchUrl, config, token)) {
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
        String url = base + "/rest/api/content/" + encode(candidate.externalId())
                + "?expand=body.storage,version,space,ancestors";
        HttpResult result = send(url, config, token, previous);
        JsonNode page = result.json();
        String body = page.path("body").path("storage").path("value").asText("");
        if (body.isBlank()) {
            throw new ConnectorException("Confluence page " + candidate.externalId() + " has no storage body");
        }
        return new RawDocument(body.getBytes(StandardCharsets.UTF_8), STORAGE_MIME, candidate.uri(),
                result.etag(), result.lastModified());
    }

    private List<JsonNode> paged(String url, SourceConfig config, String token) {
        List<JsonNode> results = new ArrayList<>();
        int pageSize = Math.min(1000, Math.max(1, config.pageSizeOrDefault()));
        int start = 0;
        for (int page = 0; page < MAX_PAGES; page++) {
            String separator = url.contains("?") ? "&" : "?";
            JsonNode root = getJson(url + separator + "limit=" + pageSize + "&start=" + start,
                    config, token);
            JsonNode pageResults = root.path("results");
            if (!pageResults.isArray()) {
                break;
            }
            for (JsonNode result : pageResults) {
                results.add(result);
            }
            int size = root.path("size").asInt(pageResults.size());
            if (size == 0 || pageResults.size() < pageSize) {
                break;
            }
            start += pageResults.size();
        }
        return results;
    }

    private JsonNode getJson(String url, SourceConfig config, String token) {
        return send(url, config, token, null).json();
    }

    private HttpResult send(String url, SourceConfig config, String token, DocumentRecord previous) {
        String authorization = authorization(config, token);
        String ifNoneMatch = previous == null ? null : previous.etag();
        String ifModifiedSince = previous == null ? null : previous.lastModified();
        boolean conditional = notBlank(ifNoneMatch) || notBlank(ifModifiedSince);
        int lastStatus = -1;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
                    .timeout(Duration.ofSeconds(60))
                    .header("Accept", "application/json")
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
            HttpRequest request = builder.build();
            try {
                HttpResponse<String> response = http.send(request, HttpResponse.BodyHandlers.ofString());
                int status = response.statusCode();
                if (status == 304) {
                    if (conditional) {
                        throw new NotModifiedException("Confluence page not modified: " + url);
                    }
                    throw new ConnectorException(
                            "Confluence returned HTTP 304 without conditional request for " + url);
                }
                if (status / 100 == 2) {
                    return new HttpResult(json.readTree(response.body()),
                            header(response, "ETag"), header(response, "Last-Modified"));
                }
                if (status == 408 || status == 429 || status >= 500) {
                    lastStatus = status;
                    sleep(retryAfterMillis(response, attempt));
                    continue;
                }
                throw new ConnectorException("Confluence API " + status + " for " + url
                        + ": " + truncate(response.body()));
            } catch (IOException e) {
                if (attempt == 3) {
                    throw new TransientConnectorException(
                            "Confluence request failed: " + e.getMessage(), e);
                }
                sleep(500L * attempt);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ConnectorException("Confluence request interrupted", e);
            }
        }
        throw new TransientConnectorException("Confluence request failed after retries (last HTTP status "
                + lastStatus + "): " + url);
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
            throw new ConnectorException("Confluence baseUri must be http(s): " + base);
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

    private static long retryAfterMillis(HttpResponse<String> response, int attempt) {
        return response.headers().firstValue("Retry-After")
                .map(value -> {
                    try {
                        return Math.max(100L, Long.parseLong(value.strip()) * 1000L);
                    } catch (NumberFormatException e) {
                        return 1000L;
                    }
                })
                .orElse(500L * attempt);
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConnectorException("Confluence retry interrupted", e);
        }
    }

    private static String truncate(String value) {
        if (value == null) {
            return "";
        }
        return value.length() <= 300 ? value : value.substring(0, 300) + "...";
    }

    private record HttpResult(JsonNode json, String etag, String lastModified) {
    }
}
