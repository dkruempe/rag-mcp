package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;

/**
 * Confluence Cloud returns cursor links in {@code _links.next} instead of a
 * reliable {@code size}/{@code start} pair. These tests pin that path and the
 * safety checks around it.
 */
class ConfluenceCloudPaginationTest {

    private static final String TOKEN_ENV = "TEST_CONFLUENCE_CLOUD_TOKEN";

    private HttpServer server;
    private String base;
    private final AtomicInteger requests = new AtomicInteger();

    @BeforeEach
    void startServer() throws IOException {
        System.setProperty(TOKEN_ENV, "cloud-token");
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/rest/api/content", exchange -> {
            requests.incrementAndGet();
            String query = exchange.getRequestURI().getQuery();
            if (query != null && query.contains("start=1")) {
                respond(exchange, page("102", "Second page", null));
                return;
            }
            respond(exchange, page("101", "First page", "/rest/api/content?start=1"));
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
        System.clearProperty(TOKEN_ENV);
    }

    @Test
    void followsCloudCursorAndEnumeratesEveryPage() {
        ConfluenceConnector connector = connector();

        Discovery discovery = connector.discover(source("{\"spaceKey\":\"ENG\","
                + "\"tokenEnv\":\"" + TOKEN_ENV + "\",\"incremental\":false}"));

        assertThat(discovery.complete()).isTrue();
        assertThat(discovery.candidates()).extracting(IngestCandidate::externalId)
                .containsExactly("101", "102");
        assertThat(requests).hasValue(2);
    }

    @Test
    void rejectsCrossOriginCursorWithoutRequestingIt() throws IOException {
        HttpServer other = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        AtomicInteger hits = new AtomicInteger();
        other.createContext("/", exchange -> {
            hits.incrementAndGet();
            exchange.sendResponseHeaders(200, -1);
            exchange.close();
        });
        other.start();
        try {
            String otherBase = "http://127.0.0.1:" + other.getAddress().getPort();
            server.removeContext("/rest/api/content");
            server.createContext("/rest/api/content", exchange -> respond(exchange,
                    page("101", "First", otherBase + "/rest/api/content?start=1")));

            assertThatThrownBy(() -> connector().discover(source("{\"spaceKey\":\"ENG\","
                    + "\"tokenEnv\":\"" + TOKEN_ENV + "\",\"incremental\":false}")))
                    .isInstanceOf(ConnectorException.class)
                    .hasMessageContaining("another origin");
            assertThat(hits).hasValue(0);
        } finally {
            other.stop(0);
        }
    }

    @Test
    void detectsACursorLoop() {
        server.removeContext("/rest/api/content");
        server.createContext("/rest/api/content", exchange -> respond(exchange,
                page("101", "First", "/rest/api/content?start=0")));

        assertThatThrownBy(() -> connector().discover(source("{\"spaceKey\":\"ENG\","
                + "\"tokenEnv\":\"" + TOKEN_ENV + "\",\"incremental\":false}")))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("pagination loop");
    }

    private ConfluenceConnector connector() {
        return new ConfluenceConnector(new SourceConfigCodec(new ObjectMapper()),
                new ObjectMapper());
    }

    private SourceRecord source(String configJson) {
        return new SourceRecord(1L, SourceKind.CONFLUENCE, "confluence", base,
                "COMPANY_INTERNAL", configJson, true, Instant.parse("2026-10-23T00:00:00Z"));
    }

    private String page(String id, String title, String next) {
        String nextLink = next == null ? ""
                : ",\"_links\":{\"next\":\"" + next + "\"}";
        return """
                {"results":[
                  {"id":"%s","title":"%s","version":{"number":1},
                   "_links":{"base":"%s","webui":"/spaces/ENG/pages/%s"}}
                ]%s}
                """.formatted(id, title, base, id, nextLink);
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
