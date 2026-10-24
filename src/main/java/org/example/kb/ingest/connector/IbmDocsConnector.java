package org.example.kb.ingest.connector;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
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
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import javax.xml.XMLConstants;
import javax.xml.parsers.DocumentBuilderFactory;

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
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

/**
 * IBM Documentation connector. Discovers topics through the official
 * {@code sitemap.xml} (index or urlset), so no HTML crawling or bot-protection
 * bypass is involved. Sitemap {@code lastmod} drives incremental runs, while
 * the full URL set keeps deletion detection intact.
 *
 * <p>Pages are fetched at a configurable, polite delay (default 1 request/s).
 * Intended for public IBM docs and for internal/offline mirrors with the same
 * URL shape.</p>
 */
@Component
public class IbmDocsConnector implements SourceConnector {

    private static final Logger log = LoggerFactory.getLogger(IbmDocsConnector.class);
    private static final int MAX_SITEMAPS = 100;
    private static final String HTML_MIME = "text/html";
    private static final Pattern IBM_DOCS_URI =
            Pattern.compile("^https?://(?:www\\.)?ibm\\.com/docs/([^/?#]+)/([^/?#]+)(?:[/?#].*)?$");

    private final SourceConfigCodec configCodec;
    private final HttpClient http;

    public IbmDocsConnector(SourceConfigCodec configCodec) {
        this.configCodec = configCodec;
        this.http = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(15))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .version(HttpClient.Version.HTTP_1_1)
                .build();
    }

    @Override
    public SourceKind kind() {
        return SourceKind.IBM_DOCS;
    }

    @Override
    public Discovery discover(SourceRecord source) {
        SourceConfig config = configCodec.parse(source.configJson());
        List<String> sitemaps = split(config.sitemap());
        if (sitemaps.isEmpty()) {
            String derived = deriveSitemap(source.baseUri());
            if (derived != null) {
                log.info("IBM docs: configJson.sitemap is empty, derived {} from baseUri {}",
                        derived, source.baseUri());
                sitemaps = List.of(derived);
            }
        }
        if (sitemaps.isEmpty()) {
            throw new ConnectorException("configJson.sitemap is required for IBM_DOCS"
                    + " (or use a baseUri like https://www.ibm.com/docs/en/<library>/...)");
        }
        Map<String, SitemapEntry> entries = loadSitemaps(sitemaps, config);
        if (entries.isEmpty()) {
            throw new ConnectorException("No documentation URLs found in sitemaps " + sitemaps);
        }
        Set<String> allIds = new LinkedHashSet<>(entries.keySet());
        LocalDate since = source.lastSyncAt() == null
                ? null
                : LocalDate.ofInstant(source.lastSyncAt().minus(Duration.ofDays(1)), ZoneOffset.UTC);
        boolean incremental = config.incrementalEnabled() && since != null;
        int maxPages = config.maxPagesOrDefault();

        List<IngestCandidate> candidates = new ArrayList<>();
        entries.values().stream()
                .sorted(Comparator.comparing(SitemapEntry::url))
                .filter(entry -> !incremental || entry.lastModified() == null
                        || !entry.lastModified().isBefore(since))
                .forEach(entry -> {
                    if (maxPages <= 0 || candidates.size() < maxPages) {
                        candidates.add(candidate(entry, source, config));
                    }
                });

        log.info("IBM docs: {} pages in sitemaps, {} candidates (incremental={}, maxPages={})",
                allIds.size(), candidates.size(), incremental, maxPages);
        boolean complete = !incremental && maxPages <= 0;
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
        sleep(config.requestDelayMillis());
        HttpResult result = send(candidate.uri(), HTML_MIME, config,
                previous == null ? null : previous.etag(),
                previous == null ? null : previous.lastModified());
        byte[] content = result.content();
        if (content.length < 2000 && new String(content, StandardCharsets.UTF_8)
                .contains("IBM notice: The page you requested cannot be displayed")) {
            throw new ConnectorException("IBM docs returned a notice page for " + candidate.uri());
        }
        return new RawDocument(content, HTML_MIME, candidate.uri(), result.etag(),
                result.lastModified());
    }

    private Map<String, SitemapEntry> loadSitemaps(List<String> sitemapUrls, SourceConfig config) {
        Map<String, SitemapEntry> entries = new LinkedHashMap<>();
        Set<String> visited = new HashSet<>();
        for (String sitemap : sitemapUrls) {
            collectSitemap(sitemap, 0, visited, entries, config);
        }
        return entries;
    }

    private void collectSitemap(String url, int depth, Set<String> visited,
            Map<String, SitemapEntry> entries, SourceConfig config) {
        if (depth > 2 || visited.size() >= MAX_SITEMAPS || !visited.add(url)) {
            return;
        }
        Document document;
        try {
            document = parseXml(getBytes(url, "application/xml", config));
        } catch (RuntimeException e) {
            throw new ConnectorException("Cannot read sitemap " + url + ": " + e.getMessage(), e);
        }
        String root = document.getDocumentElement().getLocalName();
        if ("sitemapindex".equals(root)) {
            NodeList sitemaps = document.getElementsByTagNameNS("*", "sitemap");
            for (int i = 0; i < sitemaps.getLength(); i++) {
                String loc = text((Element) sitemaps.item(i), "loc");
                if (loc != null && !loc.isBlank()) {
                    collectSitemap(loc, depth + 1, visited, entries, config);
                }
            }
            return;
        }
        NodeList urls = document.getElementsByTagNameNS("*", "url");
        for (int i = 0; i < urls.getLength(); i++) {
            Element element = (Element) urls.item(i);
            String loc = text(element, "loc");
            if (loc == null || loc.isBlank()) {
                continue;
            }
            LocalDate lastModified = parseDate(text(element, "lastmod"));
            entries.putIfAbsent(externalId(loc), new SitemapEntry(loc, lastModified));
        }
    }

    private IngestCandidate candidate(SitemapEntry entry, SourceRecord source, SourceConfig config) {
        String product = config.product() == null || config.product().isBlank()
                ? source.name()
                : config.product();
        return new IngestCandidate(externalId(entry.url()), entry.url(), slug(entry.url()), product,
                config.version(), config.lang(), HTML_MIME);
    }

    private static String slug(String url) {
        try {
            URI uri = URI.create(url);
            String query = uri.getRawQuery();
            if (query != null) {
                for (String part : query.split("&")) {
                    int equals = part.indexOf('=');
                    if (equals > 0 && "topic".equals(part.substring(0, equals))) {
                        String value = URLDecoder.decode(part.substring(equals + 1),
                                StandardCharsets.UTF_8);
                        return value.replace('-', ' ').strip();
                    }
                }
            }
            String path = uri.getPath();
            int slash = path.lastIndexOf('/');
            return slash >= 0 ? path.substring(slash + 1) : path;
        } catch (RuntimeException e) {
            return url;
        }
    }

    private static String externalId(String url) {
        try {
            URI uri = URI.create(url);
            String path = uri.getRawPath() == null ? "" : uri.getRawPath();
            String query = uri.getRawQuery();
            String id = query == null ? path : path + "?" + query;
            return id.length() <= 500 ? id : url;
        } catch (RuntimeException e) {
            return url;
        }
    }

    private byte[] getBytes(String url, String accept, SourceConfig config) {
        return send(url, accept, config, null, null).content();
    }

    private HttpResult send(String url, String accept, SourceConfig config, String ifNoneMatch,
            String ifModifiedSince) {
        boolean conditional = (ifNoneMatch != null && !ifNoneMatch.isBlank())
                || (ifModifiedSince != null && !ifModifiedSince.isBlank());
        int lastStatus = -1;
        for (int attempt = 1; attempt <= 3; attempt++) {
            HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(url))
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
            try {
                HttpResponse<byte[]> response = http.send(builder.build(),
                        HttpResponse.BodyHandlers.ofByteArray());
                int status = response.statusCode();
                if (status == 304) {
                    if (conditional) {
                        throw new NotModifiedException("IBM docs not modified: " + url);
                    }
                    throw new ConnectorException(
                            "IBM docs returned HTTP 304 without conditional request for " + url);
                }
                if (status / 100 == 2) {
                    return new HttpResult(response.body(), header(response, "ETag"),
                            header(response, "Last-Modified"));
                }
                if (status == 408 || status == 429 || status >= 500) {
                    lastStatus = status;
                    long delay = retryAfterMillis(response, attempt);
                    log.warn("IBM docs HTTP {} for {}; retrying in {} ms", status, url, delay);
                    sleep(delay);
                    continue;
                }
                throw new ConnectorException("IBM docs returned HTTP " + status + " for " + url);
            } catch (IOException e) {
                if (attempt == 3) {
                    throw new TransientConnectorException(
                            "IBM docs request failed: " + e.getMessage(), e);
                }
                sleep(500L * attempt);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ConnectorException("IBM docs request interrupted", e);
            }
        }
        throw new TransientConnectorException("IBM docs request failed after retries (last HTTP status "
                + lastStatus + "): " + url);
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
            factory.setExpandEntityReferences(false);
            return factory.newDocumentBuilder().parse(new ByteArrayInputStream(xml));
        } catch (Exception e) {
            throw new ConnectorException("Invalid sitemap XML: " + e.getMessage(), e);
        }
    }

    private static String text(Element parent, String tag) {
        NodeList nodes = parent.getElementsByTagNameNS("*", tag);
        if (nodes.getLength() == 0) {
            return null;
        }
        return nodes.item(0).getTextContent().strip();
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

    private static List<String> split(String value) {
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

    /**
     * Derives {@code https://www.ibm.com/docs/{lang}/{library}/0/sitemap.xml}
     * from a public IBM Documentation base URI. Returns {@code null} when the
     * URI does not have the expected shape.
     */
    static String deriveSitemap(String baseUri) {
        if (baseUri == null || baseUri.isBlank()) {
            return null;
        }
        Matcher matcher = IBM_DOCS_URI.matcher(baseUri.strip());
        if (!matcher.matches()) {
            return null;
        }
        return "https://www.ibm.com/docs/" + matcher.group(1) + "/" + matcher.group(2)
                + "/0/sitemap.xml";
    }

    private static long retryAfterMillis(HttpResponse<?> response, int attempt) {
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
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new ConnectorException("IBM docs delay interrupted", e);
        }
    }

    private record SitemapEntry(String url, LocalDate lastModified) {
    }

    private record HttpResult(byte[] content, String etag, String lastModified) {
    }
}
