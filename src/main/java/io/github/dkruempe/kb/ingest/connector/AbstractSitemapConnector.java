package io.github.dkruempe.kb.ingest.connector;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.InetAddress;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/**
 * Sitemap-based discovery and polite HTTP fetching shared by public
 * documentation connectors.
 *
 * <p>Sitemaps (index or urlset, at most two levels deep) provide both the
 * candidate URLs and a cheap full URL set, so deletion detection stays intact
 * on incremental runs. Include/exclude globs are applied to the candidates
 * <em>and</em> to the full URL set, which means narrowing a source removes
 * previously ingested documents from {@code allExternalIds}.</p>
 *
 * <p>Fetches are restricted to the origins the operator explicitly configured:
 * the sitemap URLs and {@code source.baseUri()}. Scheme, host (lowercase and
 * {@code www.}-insensitive) and effective port are normalized before the
 * comparison. Cross-origin {@code <loc>} entries are skipped without a request;
 * their external id is retained so the deletion sweep does not remove an
 * existing document. A cross-origin child sitemap is likewise refused without a
 * request, but that makes the walk incomplete: it is reported as partial with
 * no id sweep, because a sitemap that was never read may contain pages that
 * disappeared. Cross-origin redirects fail the request because redirects are
 * resolved manually (at most five same-origin hops).</p>
 *
 * <p>A walk stopped by the two-level or 100-sitemap limit reports
 * {@link Discovery#partial(java.util.List, java.util.Set) partial} with no id
 * sweep, so a truncated sitemap can never trigger mass deletion.</p>
 */
public abstract class AbstractSitemapConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(AbstractSitemapConnector.class);
    private static final int MAX_SITEMAPS = 100;
    private static final int MAX_REDIRECTS = 5;
    private static final long SITEMAP_LIMIT_BYTES = 16L * 1024 * 1024;
    private static final long DOCUMENT_LIMIT_BYTES = 64L * 1024 * 1024;

    protected final SourceConfigCodec configCodec;
    private final String label;
    private final HttpClient http;

    protected AbstractSitemapConnector(SourceConfigCodec configCodec, String label) {
        this.configCodec = configCodec;
        this.label = label;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                // Redirects are resolved manually so a cross-origin hop can be
                // rejected instead of silently followed by the HTTP client.
                .followRedirects(HttpClient.Redirect.NEVER)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    /**
     * Sitemap URLs for this source. Implementations either return the
     * configured list or derive one from {@code baseUri}; an empty result must
     * raise a {@link ConnectorException} that names {@code configJson.sitemap}.
     */
    protected abstract List<String> sitemaps(SourceConfig config, SourceRecord source);

    /**
     * Builds the candidate for one sitemap entry, or returns {@code null} when
     * the URL is not an ingestible document (for example an unsupported file
     * extension). Returning {@code null} also removes the URL from the full
     * {@code allExternalIds} set.
     */
    protected abstract IngestCandidate candidate(SitemapEntry entry, SourceRecord source,
            SourceConfig config);

    @Override
    public Discovery discover(SourceRecord source) {
        SourceConfig config = configCodec.parse(source.configJson());
        List<String> sitemaps = sitemaps(config, source);
        Set<HttpSupport.Origin> allowed = allowedOrigins(config, source);
        SitemapLoad loaded = loadSitemaps(sitemaps, config, allowed);
        Map<String, SitemapEntry> entries = loaded.entries();
        if (entries.isEmpty()) {
            throw new ConnectorException("No documentation URLs found in sitemaps "
                    + displayList(sitemaps) + rejectionHint(loaded.retainedIds()));
        }

        SourceGlobs.Compiled includes = SourceGlobs.compile(config.includeGlobsOrDefault());
        SourceGlobs.Compiled excludes = SourceGlobs.compile(config.excludeGlobsOrDefault());
        List<SitemapEntry> accepted = entries.values().stream()
                .sorted(Comparator.comparing(SitemapEntry::url))
                .filter(entry -> matchesGlobs(entry.url(), includes, excludes))
                .toList();

        // Full id set first: lastmod and maxPages only narrow the candidates,
        // never the deletion sweep. Entries rejected by origin/scheme/host
        // checks keep their id in that set too, so one bad sitemap line cannot
        // delete an already ingested document.
        Set<String> candidateIds = new LinkedHashSet<>();
        for (SitemapEntry entry : accepted) {
            IngestCandidate built = candidate(entry, source, config);
            if (hasExternalId(built)) {
                candidateIds.add(built.externalId());
            }
        }
        if (candidateIds.isEmpty()) {
            // Never hand an empty id set to a complete/partial discovery: the
            // deletion sweep would remove the whole source.
            throw new ConnectorException(label + ": sitemap " + displayList(sitemaps) + " listed "
                    + entries.size() + " entries but none are ingestible; check includeGlobs/"
                    + "excludeGlobs and the supported URL/MIME extensions"
                    + rejectionHint(loaded.retainedIds()));
        }

        LocalDate since = source.lastSyncAt() == null
                ? null
                : LocalDate.ofInstant(source.lastSyncAt().minus(Duration.ofDays(1)), ZoneOffset.UTC);
        boolean incremental = config.incrementalEnabled() && since != null;
        int maxPages = config.maxPagesOrDefault();

        List<IngestCandidate> candidates = new ArrayList<>();
        for (SitemapEntry entry : accepted) {
            if (incremental && entry.lastModified() != null
                    && entry.lastModified().isBefore(since)) {
                continue;
            }
            if (maxPages > 0 && candidates.size() >= maxPages) {
                break;
            }
            IngestCandidate built = candidate(entry, source, config);
            if (hasExternalId(built)) {
                candidates.add(built);
            }
        }

        Set<String> allIds = new LinkedHashSet<>(candidateIds);
        allIds.addAll(loaded.retainedIds());
        log.info("{}: {} pages in sitemaps, {} candidates (incremental={}, maxPages={}, retained={}, truncated={})",
                label, allIds.size(), candidates.size(), incremental, maxPages,
                loaded.retainedIds().size(), loaded.truncated());
        if (loaded.truncated()) {
            // A truncated walk cannot prove that an unseen URL disappeared, so
            // it deliberately hands out no id sweep and the deletion pass is
            // skipped by DiscoverTasklet.
            log.warn("{}: sitemap walk was truncated; returning partial discovery without an "
                    + "id sweep so no document is deleted", label);
            return Discovery.partial(candidates, null);
        }
        boolean complete = !incremental && maxPages <= 0 && loaded.retainedIds().isEmpty();
        return complete
                ? Discovery.complete(candidates)
                : Discovery.partial(candidates, allIds);
    }

    @Override
    public RawDocument fetch(SourceRecord source, IngestCandidate candidate) {
        return fetch(source, candidate, null);
    }

    @Override
    public RawDocument fetch(SourceRecord source, IngestCandidate candidate,
            DocumentRecord previous) {
        SourceConfig config = configCodec.parse(source.configJson());
        requireAllowed(candidate.uri(), allowedOrigins(config, source));
        sleep(config.requestDelayMillis());
        String mime = candidate.mime();
        HttpResult result = send(candidate.uri(), mime, config,
                previous == null ? null : previous.etag(),
                previous == null ? null : previous.lastModified(),
                DOCUMENT_LIMIT_BYTES);
        byte[] content = result.content();
        validateContent(candidate.uri(), content);
        return new RawDocument(content, mime, candidate.uri(), result.etag(),
                result.lastModified());
    }

    /** Rejects an HTTP response body before it enters the ingest pipeline. */
    protected void validateContent(String url, byte[] content) {
    }

    /**
     * Slash-normalized path used for include/exclude glob matching, without
     * the leading {@code /}. Subclasses may normalise further (for example
     * trailing slashes).
     */
    protected String globPath(String url) {
        String path = rawPath(url);
        return path.startsWith("/") ? path.substring(1) : path;
    }

    /**
     * All slash-normalized paths that include/exclude globs are evaluated
     * against. The default is exactly the single {@link #globPath(String)}
     * value; subclasses may return additional variants (for example a
     * directory index page).
     */
    protected List<String> globPaths(String url) {
        return List.of(globPath(url));
    }

    /** Last non-empty path segment, URL-decoded, separators replaced by spaces. */
    protected String slug(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getPath() == null ? "" : uri.getPath();
            String segment = "";
            for (String part : path.split("/")) {
                if (!part.isBlank()) {
                    segment = part;
                }
            }
            if (segment.isBlank()) {
                return url;
            }
            String decoded = URLDecoder.decode(segment, StandardCharsets.UTF_8);
            return decoded.replace('-', ' ').replace('_', ' ').strip();
        } catch (RuntimeException e) {
            return url;
        }
    }

    protected SitemapLoad loadSitemaps(List<String> sitemapUrls, SourceConfig config,
            Set<HttpSupport.Origin> allowed) {
        SitemapWalk walk = new SitemapWalk();
        for (String sitemap : sitemapUrls) {
            collectSitemap(sitemap, 0, walk, config, allowed);
        }
        return new SitemapLoad(walk.entries, walk.retainedIds, walk.truncated);
    }

    private void collectSitemap(String url, int depth, SitemapWalk walk, SourceConfig config,
            Set<HttpSupport.Origin> allowed) {
        if (depth > 2) {
            walk.truncated = true;
            log.warn("{}: sitemap nesting deeper than two levels at {}; stopping the walk",
                    label, safeUrl(url));
            return;
        }
        if (!walk.visited.add(url)) {
            return;
        }
        if (walk.visited.size() > MAX_SITEMAPS) {
            walk.truncated = true;
            log.warn("{}: more than {} sitemaps, stopping the walk", label, MAX_SITEMAPS);
            return;
        }
        Document document;
        try {
            document = parseXml(getBytes(url, "application/xml", config));
        } catch (RuntimeException e) {
            throw new ConnectorException("Cannot read sitemap " + safeUrl(url) + ": "
                    + e.getMessage(), e);
        }
        String root = document.getDocumentElement().getLocalName();
        if ("sitemapindex".equals(root)) {
            NodeList sitemaps = document.getElementsByTagNameNS("*", "sitemap");
            for (int i = 0; i < sitemaps.getLength(); i++) {
                String loc = directChildText((Element) sitemaps.item(i), "loc");
                if (loc == null || loc.isBlank()) {
                    continue;
                }
                if (!allowedChildSitemap(loc, allowed)) {
                    // A refused child sitemap is an incomplete walk, not a
                    // removed document: no id is retained for it, and the
                    // caller turns the whole discovery partial so no sweep
                    // deletes pages that only the unread sitemap knew about.
                    walk.truncated = true;
                    log.warn("{}: skipping child sitemap {}; the sitemap walk is incomplete",
                            label, safeUrl(loc));
                    continue;
                }
                collectSitemap(loc, depth + 1, walk, config, allowed);
            }
            return;
        }
        NodeList urls = document.getElementsByTagNameNS("*", "url");
        for (int i = 0; i < urls.getLength(); i++) {
            Element element = (Element) urls.item(i);
            // Only the direct child <loc>, so nested image/video locs cannot
            // hijack the page URL.
            String loc = directChildText(element, "loc");
            if (loc == null || loc.isBlank()) {
                continue;
            }
            if (!isAllowedEntry(loc, walk, allowed)) {
                continue;
            }
            LocalDate lastModified = parseDate(directChildText(element, "lastmod"));
            walk.entries.putIfAbsent(externalId(loc), new SitemapEntry(loc, lastModified));
        }
    }

    /**
     * Returns {@code true} when a sitemap-index child may be followed. Unlike a
     * leaf {@code <loc>}, a refused child is not retained as a document id: it
     * is a sitemap, not content, and the caller marks the walk truncated.
     */
    private boolean allowedChildSitemap(String loc, Set<HttpSupport.Origin> allowed) {
        try {
            return isAllowedDiscovered(toUri(loc), allowed);
        } catch (ConnectorException e) {
            log.warn("{}: unusable child sitemap {} ({})", label, safeUrl(loc), e.getMessage());
            return false;
        }
    }

    /**
     * Returns {@code true} when the leaf URL may be followed, and otherwise
     * keeps its external id in the retained set so an existing document
     * survives the deletion sweep. A single junk entry is never fatal.
     */
    private boolean isAllowedEntry(String loc, SitemapWalk walk, Set<HttpSupport.Origin> allowed) {
        try {
            if (isAllowedDiscovered(toUri(loc), allowed)) {
                return true;
            }
        } catch (ConnectorException e) {
            log.warn("{}: skipping unusable sitemap entry {} ({})", label, safeUrl(loc),
                    e.getMessage());
        }
        walk.retainedIds.add(externalId(loc));
        return false;
    }

    private boolean matchesGlobs(String url, SourceGlobs.Compiled includes,
            SourceGlobs.Compiled excludes) {
        List<String> paths = globPaths(url);
        if (!includes.isEmpty() && paths.stream().noneMatch(includes::matches)) {
            return false;
        }
        return paths.stream().noneMatch(excludes::matches);
    }

    private static boolean hasExternalId(IngestCandidate candidate) {
        return candidate != null && candidate.externalId() != null
                && !candidate.externalId().isBlank();
    }

    private static final class SitemapWalk {
        private final Map<String, SitemapEntry> entries = new LinkedHashMap<>();
        private final Set<String> retainedIds = new LinkedHashSet<>();
        private final Set<String> visited = new HashSet<>();
        private boolean truncated;
    }

    /**
     * Fetch one HTML page for link discovery in crawler connectors. Uses the
     * same redirect policy, retry and size limit as the ingest fetch.
     */
    protected byte[] fetchPageBytes(String url, SourceConfig config) {
        return send(url, "text/html", config, null, null, DOCUMENT_LIMIT_BYTES).content();
    }

    private byte[] getBytes(String url, String accept, SourceConfig config) {
        return send(url, accept, config, null, null, SITEMAP_LIMIT_BYTES).content();
    }

    private HttpResult send(String url, String accept, SourceConfig config, String ifNoneMatch,
            String ifModifiedSince, long limit) {
        boolean conditional = (ifNoneMatch != null && !ifNoneMatch.isBlank())
                || (ifModifiedSince != null && !ifModifiedSince.isBlank());
        int lastStatus = -1;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpResponse<InputStream> response = null;
            try {
                response = sendFollowingRedirects(url, accept, config, ifNoneMatch,
                        ifModifiedSince);
                int status = response.statusCode();
                if (status == 304) {
                    closeQuietly(response);
                    if (conditional) {
                        throw new NotModifiedException(label + " not modified: " + safeUrl(url));
                    }
                    throw new ConnectorException(
                            label + " returned HTTP 304 without conditional request for "
                                    + safeUrl(url));
                }
                if (status / 100 == 2) {
                    byte[] body;
                    try (InputStream input = response.body()) {
                        body = readBounded(input, limit,
                                label + " response for " + safeUrl(url));
                    }
                    return new HttpResult(body, header(response, "ETag"),
                            header(response, "Last-Modified"));
                }
                closeQuietly(response);
                if (status == 408 || status == 429 || status >= 500) {
                    lastStatus = status;
                    long delay = retryAfterMillis(response, attempt);
                    log.warn("{} HTTP {} for {}; retrying in {} ms", label, status,
                            safeUrl(url), delay);
                    sleep(delay);
                    continue;
                }
                throw new ConnectorException(label + " returned HTTP " + status + " for "
                        + safeUrl(url));
            } catch (IOException e) {
                closeQuietly(response);
                if (attempt == 3) {
                    // The client's own message can contain the full URI, so
                    // only the sanitized URL and exception type are reported.
                    throw new TransientConnectorException(label + " request failed for "
                            + safeUrl(url) + " (" + e.getClass().getSimpleName() + ")", e);
                }
                sleep(500L * attempt);
            } catch (InterruptedException e) {
                closeQuietly(response);
                Thread.currentThread().interrupt();
                throw new ConnectorException(label + " request interrupted", e);
            }
        }
        throw new TransientConnectorException(label + " request failed after retries (last HTTP status "
                + lastStatus + "): " + safeUrl(url));
    }

    private HttpResponse<InputStream> sendFollowingRedirects(String url, String accept,
            SourceConfig config, String ifNoneMatch, String ifModifiedSince)
            throws IOException, InterruptedException {
        URI origin = toUri(url);
        originOf(origin);
        URI current = origin;
        for (int redirects = 0;; redirects++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(current)
                    .timeout(Duration.ofSeconds(60))
                    .header("Accept", accept)
                    .header("User-Agent", config.userAgentOrDefault())
                    .GET();
            if (ifNoneMatch != null && !ifNoneMatch.isBlank()) {
                builder.header("If-None-Match", ifNoneMatch);
            }
            if (ifModifiedSince != null && !ifModifiedSince.isBlank()) {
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
            closeQuietly(response);
            if (location == null || location.isBlank()) {
                throw new ConnectorException(label + " redirect without Location for "
                        + safeUrl(current.toString()));
            }
            if (redirects >= MAX_REDIRECTS) {
                throw new ConnectorException(label + " exceeded " + MAX_REDIRECTS
                        + " redirects for " + safeUrl(origin.toString()));
            }
            URI next;
            try {
                next = current.resolve(location.strip());
            } catch (RuntimeException e) {
                throw new ConnectorException(label + " invalid redirect Location for "
                        + safeUrl(current.toString()), e);
            }
            if (!sameOrigin(origin, next)) {
                throw new ConnectorException(label + " refused cross-origin redirect from "
                        + safeUrl(current.toString()) + " to " + safeUrl(next.toString()));
            }
            current = next;
        }
    }

    private static String header(HttpResponse<?> response, String name) {
        return response.headers().firstValue(name).orElse(null);
    }

    private static Document parseXml(byte[] xml) {
        try {
            DocumentBuilderFactory factory = DocumentBuilderFactory.newInstance();
            factory.setNamespaceAware(true);
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature(XMLConstants.FEATURE_SECURE_PROCESSING, true);
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_DTD, "");
            factory.setAttribute(XMLConstants.ACCESS_EXTERNAL_SCHEMA, "");
            factory.setXIncludeAware(false);
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new ConnectorException("Invalid sitemap XML: " + e.getMessage(), e);
        }
    }

    /** First direct child element with the given local name, or {@code null}. */
    private static String directChildText(Element parent, String tag) {
        NodeList nodes = parent.getChildNodes();
        for (int i = 0; i < nodes.getLength(); i++) {
            Node node = nodes.item(i);
            if (node.getNodeType() != Node.ELEMENT_NODE) {
                continue;
            }
            String local = node.getLocalName() == null ? node.getNodeName() : node.getLocalName();
            if (tag.equals(local)) {
                return node.getTextContent().strip();
            }
        }
        return null;
    }

    private static LocalDate parseDate(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(value.length() > 10 ? value.substring(0, 10) : value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    protected static List<String> split(String value) {
        if (value == null || value.isBlank()) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (String part : value.split("[,\\s]+")) {
            if (!part.isBlank()) {
                result.add(part.strip());
            }
        }
        return result;
    }

    protected static String externalId(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            String query = uri.getRawQuery();
            String id = query == null ? path : path + "?" + query;
            if (id.isBlank()) {
                // A loc without path or query ("https://example.com") still
                // needs a stable non-blank id; the full URL is the only one.
                return url;
            }
            if (id.length() <= 500) {
                return id;
            }
            // Keep the id inside VARCHAR(512) even for long path+query URLs:
            // a stable prefix plus a digest of the full URL stays unique
            // without making the column overflow.
            return id.substring(0, 400) + "#" + sha256Hex(url).substring(0, 32);
        } catch (RuntimeException e) {
            return url;
        }
    }

    private static String sha256Hex(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(Character.forDigit((b >> 4) & 0xf, 16));
                hex.append(Character.forDigit(b & 0xf, 16));
            }
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            // SHA-256 is mandatory in every Java runtime.
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    protected static String rawPath(String url) {
        try {
            String path = URI.create(url).getRawPath();
            return path == null ? "" : path;
        } catch (RuntimeException e) {
            return "";
        }
    }

    /**
     * Scheme + host + port + path without userinfo, query string or fragment,
     * so signed tokens and other secrets never reach logs, exceptions or
     * persisted skip messages.
     */
    protected static String safeUrl(String url) {
        return HttpSupport.safeUrl(url);
    }

    private static String displayList(List<String> urls) {
        List<String> safe = new ArrayList<>(urls.size());
        for (String url : urls) {
            safe.add(safeUrl(url));
        }
        return safe.toString();
    }

    /**
     * Explains entries that were dropped before the glob/MIME check. Those
     * ids stay in {@code retainedIds} so the deletion sweep keeps an already
     * ingested document, which makes them invisible to the "none are
     * ingestible" message without this hint.
     */
    private static String rejectionHint(Set<String> retainedIds) {
        return retainedIds.isEmpty()
                ? ""
                : "; " + retainedIds.size()
                        + " entries were rejected by the origin/scheme/host allow-list";
    }

    private Set<HttpSupport.Origin> allowedOrigins(SourceConfig config, SourceRecord source) {
        Set<HttpSupport.Origin> origins = new LinkedHashSet<>();
        String baseUri = source.baseUri();
        if (baseUri != null && !baseUri.isBlank()) {
            try {
                origins.add(originOf(URI.create(baseUri.strip())));
            } catch (ConnectorException e) {
                throw e;
            } catch (RuntimeException e) {
                // A malformed baseUri is not a sitemap origin; sitemaps still
                // define the allow-list below.
            }
        }
        for (String sitemap : split(config.sitemap())) {
            origins.add(originOf(toUri(sitemap)));
        }
        return origins;
    }

    private void requireAllowed(String url, Set<HttpSupport.Origin> allowed) {
        URI uri = toUri(url);
        HttpSupport.Origin origin = originOf(uri);
        if (allowed.isEmpty()) {
            throw new ConnectorException(label + ": no baseUri or sitemap origin configured to "
                    + "validate " + safeUrl(uri.toString()));
        }
        if (!allowed.contains(origin)) {
            throw new ConnectorException(label + ": refusing URL outside the configured "
                    + "sitemap/baseUri origins: " + safeUrl(uri.toString()));
        }
    }

    /**
     * A discovered URL is fetchable only when its normalized origin is one of
     * the configured origins. Literal private/loopback/link-local/site-local/
     * multicast addresses are additionally refused unless the operator
     * explicitly configured exactly that origin (local mirrors and tests).
     */
    private boolean isAllowedDiscovered(URI uri, Set<HttpSupport.Origin> allowed) {
        HttpSupport.Origin origin = originOf(uri);
        boolean trusted = allowed.contains(origin);
        if (isBlockedLiteralHost(origin.host()) && !trusted) {
            log.warn("{}: skipping private/loopback sitemap entry {}", label,
                    safeUrl(uri.toString()));
            return false;
        }
        if (!trusted) {
            log.warn("{}: skipping cross-origin sitemap entry {}", label, safeUrl(uri.toString()));
            return false;
        }
        return true;
    }

    private static URI toUri(String url) {
        try {
            return URI.create(url.strip());
        } catch (RuntimeException e) {
            throw new ConnectorException("Invalid URL: " + safeUrl(url), e);
        }
    }

    private static HttpSupport.Origin originOf(URI uri) {
        return HttpSupport.originOf(uri);
    }

    private static boolean sameOrigin(URI first, URI second) {
        return HttpSupport.sameOrigin(first, second);
    }

    private static boolean isBlockedLiteralHost(String host) {
        String literal = host;
        if (literal.startsWith("[") && literal.endsWith("]")) {
            literal = literal.substring(1, literal.length() - 1);
        }
        if (!isIpLiteral(literal)) {
            return false;
        }
        try {
            InetAddress address = InetAddress.getByName(literal);
            byte[] bytes = address.getAddress();
            boolean uniqueLocal = bytes.length == 16 && (bytes[0] & 0xfe) == 0xfc;
            return address.isAnyLocalAddress()
                    || address.isLoopbackAddress()
                    || address.isLinkLocalAddress()
                    || address.isSiteLocalAddress()
                    || address.isMulticastAddress()
                    || uniqueLocal;
        } catch (IOException e) {
            return true;
        }
    }

    private static boolean isIpLiteral(String host) {
        if (host.indexOf(':') >= 0) {
            return true;
        }
        return host.matches("\\d{1,3}(\\.\\d{1,3}){3}");
    }

    /**
     * Reads at most {@code limit} bytes. Throws {@link ConnectorException} as
     * soon as the body exceeds the limit, so an oversized response is never
     * buffered in full.
     */
    static byte[] readBounded(InputStream input, long limit, String description) throws IOException {
        return HttpSupport.readBounded(input, limit, description);
    }

    private static long retryAfterMillis(HttpResponse<?> response, int attempt) {
        return HttpSupport.retryAfterMillis(header(response, "Retry-After"), attempt);
    }

    private static void closeQuietly(HttpResponse<?> response) {
        HttpSupport.closeQuietly(response);
    }

    private void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConnectorException(label + " delay interrupted", e);
        }
    }

    protected record SitemapEntry(String url, LocalDate lastModified) {
    }

    /**
     * Result of a sitemap walk. {@code retainedIds} holds ids of leaf
     * {@code <url>} entries that were rejected by origin/scheme/host checks (not
     * by include/exclude globs or MIME), and {@code truncated} records that a
     * limit or a refused child sitemap stopped the walk early.
     */
    protected record SitemapLoad(Map<String, SitemapEntry> entries, Set<String> retainedIds,
            boolean truncated) {

        protected SitemapLoad {
            entries = Map.copyOf(entries);
            retainedIds = Set.copyOf(retainedIds);
        }
    }

    private record HttpResult(byte[] content, String etag, String lastModified) {
    }
}
