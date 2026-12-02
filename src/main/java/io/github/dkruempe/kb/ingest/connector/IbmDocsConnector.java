package io.github.dkruempe.kb.ingest.connector;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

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
public class IbmDocsConnector extends AbstractSitemapConnector {

    private static final Logger log = LoggerFactory.getLogger(IbmDocsConnector.class);
    private static final String HTML_MIME = "text/html";
    private static final Pattern IBM_DOCS_URI =
            Pattern.compile("^https?://(?:www\\.)?ibm\\.com/docs/([^/?#]+)/([^/?#]+)(?:[/?#].*)?$");

    public IbmDocsConnector(SourceConfigCodec configCodec) {
        super(configCodec, "IBM docs");
    }

    @Override
    public SourceKind kind() {
        return SourceKind.IBM_DOCS;
    }

    @Override
    protected List<String> sitemaps(SourceConfig config, SourceRecord source) {
        List<String> sitemaps = split(config.sitemap());
        if (sitemaps.isEmpty()) {
            String derived = deriveSitemap(source.baseUri());
            if (derived != null) {
                log.info("IBM docs: configJson.sitemap is empty, derived {} from baseUri {}",
                        derived, safeUrl(source.baseUri()));
                sitemaps = List.of(derived);
            }
        }
        if (sitemaps.isEmpty()) {
            throw new ConnectorException("configJson.sitemap is required for IBM_DOCS"
                    + " (or use a baseUri like https://www.ibm.com/docs/en/<library>/...)");
        }
        return sitemaps;
    }

    @Override
    protected IngestCandidate candidate(SitemapEntry entry, SourceRecord source,
            SourceConfig config) {
        String product = config.product() == null || config.product().isBlank()
                ? source.name()
                : config.product();
        return new IngestCandidate(externalId(entry.url()), entry.url(), slug(entry.url()), product,
                config.version(), config.lang(), HTML_MIME);
    }

    @Override
    protected String slug(String url) {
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

    @Override
    protected void validateContent(String url, byte[] content) {
        if (content.length < 2000 && new String(content, StandardCharsets.UTF_8)
                .contains("IBM notice: The page you requested cannot be displayed")) {
            // Query-free URL: the sitemap URL may carry a signed token, and the
            // message is persisted as a skip reason.
            throw new ConnectorException("IBM docs returned a notice page for " + safeUrl(url));
        }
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
}
