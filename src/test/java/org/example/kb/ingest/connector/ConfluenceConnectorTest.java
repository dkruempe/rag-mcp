package org.example.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfigCodec;
import org.example.kb.ingest.parse.ConfluenceStorageParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

class ConfluenceConnectorTest {

    private static final String TOKEN_ENV = "TEST_CONFLUENCE_TOKEN";

    private HttpServer server;
    private String base;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicInteger pageRequests = new AtomicInteger();

    @BeforeEach
    void startServer() throws IOException {
        System.setProperty(TOKEN_ENV, "test-token");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/rest/api/content/search", exchange -> {
            capture(exchange);
            respond(exchange, searchJson());
        });
        server.createContext("/rest/api/content", exchange -> {
            capture(exchange);
            if (exchange.getRequestURI().getPath().equals("/rest/api/content")) {
                respond(exchange, metadataJson());
            } else {
                pageRequests.incrementAndGet();
                respond(exchange, pageJson());
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        System.clearProperty(TOKEN_ENV);
    }

    @Test
    void fullDiscoveryReturnsAllPagesAndFetchesBodies() {
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\",\"product\":\"internal\",\"lang\":\"de\","
                + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":false}");

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isTrue();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("101", "102");
        assertThat(discovery.allExternalIds()).containsExactlyInAnyOrder("101", "102");
        assertThat(discovery.candidates()).allSatisfy(candidate ->
                assertThat(candidate.uri()).startsWith(base + "/spaces/ENG/pages/"));
        assertThat(authorization.get()).isEqualTo("Bearer test-token");

        RawDocument raw = connector.fetch(source, discovery.candidates().get(0));
        assertThat(new String(raw.content(), StandardCharsets.UTF_8)).contains("LOCK TABLE");
        assertThat(raw.mime()).isEqualTo(ConfluenceStorageParser.STORAGE_MIME);
        assertThat(pageRequests.get()).isEqualTo(1);
    }

    @Test
    void incrementalDiscoveryUsesCqlAndReusesCachedBody() {
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\",\"product\":\"internal\",\"lang\":\"de\","
                + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":true}");

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isFalse();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("101");
        assertThat(discovery.allExternalIds()).containsExactlyInAnyOrder("101", "102");

        RawDocument raw = connector.fetch(source, discovery.candidates().get(0));
        assertThat(new String(raw.content(), StandardCharsets.UTF_8)).contains("LOCK TABLE");
        assertThat(pageRequests.get()).isZero(); // body came from the search response
    }

    @Test
    void anonymousAccessNeedsNoToken() {
        System.clearProperty(TOKEN_ENV);
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\",\"auth\":\"none\","
                + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":false}");

        Discovery discovery = connector.discover(source);

        assertThat(discovery.complete()).isTrue();
        assertThat(authorization.get()).isNull();
    }

    @Test
    void reportsMissingToken() {
        System.clearProperty(TOKEN_ENV);
        ConfluenceConnector connector = connector();

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> connector.discover(source("{\"spaceKey\":\"ENG\","
                        + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\"}")))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining(TOKEN_ENV);
    }

    private ConfluenceConnector connector() {
        return new ConfluenceConnector(new SourceConfigCodec(new ObjectMapper()), new ObjectMapper());
    }

    private SourceRecord source(String configJson) {
        return new SourceRecord(1L, SourceKind.CONFLUENCE, "confluence", base, "COMPANY_INTERNAL",
                configJson, true, Instant.parse("2026-10-23T00:00:00Z"));
    }

    private String metadataJson() {
        return """
                {"results":[
                  {"id":"101","title":"Lock Table","_links":{"base":"%s","webui":"/spaces/ENG/pages/101/Lock+Table"}},
                  {"id":"102","title":"Email","_links":{"base":"%s","webui":"/spaces/ENG/pages/102/Email"}}
                ],"start":0,"limit":100,"size":2}
                """.formatted(base, base);
    }

    private String searchJson() {
        return """
                {"results":[
                  {"id":"101","title":"Lock Table",
                   "body":{"storage":{"value":"<h2>LOCK TABLE</h2><p>Use LOCK TABLE.</p>"}},
                   "_links":{"base":"%s","webui":"/spaces/ENG/pages/101/Lock+Table"}}
                ],"start":0,"limit":100,"size":1}
                """.formatted(base);
    }

    private String pageJson() {
        return """
                {"id":"101","title":"Lock Table",
                 "body":{"storage":{"value":"<h2>LOCK TABLE</h2><p>Use LOCK TABLE.</p>"}},
                 "_links":{"base":"%s","webui":"/spaces/ENG/pages/101/Lock+Table"}}
                """.formatted(base);
    }

    private void capture(HttpExchange exchange) {
        authorization.set(exchange.getRequestHeaders().getFirst("Authorization"));
    }

    private static void respond(HttpExchange exchange, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().add("Content-Type", "application/json");
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }
}
