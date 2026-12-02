package io.github.dkruempe.kb.ingest.connector;

import java.net.URI;
import java.util.List;
import java.util.Locale;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sitemap-based connector for public HTML/PDF documentation sites.
 *
 * <p>The sitemap is mandatory. Every listed URL is filtered by
 * {@code includeGlobs}/{@code excludeGlobs} on its raw path (without the
 * leading slash and trailing slashes, so {@code integrations/**} matches
 * {@code integrations/mqtt/}). A glob ending in {@code /**} also matches the
 * directory itself, so {@code docs/**} covers the {@code docs/} index page
 * without a synthetic second path. MIME is derived from the URL extension:
 * {@code .pdf} becomes {@code application/pdf}, {@code .html}/{@code .htm} and
 * extensionless URLs become {@code text/html}, and every other extension is
 * skipped so JSON/XML is never fed to the HTML parser.</p>
 */
@Component
public class PublicWebConnector extends AbstractSitemapConnector {

    private static final Logger log = LoggerFactory.getLogger(PublicWebConnector.class);
    private static final String HTML_MIME = "text/html";
    private static final String PDF_MIME = "application/pdf";

    public PublicWebConnector(SourceConfigCodec configCodec) {
        super(configCodec, "public web");
    }

    @Override
    public SourceKind kind() {
        return SourceKind.PUBLIC_WEB;
    }

    @Override
    protected List<String> sitemaps(SourceConfig config, SourceRecord source) {
        List<String> sitemaps = split(config.sitemap());
        if (sitemaps.isEmpty()) {
            throw new ConnectorException("configJson.sitemap is required for PUBLIC_WEB");
        }
        return sitemaps;
    }

    @Override
    protected List<String> globPaths(String url) {
        String rawPath;
        try {
            rawPath = URI.create(url).getRawPath();
        } catch (RuntimeException e) {
            return List.of(globPath(url));
        }
        if (rawPath == null) {
            rawPath = "";
        }
        String path = rawPath.startsWith("/") ? rawPath.substring(1) : rawPath;
        while (path.endsWith("/")) {
            path = path.substring(0, path.length() - 1);
        }
        // Directory URLs keep their bare path; SourceGlobs already lets a
        // glob ending in "/**" match the directory itself, so no synthetic
        // "index" variant is needed.
        return List.of(path);
    }

    @Override
    protected IngestCandidate candidate(SitemapEntry entry, SourceRecord source,
            SourceConfig config) {
        String mime = mimeFor(entry.url());
        if (mime == null) {
            log.debug("Public web: skipping {} (unsupported extension)", safeUrl(entry.url()));
            return null;
        }
        String product = config.product() == null || config.product().isBlank()
                ? source.name()
                : config.product();
        return new IngestCandidate(externalId(entry.url()), entry.url(), slug(entry.url()),
                product, config.version(), config.lang(), mime);
    }

    private static String mimeFor(String url) {
        String path;
        try {
            path = URI.create(url).getPath();
        } catch (RuntimeException e) {
            return null;
        }
        if (path == null || path.isBlank() || path.endsWith("/")) {
            return HTML_MIME;
        }
        String name = path.substring(path.lastIndexOf('/') + 1).toLowerCase(Locale.ROOT);
        int dot = name.lastIndexOf('.');
        if (dot < 0) {
            return HTML_MIME;
        }
        return switch (name.substring(dot)) {
            case ".pdf" -> PDF_MIME;
            case ".html", ".htm" -> HTML_MIME;
            default -> null;
        };
    }
}
