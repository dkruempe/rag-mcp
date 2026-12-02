package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.env.PropertySource;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.io.FileSystemResource;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

class PublicWebConnectorTest {

    private HttpServer server;
    private String base;
    private final AtomicReference<String> userAgent = new AtomicReference<>();
    private final AtomicReference<String> ifNoneMatch = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/root.xml", exchange -> {
            capture(exchange);
            respondXml(exchange, """
                    <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <sitemap><loc>%s/docs.xml</loc></sitemap>
                      <sitemap><loc>%s/guides.xml</loc></sitemap>
                    </sitemapindex>
                    """.formatted(base, base));
        });
        server.createContext("/docs.xml", exchange -> {
            capture(exchange);
            respondXml(exchange, """
                    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <url><loc>%s/docs/getting-started/</loc><lastmod>2026-10-20</lastmod></url>
                      <url><loc>%s/docs/archive/old.html</loc><lastmod>2026-10-20</lastmod></url>
                      <url><loc>%s/docs/manual.pdf</loc><lastmod>2026-01-01</lastmod></url>
                      <url><loc>%s/docs/data.json</loc></url>
                      <url><loc>%s/docs/api</loc></url>
                    </urlset>
                    """.formatted(base, base, base, base, base));
        });
        server.createContext("/guides.xml", exchange -> {
            capture(exchange);
            respondXml(exchange, """
                    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <url><loc>%s/guides/mqtt/</loc><lastmod>2026-11-01</lastmod></url>
                      <url><loc>%s/guides/http.html</loc><lastmod>2026-01-01</lastmod></url>
                    </urlset>
                    """.formatted(base, base));
        });
        server.createContext("/index-glob.xml", exchange -> {
            capture(exchange);
            respondXml(exchange, """
                    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <url><loc>%s/docs/?utm=x</loc></url>
                      <url><loc>%s/guides/http.html</loc></url>
                    </urlset>
                    """.formatted(base, base));
        });
        server.createContext("/conditional/", exchange -> {
            capture(exchange);
            if ("\"v1\"".equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }
            byte[] bytes = ("<html><body><main><h1>Conditional</h1><p>Body.</p>"
                    + "</main></body></html>").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.getResponseHeaders().add("ETag", "\"v1\"");
            exchange.getResponseHeaders().add("Last-Modified", "Wed, 21 Oct 2026 07:28:00 GMT");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.createContext("/retry/", exchange -> {
            exchange.getResponseHeaders().add("Retry-After", "0");
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void expandsSitemapIndexAppliesGlobsAndDerivesMime() {
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/root.xml\","
                + "\"includeGlobs\":[\"docs/**\",\"guides/**\"],"
                + "\"excludeGlobs\":[\"docs/archive/**\"],"
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isTrue();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly(
                        "/docs/api",
                        "/docs/getting-started/",
                        "/docs/manual.pdf",
                        "/guides/http.html",
                        "/guides/mqtt/");
        assertThat(discovery.candidates()).extracting(IngestCandidate::mime).containsExactly(
                "text/html",
                "text/html",
                "application/pdf",
                "text/html",
                "text/html");
        assertThat(discovery.candidates()).extracting(IngestCandidate::title).containsExactly(
                "api",
                "getting started",
                "manual.pdf",
                "http.html",
                "mqtt");
        // Excluded and unsupported URLs never reach the deletion sweep.
        assertThat(discovery.allExternalIds()).containsExactlyInAnyOrder(
                "/docs/api",
                "/docs/getting-started/",
                "/docs/manual.pdf",
                "/guides/http.html",
                "/guides/mqtt/");
        assertThat(discovery.allExternalIds()).doesNotContain(
                "/docs/archive/old.html", "/docs/data.json");
        assertThat(userAgent.get()).contains("contact:");
    }

    @Test
    void directoryIndexPageMatchesDocsGlobWithAQueryString() {
        PublicWebConnector connector = connector();
        SourceRecord include = source("{\"sitemap\":\"" + base + "/index-glob.xml\","
                + "\"includeGlobs\":[\"docs/**\"],\"excludeGlobs\":[],"
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        Discovery included = connector.discover(include);

        assertThat(included.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/?utm=x");

        SourceRecord exclude = source("{\"sitemap\":\"" + base + "/index-glob.xml\","
                + "\"includeGlobs\":[\"docs/**\",\"guides/**\"],"
                + "\"excludeGlobs\":[\"docs/**\"],"
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        Discovery excluded = connector.discover(exclude);

        assertThat(excluded.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/guides/http.html");
    }

    @Test
    void directoryGlobCoversTheIndexPageWithoutABareIndexGlobMatchingIt() {
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/index-glob.xml\","
                + "\"includeGlobs\":[\"docs/**\"],\"excludeGlobs\":[\"index\"],"
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        Discovery discovery = connector.discover(source);

        // docs/** matches the /docs/ directory page itself; a bare "index"
        // exclude is segment-scoped and must not drop that page.
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/?utm=x");
    }

    @Test
    void maxPagesLimitsCandidatesButKeepsFullIdSet() {
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/root.xml\","
                + "\"includeGlobs\":[\"docs/**\",\"guides/**\"],"
                + "\"excludeGlobs\":[\"docs/archive/**\"],"
                + "\"incremental\":false,\"maxPages\":2,\"requestDelayMs\":0}", null);

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/api", "/docs/getting-started/");
        assertThat(discovery.allExternalIds()).hasSize(5);
    }

    @Test
    void incrementalUsesLastmodButKeepsFullIdSet() {
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/root.xml\","
                + "\"includeGlobs\":[\"docs/**\",\"guides/**\"],"
                + "\"excludeGlobs\":[\"docs/archive/**\"],"
                + "\"incremental\":true,\"maxPages\":0,\"requestDelayMs\":0}",
                Instant.parse("2026-10-21T00:00:00Z"));

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/api", "/docs/getting-started/", "/guides/mqtt/");
        assertThat(discovery.allExternalIds()).containsExactlyInAnyOrder(
                "/docs/api",
                "/docs/getting-started/",
                "/docs/manual.pdf",
                "/guides/http.html",
                "/guides/mqtt/");
    }

    @Test
    void conditionalFetchSendsValidatorsAndReturnsNotModified() {
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"requestDelayMs\":0}", null);
        IngestCandidate candidate = candidate("/conditional/page.html", "/conditional/page.html");

        assertThatThrownBy(() -> connector.fetch(source, candidate,
                document("\"v1\"", "Wed, 21 Oct 2026 07:28:00 GMT")))
                .isInstanceOf(NotModifiedException.class)
                .hasMessageContaining("not modified");
        assertThat(ifNoneMatch.get()).isEqualTo("\"v1\"");
    }

    @Test
    void transientServerErrorIsRetriedAndSurfaced() {
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"requestDelayMs\":0}", null);
        IngestCandidate candidate = candidate("/retry/page.html", "/retry/page.html");

        assertThatThrownBy(() -> connector.fetch(source, candidate))
                .isInstanceOf(TransientConnectorException.class)
                .hasMessageContaining("500");
    }

    @Test
    void missingSitemapIsAClearError() {
        PublicWebConnector connector = connector();
        SourceRecord source = source("{}", null);

        assertThatThrownBy(() -> connector.discover(source))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("configJson.sitemap")
                .hasMessageContaining("PUBLIC_WEB");
    }

    @Test
    void fetchReturnsTheCandidateMime() {
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"requestDelayMs\":0}", null);
        IngestCandidate candidate = new IngestCandidate("/conditional/manual.pdf",
                base + "/conditional/manual.pdf", "manual", "public-docs", "1.0", "en",
                "application/pdf");

        RawDocument raw = connector.fetch(source, candidate);

        assertThat(raw.mime()).isEqualTo("application/pdf");
        assertThat(raw.content()).isNotEmpty();
    }

    @Test
    void crossOriginSitemapEntryIsSkippedWithoutRequest() throws IOException {
        HttpServer other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger hits = new AtomicInteger();
        other.createContext("/", exchange -> {
            hits.incrementAndGet();
            respondXml(exchange, "<urlset/>");
        });
        other.start();
        try {
            int otherPort = other.getAddress().getPort();
            server.createContext("/cross.xml", exchange -> respondXml(exchange, """
                    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <url><loc>%s/docs/local.html</loc></url>
                      <url><loc>https://other.example/secret.html</loc></url>
                      <url><loc>http://localhost:%d/local-secret.html</loc></url>
                    </urlset>
                    """.formatted(base, otherPort)));
            PublicWebConnector connector = connector();
            SourceRecord source = source("{\"sitemap\":\"" + base + "/cross.xml\","
                    + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

            Discovery discovery = connector.discover(source);

            assertThat(discovery.complete()).isFalse();
            // The public hostname exercises the trusted-origin comparison (not
            // the literal private-address check); neither rejected URL yields a
            // candidate.
            assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                    .containsExactly("/docs/local.html");
            // The rejected cross-origin URLs keep their ids so an already
            // ingested document is not deleted by the sweep.
            assertThat(discovery.allExternalIds()).containsExactlyInAnyOrder(
                    "/docs/local.html", "/secret.html", "/local-secret.html");
            // The hostname-only local origin is rejected before any request, so
            // the local server receives no hits.
            assertThat(hits).hasValue(0);
        } finally {
            other.stop(0);
        }
    }

    @Test
    void crossOriginChildSitemapTruncatesTheWalkWithoutAnIdSweep() throws IOException {
        HttpServer other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger hits = new AtomicInteger();
        other.createContext("/", exchange -> {
            hits.incrementAndGet();
            // Even though this child would only list same-origin pages, the
            // untrusted child itself must never be requested.
            respondXml(exchange, """
                    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <url><loc>%s/docs/from-untrusted-child.html</loc></url>
                    </urlset>
                    """.formatted(base));
        });
        other.start();
        try {
            String otherBase = "http://127.0.0.1:" + other.getAddress().getPort();
            server.createContext("/child-root.xml", exchange -> respondXml(exchange, """
                    <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <sitemap><loc>%s/trusted.xml</loc></sitemap>
                      <sitemap><loc>%s/untrusted.xml</loc></sitemap>
                    </sitemapindex>
                    """.formatted(base, otherBase)));
            server.createContext("/trusted.xml", exchange -> respondXml(exchange, """
                    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <url><loc>%s/docs/trusted.html</loc></url>
                    </urlset>
                    """.formatted(base)));
            PublicWebConnector connector = connector();
            SourceRecord source = source("{\"sitemap\":\"" + base + "/child-root.xml\","
                    + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

            Discovery discovery = connector.discover(source);

            assertThat(discovery.complete()).isFalse();
            // A refused child sitemap is not a document id; the whole walk is
            // partial, so no id sweep runs and nothing can be deleted.
            assertThat(discovery.allExternalIds()).isNull();
            assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                    .containsExactly("/docs/trusted.html");
            assertThat(hits).hasValue(0);
        } finally {
            other.stop(0);
        }
    }

    @Test
    void literalPrivateIpSitemapEntryIsSkipped() {
        server.createContext("/internal.xml", exchange -> respondXml(exchange, """
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <url><loc>http://10.0.0.1/x</loc></url>
                  <url><loc>%s/docs/local.html</loc></url>
                </urlset>
                """.formatted(base)));
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/internal.xml\","
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/local.html");
        // "/x" is the externalId of http://10.0.0.1/x and stays in the sweep.
        assertThat(discovery.allExternalIds()).containsExactlyInAnyOrder(
                "/docs/local.html", "/x");
        assertThat(discovery.allExternalIds()).doesNotContain("http://10.0.0.1/x");
    }

    @Test
    void entriesFilteredOutByExtensionThrowInsteadOfEmptyIdSet() {
        server.createContext("/unsupported.xml", exchange -> respondXml(exchange, """
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <url><loc>%s/docs/data.json</loc></url>
                  <url><loc>%s/docs/feed.xml</loc></url>
                </urlset>
                """.formatted(base, base)));
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/unsupported.xml\","
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        assertThatThrownBy(() -> connector.discover(source))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("includeGlobs");
    }

    @Test
    void nonHttpSitemapEntryIsSkippedAndRetainedInsteadOfAborting() {
        server.createContext("/file-scheme.xml", exchange -> respondXml(exchange, """
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <url><loc>file:///etc/passwd</loc></url>
                  <url><loc>%s/docs/local.html</loc></url>
                </urlset>
                """.formatted(base)));
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/file-scheme.xml\","
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        Discovery discovery = connector.discover(source);

        // One junk loc must not abort discovery; its id is retained so the
        // deletion sweep keeps any existing document with that id.
        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/local.html");
        assertThat(discovery.allExternalIds())
                .containsExactlyInAnyOrder("/docs/local.html", "/etc/passwd");
    }

    @Test
    void sitemapEntryWithoutPathKeepsTheFullUrlAsId() {
        server.createContext("/rootless.xml", exchange -> respondXml(exchange, """
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <url><loc>%s</loc></url>
                </urlset>
                """.formatted(base)));
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/rootless.xml\","
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        Discovery discovery = connector.discover(source);

        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly(base);
        assertThat(discovery.allExternalIds()).containsExactly(base);
    }

    @Test
    void externalIdFallsBackToTheFullUrlWhenPathAndQueryAreBlank() {
        assertThat(AbstractSitemapConnector.externalId("https://example.com"))
                .isEqualTo("https://example.com");
        assertThat(AbstractSitemapConnector.externalId("https://example.com/"))
                .isEqualTo("/");
    }

    @Test
    void veryLongPathAndQueryGetAStableCappedExternalId() {
        String path = "/" + "a".repeat(600);
        String url = "https://example.com" + path + "?q=" + "b".repeat(100);

        String id = AbstractSitemapConnector.externalId(url);

        assertThat(id).hasSize(433);
        assertThat(id.length()).isLessThanOrEqualTo(500);
        assertThat(id).startsWith(path.substring(0, 400)).contains("#");
        assertThat(AbstractSitemapConnector.externalId(url)).isEqualTo(id);
        assertThat(AbstractSitemapConnector.externalId(url + "x")).isNotEqualTo(id);
    }

    @Test
    void truncatedSitemapWalkReturnsPartialWithoutIdSweep() {
        // root(0) -> nested(1) -> deeper(2) -> too-deep(3). The fourth level is
        // refused, which truncates the walk; /docs/page.html is still found
        // through the second root child at depth 1.
        server.createContext("/deep0.xml", exchange -> respondXml(exchange, """
                <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <sitemap><loc>%s/deep1.xml</loc></sitemap>
                  <sitemap><loc>%s/deep2.xml</loc></sitemap>
                </sitemapindex>
                """.formatted(base, base)));
        server.createContext("/deep1.xml", exchange -> respondXml(exchange, """
                <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <sitemap><loc>%s/deep3.xml</loc></sitemap>
                </sitemapindex>
                """.formatted(base)));
        server.createContext("/deep2.xml", exchange -> respondXml(exchange, """
                <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <url><loc>%s/docs/page.html</loc></url>
                </urlset>
                """.formatted(base)));
        server.createContext("/deep3.xml", exchange -> respondXml(exchange, """
                <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                  <sitemap><loc>%s/deep4.xml</loc></sitemap>
                </sitemapindex>
                """.formatted(base)));
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/deep0.xml\","
                + "\"incremental\":false,\"maxPages\":0,\"requestDelayMs\":0}", null);

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.allExternalIds()).isNull();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/page.html");
    }

    @Test
    void crossOriginRedirectFailsTheDocument() throws IOException {
        HttpServer other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger hits = new AtomicInteger();
        other.createContext("/", exchange -> {
            hits.incrementAndGet();
            respondXml(exchange, "<html><body>secret</body></html>");
        });
        other.start();
        try {
            String otherBase = "http://127.0.0.1:" + other.getAddress().getPort();
            server.createContext("/redirecting/page.html", exchange -> {
                exchange.getResponseHeaders().add("Location", otherBase + "/secret.html");
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });
            PublicWebConnector connector = connector();
            SourceRecord source = source("{\"requestDelayMs\":0}", null);

            assertThatThrownBy(() -> connector.fetch(source,
                    candidate("/redirecting/page.html", "/redirecting/page.html")))
                    .isInstanceOf(ConnectorException.class)
                    .hasMessageContaining("cross-origin redirect");
            assertThat(hits).hasValue(0);
        } finally {
            other.stop(0);
        }
    }

    @Test
    void sameOriginRedirectIsFollowedManually() {
        server.createContext("/moved/page.html", exchange -> {
            exchange.getResponseHeaders().add("Location", "/conditional/page.html");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        PublicWebConnector connector = connector();
        SourceRecord source = source("{\"requestDelayMs\":0}", null);

        RawDocument raw = connector.fetch(source, candidate("/moved/page.html",
                "/moved/page.html"));

        assertThat(new String(raw.content(), StandardCharsets.UTF_8)).contains("Conditional");
    }

    @Test
    void boundedReadRejectsBodiesOverTheLimit() {
        InputStream input = new ByteArrayInputStream(
                "01234567890123456789".getBytes(StandardCharsets.UTF_8));

        assertThatThrownBy(() -> AbstractSitemapConnector.readBounded(input, 10, "test body"))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("10-byte limit");
    }

    @Test
    void exampleConfigurationBindsKindAndParsesConfig() throws IOException {
        Path example = Path.of("examples/public-web.yml");
        YamlPropertySourceLoader loader = new YamlPropertySourceLoader();
        List<PropertySource<?>> sources = loader.load("public-web",
                new FileSystemResource(example));
        StandardEnvironment environment = new StandardEnvironment();
        sources.forEach(environment.getPropertySources()::addFirst);
        Binder binder = Binder.get(environment);

        String kind = binder.bind("kb.sources[0].kind", String.class).get();
        String baseUri = binder.bind("kb.sources[0].base-uri", String.class).get();
        String licenseTag = binder.bind("kb.sources[0].license-tag", String.class).get();
        String configJson = binder.bind("kb.sources[0].config-json", String.class).get();

        assertThat(SourceKind.valueOf(kind)).isEqualTo(SourceKind.PUBLIC_WEB);
        assertThat(baseUri).isEqualTo("https://docs.example.com");
        // Public example: the license is a neutral placeholder, never COMPANY_INTERNAL.
        assertThat(licenseTag).isEqualTo("UNKNOWN");
        SourceConfig config = new SourceConfigCodec(new ObjectMapper()).parse(configJson);
        assertThat(config.sitemap()).isEqualTo("https://docs.example.com/sitemap.xml");
        assertThat(config.includeGlobsOrDefault())
                .containsExactly("docs/**", "guides/**");
        assertThat(config.excludeGlobsOrDefault())
                .containsExactly("docs/archive/**");
        assertThat(config.requestDelayMillis()).isPositive();
        assertThat(config.userAgentOrDefault()).contains("contact:");
        assertThat(connector().kind()).isEqualTo(SourceKind.PUBLIC_WEB);
    }

    private IngestCandidate candidate(String externalId, String path) {
        return new IngestCandidate(externalId, base + path, "page", "public-docs", "1.0",
                "en", "text/html");
    }

    private static DocumentRecord document(String etag, String lastModified) {
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        return new DocumentRecord(1L, 1L, "/conditional/page.html",
                "http://127.0.0.1:1/conditional/page.html", "page", "public-docs", "1.0",
                "en", "text/html", "TEST", "hash", etag, lastModified, "raw/a", 1L,
                DocumentStatus.ACTIVE, now, now);
    }

    private PublicWebConnector connector() {
        return new PublicWebConnector(new SourceConfigCodec(new ObjectMapper()));
    }

    private SourceRecord source(String config, Instant lastSyncAt) {
        return new SourceRecord(1L, SourceKind.PUBLIC_WEB, "public-docs",
                base, "UNKNOWN", config, true, lastSyncAt);
    }

    private void capture(HttpExchange exchange) {
        userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
        ifNoneMatch.set(exchange.getRequestHeaders().getFirst("If-None-Match"));
    }

    private static void respondXml(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/xml");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
