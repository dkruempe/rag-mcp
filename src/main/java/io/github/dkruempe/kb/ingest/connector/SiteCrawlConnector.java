package io.github.dkruempe.kb.ingest.connector;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Breadth-first HTML crawler for documentation sites without a sitemap.
 *
 * <p>Starts at {@code baseUri}, stays on that origin, follows links up to
 * {@code configJson.maxDepth} levels (default 3) and stops at
 * {@code configJson.maxPages} pages (default 500). {@code includeGlobs} and
 * {@code excludeGlobs} filter the URL path, the same way as for
 * {@code PUBLIC_WEB}. {@code robots.txt} {@code Disallow} rules for
 * {@code User-agent: *} are honoured.</p>
 *
 * <p>Discovery has to fetch every page once to read its links; the ingest step
 * fetches them again. Keep {@code requestDelayMs} polite and the scope small —
 * this connector exists for documentation sites such as JUnit and Maven, not
 * for whole web sites.</p>
 */
@Component
public class SiteCrawlConnector extends AbstractSitemapConnector {

    private static final Logger log = LoggerFactory.getLogger(SiteCrawlConnector.class);
    private static final String HTML_MIME = "text/html";
    private static final String PDF_MIME = "application/pdf";
    private static final int DEFAULT_MAX_PAGES = 500;

    public SiteCrawlConnector(SourceConfigCodec configCodec) {
        super(configCodec, "site crawl");
    }

    @Override
    public SourceKind kind() {
        return SourceKind.SITE_CRAWL;
    }

    /** Unused: the crawler discovers by following links. */
    @Override
    protected List<String> sitemaps(SourceConfig config, SourceRecord source) {
        return List.of();
    }

    /** Unused: candidates are built while crawling. */
    @Override
    protected IngestCandidate candidate(SitemapEntry entry, SourceRecord source,
            SourceConfig config) {
        return null;
    }

    @Override
    public Discovery discover(SourceRecord source) {
        SourceConfig config = configCodec.parse(source.configJson());
        URI start = URI.create(source.baseUri());
        String origin = origin(start);
        if (origin == null) {
            throw new ConnectorException("SITE_CRAWL needs an http(s) baseUri: "
                    + safeUrl(source.baseUri()));
        }
        int maxPages = config.maxPages() == null || config.maxPages() <= 0
                ? DEFAULT_MAX_PAGES
                : config.maxPages();
        int maxDepth = config.maxDepthOrDefault();
        SourceGlobs.Compiled includes = SourceGlobs.compile(config.includeGlobsOrDefault());
        SourceGlobs.Compiled excludes = SourceGlobs.compile(config.excludeGlobsOrDefault());
        Set<String> disallowed = disallowedPaths(origin, config);
        String product = config.product() == null || config.product().isBlank()
                ? source.name()
                : config.product();

        Deque<QueueEntry> queue = new ArrayDeque<>();
        Set<String> visited = new LinkedHashSet<>();
        List<IngestCandidate> candidates = new ArrayList<>();
        queue.add(new QueueEntry(normalize(start), 0));

        while (!queue.isEmpty() && candidates.size() < maxPages) {
            QueueEntry entry = queue.poll();
            String url = entry.url();
            if (!visited.add(url)) {
                continue;
            }
            if (!sameOrigin(origin, url) || isDisallowed(disallowed, url)) {
                continue;
            }
            String mime = mimeFor(url);
            if (mime == null) {
                continue;
            }
            String path = globPath(url);
            boolean matches = includes.matches(path) && !excludes.matches(path);
            boolean entryPoint = entry.depth() == 0;
            if (!matches && !entryPoint) {
                continue;
            }
            sleep(config.requestDelayMillis());
            if (matches) {
                candidates.add(new IngestCandidate(externalId(url), url, slug(url), product,
                        config.version(), config.lang(), mime));
            }
            if (entry.depth() >= maxDepth || !HTML_MIME.equals(mime)) {
                continue;
            }
            try {
                byte[] html = fetchPageBytes(url, config);
                for (String link : links(new String(html, StandardCharsets.UTF_8), url)) {
                    if (visited.contains(link) || queue.size() > maxPages * 4) {
                        continue;
                    }
                    queue.add(new QueueEntry(link, entry.depth() + 1));
                }
            } catch (RuntimeException e) {
                // A single broken page must not abort the crawl of the rest.
                log.debug("Site crawl: cannot read links from {}: {}", safeUrl(url),
                        e.getMessage());
            }
        }
        log.info("Site crawl: {} pages from {} (maxDepth={}, maxPages={})", candidates.size(),
                safeUrl(origin), maxDepth, maxPages);
        return Discovery.complete(candidates);
    }

    /**
     * Resolves links against the page URL, deliberately ignoring a
     * {@code <base href>} tag: single-page exports on documentation sites set
     * it to the site root, which would send the crawl to the wrong section.
     */
    private List<String> links(String html, String baseUrl) {
        Document document = Jsoup.parse(html, "");
        URI page = URI.create(baseUrl);
        List<String> links = new ArrayList<>();
        for (Element anchor : document.select("a[href]")) {
            String href = anchor.attr("href").strip();
            if (href.isEmpty() || href.startsWith("#") || href.startsWith("mailto:")
                    || href.startsWith("javascript:")) {
                continue;
            }
            try {
                URI resolved = page.resolve(href);
                if (resolved.getScheme() == null || resolved.getHost() == null
                        || !(resolved.getScheme().equals("http")
                                || resolved.getScheme().equals("https"))) {
                    continue;
                }
                links.add(normalize(resolved));
            } catch (RuntimeException e) {
                // Ignore malformed links; the crawl continues.
            }
        }
        return links;
    }

    /** robots.txt Disallow prefixes for {@code User-agent: *}. */
    private Set<String> disallowedPaths(String origin, SourceConfig config) {
        Set<String> result = new LinkedHashSet<>();
        try {
            sleep(config.requestDelayMillis());
            String body = new String(fetchPageBytes(origin + "/robots.txt", config),
                    StandardCharsets.UTF_8);
            boolean applies = false;
            for (String line : body.split("\\R")) {
                String trimmed = line.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int colon = trimmed.indexOf(':');
                if (colon < 0) {
                    continue;
                }
                String key = trimmed.substring(0, colon).strip().toLowerCase(Locale.ROOT);
                String value = trimmed.substring(colon + 1).strip();
                if ("user-agent".equals(key)) {
                    applies = "*".equals(value);
                } else if (applies && "disallow".equals(key) && !value.isEmpty()) {
                    result.add(value);
                }
            }
        } catch (RuntimeException e) {
            log.debug("Site crawl: no usable robots.txt at {} ({})", safeUrl(origin),
                    e.getMessage());
        }
        return result;
    }

    private static boolean isDisallowed(Set<String> disallowed, String url) {
        if (disallowed.isEmpty()) {
            return false;
        }
        String path = URI.create(url).getRawPath();
        if (path == null || path.isBlank()) {
            path = "/";
        }
        for (String prefix : disallowed) {
            if (path.startsWith(prefix)) {
                return true;
            }
        }
        return false;
    }

    private static String normalize(URI uri) {
        String path = uri.getRawPath() == null || uri.getRawPath().isBlank()
                ? "/"
                : uri.getRawPath();
        String query = uri.getRawQuery();
        return uri.getScheme() + "://" + uri.getRawAuthority() + path
                + (query == null ? "" : "?" + query);
    }

    private static String origin(URI uri) {
        if (uri.getScheme() == null || uri.getHost() == null
                || !(uri.getScheme().equals("http") || uri.getScheme().equals("https"))) {
            return null;
        }
        return uri.getScheme() + "://" + uri.getRawAuthority();
    }

    private static boolean sameOrigin(String origin, String url) {
        try {
            return origin.equalsIgnoreCase(origin(URI.create(url)));
        } catch (RuntimeException e) {
            return false;
        }
    }

    private static String mimeFor(String url) {
        String path;
        try {
            path = URI.create(url).getRawPath();
        } catch (RuntimeException e) {
            return null;
        }
        String lower = path == null ? "" : path.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".pdf")) {
            return PDF_MIME;
        }
        int dot = lower.lastIndexOf('.');
        int slash = lower.lastIndexOf('/');
        if (dot > slash && dot >= 0) {
            return lower.endsWith(".html") || lower.endsWith(".htm") ? HTML_MIME : null;
        }
        return HTML_MIME;
    }

    private static void sleep(long millis) {
        if (millis <= 0) {
            return;
        }
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private record QueueEntry(String url, int depth) {
    }
}
