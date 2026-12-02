package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

class IbmDocsConnectorTest {

    private HttpServer server;
    private String base;
    private final AtomicReference<String> userAgent = new AtomicReference<>();
    private final AtomicReference<String> ifNoneMatch = new AtomicReference<>();
    private final AtomicReference<String> ifModifiedSince = new AtomicReference<>();

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/root.xml", exchange -> {
            capture(exchange);
            respond(exchange, """
                    <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <sitemap><loc>%s/product.xml</loc></sitemap>
                    </sitemapindex>
                    """.formatted(base));
        });
        server.createContext("/product.xml", exchange -> {
            capture(exchange);
            respond(exchange, """
                    <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
                      <url><loc>%s/docs/en/db2/11.5.x?topic=lock-table</loc><lastmod>2026-10-20</lastmod></url>
                      <url><loc>%s/docs/en/db2/11.5.x?topic=merge</loc><lastmod>2026-01-01</lastmod></url>
                      <url><loc>%s/docs/en/db2/11.5.x?topic=select</loc></url>
                    </urlset>
                    """.formatted(base, base, base));
        });
        server.createContext("/docs/", exchange -> {
            capture(exchange);
            respond(exchange, """
                    <html><body><main><h1>LOCK TABLE</h1>
                    <p>Use LOCK TABLE to lock a table explicitly.</p></main></body></html>
                    """);
        });
        server.createContext("/conditional/", exchange -> {
            capture(exchange);
            if ("\"v1\"".equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }
            byte[] bytes = ("<html><body><main><h1>LOCK TABLE</h1><p>Conditional body.</p>"
                    + "</main></body></html>").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.getResponseHeaders().add("ETag", "\"v1\"");
            exchange.getResponseHeaders().add("Last-Modified", "Wed, 21 Oct 2026 07:28:00 GMT");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.createContext("/transient/", exchange -> {
            exchange.getResponseHeaders().add("Retry-After", "0");
            exchange.sendResponseHeaders(503, -1);
            exchange.close();
        });
        server.createContext("/permanent/", exchange -> {
            exchange.sendResponseHeaders(403, -1);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void expandsSitemapIndexAndFiltersIncrementalEntries() {
        IbmDocsConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/root.xml\","
                + "\"maxPages\":0,\"incremental\":true,\"requestDelayMs\":0}");

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/en/db2/11.5.x?topic=lock-table",
                        "/docs/en/db2/11.5.x?topic=select");
        assertThat(discovery.allExternalIds()).hasSize(3);
        assertThat(userAgent.get()).contains("contact:");
    }

    @Test
    void maxPagesLimitsCandidatesButKeepsFullDeletionSweep() {
        IbmDocsConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/root.xml\","
                + "\"maxPages\":1,\"incremental\":false,\"requestDelayMs\":0}");

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.candidates()).hasSize(1);
        assertThat(discovery.allExternalIds()).hasSize(3);
    }

    @Test
    void fullDiscoveryIsCompleteWithExactIdsAndSortedCandidates() {
        IbmDocsConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/root.xml\","
                + "\"maxPages\":0,\"incremental\":false,\"requestDelayMs\":0}");

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isTrue();
        assertThat(discovery.candidates()).extracting(IngestCandidate::uri).containsExactly(
                base + "/docs/en/db2/11.5.x?topic=lock-table",
                base + "/docs/en/db2/11.5.x?topic=merge",
                base + "/docs/en/db2/11.5.x?topic=select");
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId).containsExactly(
                "/docs/en/db2/11.5.x?topic=lock-table",
                "/docs/en/db2/11.5.x?topic=merge",
                "/docs/en/db2/11.5.x?topic=select");
        assertThat(discovery.allExternalIds()).containsExactlyInAnyOrder(
                "/docs/en/db2/11.5.x?topic=lock-table",
                "/docs/en/db2/11.5.x?topic=merge",
                "/docs/en/db2/11.5.x?topic=select");
    }

    @Test
    void fetchesPageContent() {
        IbmDocsConnector connector = connector();
        SourceRecord source = source("{\"sitemap\":\"" + base + "/root.xml\","
                + "\"maxPages\":1,\"incremental\":false,\"requestDelayMs\":0}");
        IngestCandidate candidate = new IngestCandidate(
                "/docs/en/db2/11.5.x?topic=lock-table",
                base + "/docs/en/db2/11.5.x?topic=lock-table",
                "lock table", "db2", "11.5", "en", "text/html");

        RawDocument raw = connector.fetch(source, candidate);

        assertThat(new String(raw.content(), StandardCharsets.UTF_8)).contains("LOCK TABLE");
        assertThat(raw.mime()).isEqualTo("text/html");
    }

    @Test
    void conditionalFetchCapturesValidatorsFrom200() {
        IbmDocsConnector connector = connector();
        SourceRecord source = source("{\"requestDelayMs\":0}");
        IngestCandidate candidate = candidate("/conditional/lock-table.html");

        RawDocument raw = connector.fetch(source, candidate, document(null, null));

        assertThat(raw.etag()).isEqualTo("\"v1\"");
        assertThat(raw.lastModified()).isEqualTo("Wed, 21 Oct 2026 07:28:00 GMT");
        assertThat(ifNoneMatch.get()).isNull();
    }

    @Test
    void conditionalFetchSendsValidatorsAndReturnsNotModified() {
        IbmDocsConnector connector = connector();
        SourceRecord source = source("{\"requestDelayMs\":0}");
        IngestCandidate candidate = candidate("/conditional/lock-table.html");

        assertThatThrownBy(() -> connector.fetch(source, candidate,
                document("\"v1\"", "Wed, 21 Oct 2026 07:28:00 GMT")))
                .isInstanceOf(NotModifiedException.class)
                .hasMessageContaining("not modified");
        assertThat(ifNoneMatch.get()).isEqualTo("\"v1\"");
        assertThat(ifModifiedSince.get()).isEqualTo("Wed, 21 Oct 2026 07:28:00 GMT");
    }

    @Test
    void transientHttpStatusIsRetryable() {
        IbmDocsConnector connector = connector();
        SourceRecord source = source("{\"requestDelayMs\":0}");

        assertThatThrownBy(() -> connector.fetch(source, candidate("/transient/page.html")))
                .isInstanceOf(TransientConnectorException.class)
                .hasMessageContaining("503");
    }

    @Test
    void clientErrorIsPermanent() {
        IbmDocsConnector connector = connector();
        SourceRecord source = source("{\"requestDelayMs\":0}");

        assertThatThrownBy(() -> connector.fetch(source, candidate("/permanent/page.html")))
                .isInstanceOf(ConnectorException.class)
                .isNotInstanceOf(TransientConnectorException.class)
                .hasMessageContaining("403");
    }

    @Test
    void derivesSitemapUrlFromIbmBaseUri() {
        assertThat(IbmDocsConnector.deriveSitemap("https://www.ibm.com/docs/en/db2/11.5.x"))
                .isEqualTo("https://www.ibm.com/docs/en/db2/0/sitemap.xml");
        assertThat(IbmDocsConnector.deriveSitemap("https://www.ibm.com/docs/en/cics-ts/"))
                .isEqualTo("https://www.ibm.com/docs/en/cics-ts/0/sitemap.xml");
        assertThat(IbmDocsConnector.deriveSitemap("https://www.ibm.com/docs/de/db2/11.5.x?topic=x"))
                .isEqualTo("https://www.ibm.com/docs/de/db2/0/sitemap.xml");
        assertThat(IbmDocsConnector.deriveSitemap("https://example.org/docs/en/db2/11.5.x"))
                .isNull();
        assertThat(IbmDocsConnector.deriveSitemap("https://www.ibm.com/docs/en/"))
                .isNull();
        assertThat(IbmDocsConnector.deriveSitemap(null)).isNull();
    }

    @Test
    void missingSitemapWithoutDerivableBaseUriKeepsClearError() {
        IbmDocsConnector connector = connector();
        SourceRecord source = new SourceRecord(1L, SourceKind.IBM_DOCS, "internal-docs",
                "https://example.org/docs/en/db2/11.5.x", "IBM_COPYRIGHT", "{}", true, null);

        assertThatThrownBy(() -> connector.discover(source))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("configJson.sitemap is required");
    }

    private IngestCandidate candidate(String path) {
        return new IngestCandidate(path, base + path, "lock table", "db2", "11.5",
                "en", "text/html");
    }

    private static DocumentRecord document(String etag, String lastModified) {
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        return new DocumentRecord(1L, 1L, "/conditional/lock-table.html",
                "http://127.0.0.1:1/conditional/lock-table.html", "lock table", "db2", "11.5",
                "en", "text/html", "TEST", "hash", etag, lastModified, "raw/a", 1L,
                DocumentStatus.ACTIVE, now, now);
    }

    private IbmDocsConnector connector() {
        return new IbmDocsConnector(new SourceConfigCodec(new ObjectMapper()));
    }

    private SourceRecord source(String config) {
        return new SourceRecord(1L, SourceKind.IBM_DOCS, "ibm-db2",
                base, "IBM_COPYRIGHT", config, true,
                Instant.parse("2026-10-21T00:00:00Z"));
    }

    private void capture(HttpExchange exchange) {
        userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
        ifNoneMatch.set(exchange.getRequestHeaders().getFirst("If-None-Match"));
        ifModifiedSince.set(exchange.getRequestHeaders().getFirst("If-Modified-Since"));
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/xml");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
