package org.example.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicReference;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfigCodec;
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

    private IbmDocsConnector connector() {
        return new IbmDocsConnector(new SourceConfigCodec(new ObjectMapper()));
    }

    private static SourceRecord source(String config) {
        return new SourceRecord(1L, SourceKind.IBM_DOCS, "ibm-db2",
                "https://www.ibm.com/docs/en/db2/11.5.x", "IBM_COPYRIGHT", config, true,
                Instant.parse("2026-10-21T00:00:00Z"));
    }

    private void capture(HttpExchange exchange) {
        userAgent.set(exchange.getRequestHeaders().getFirst("User-Agent"));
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
