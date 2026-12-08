package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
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
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.ingest.parse.ConfluenceStorageParser;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.ObjectMapper;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

class ConfluenceConnectorTest {

    private static final String TOKEN_ENV = "TEST_CONFLUENCE_TOKEN";

    private HttpServer server;
    private String base;
    private final AtomicReference<String> authorization = new AtomicReference<>();
    private final AtomicReference<String> ifNoneMatch = new AtomicReference<>();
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
                String path = exchange.getRequestURI().getPath();
                if (path.endsWith("/503")) {
                    exchange.getResponseHeaders().add("Retry-After", "0");
                    exchange.sendResponseHeaders(503, -1);
                    exchange.close();
                    return;
                }
                if (path.endsWith("/403")) {
                    exchange.sendResponseHeaders(403, -1);
                    exchange.close();
                    return;
                }
                if ("\"v1\"".equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                    exchange.sendResponseHeaders(304, -1);
                    exchange.close();
                    return;
                }
                exchange.getResponseHeaders().add("ETag", "\"page-101\"");
                exchange.getResponseHeaders().add("Last-Modified",
                        "Fri, 23 Oct 2026 07:28:00 GMT");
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
        assertThat(raw.etag()).isEqualTo("\"page-101\"");
        assertThat(raw.lastModified()).isEqualTo("Fri, 23 Oct 2026 07:28:00 GMT");
        assertThat(pageRequests.get()).isEqualTo(1);
    }

    @Test
    void conditionalPageFetchSendsValidatorsAndReturnsNotModified() {
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\",\"product\":\"internal\",\"lang\":\"de\","
                + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":false}");
        IngestCandidate candidate = new IngestCandidate("101", base + "/spaces/ENG/pages/101",
                "Lock Table", "internal", null, "de", ConfluenceStorageParser.STORAGE_MIME);

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> connector.fetch(source, candidate, document("\"v1\"", "old-date")))
                .isInstanceOf(NotModifiedException.class)
                .hasMessageContaining("not modified");
        assertThat(ifNoneMatch.get()).isEqualTo("\"v1\"");
    }

    @Test
    void transientStatusIsRetryableAndPermanentStatusIsNot() {
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\",\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\","
                + "\"incremental\":false}");

        org.assertj.core.api.Assertions.assertThatThrownBy(() -> connector.fetch(source,
                new IngestCandidate("503", base + "/spaces/ENG/pages/503", "Busy", "internal",
                        null, "de", ConfluenceStorageParser.STORAGE_MIME)))
                .isInstanceOf(TransientConnectorException.class)
                .hasMessageContaining("503");
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> connector.fetch(source,
                new IngestCandidate("403", base + "/spaces/ENG/pages/403", "Forbidden",
                        "internal", null, "de", ConfluenceStorageParser.STORAGE_MIME)))
                .isInstanceOf(ConnectorException.class)
                .isNotInstanceOf(TransientConnectorException.class)
                .hasMessageContaining("403");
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
    void basicAuthSendsUsernameAndApiToken() {
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\",\"auth\":\"basic\","
                + "\"username\":\"me@example.com\",\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\","
                + "\"incremental\":false}");

        connector.discover(source);

        String expected = "Basic " + java.util.Base64.getEncoder().encodeToString(
                "me@example.com:test-token".getBytes(StandardCharsets.UTF_8));
        assertThat(authorization.get()).isEqualTo(expected);
    }

    @Test
    void unauthorizedResponseExplainsCloudAuth() {
        server.createContext("/rest/api/content/unauthorized", exchange -> {
            exchange.sendResponseHeaders(401, -1);
            exchange.close();
        });
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\","
                + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":false}");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> connector.fetch(source, candidate("unauthorized")))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("401")
                .hasMessageContaining("auth=basic")
                .hasMessageContaining("API token");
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

    @Test
    void sameOriginRedirectIsFollowed() {
        server.createContext("/rest/api/content/redirect", exchange -> {
            exchange.getResponseHeaders().add("Location",
                    base + "/rest/api/content/101?expand=body.storage");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\","
                + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":false}");

        RawDocument raw = connector.fetch(source, candidate("redirect"));

        assertThat(new String(raw.content(), StandardCharsets.UTF_8)).contains("LOCK TABLE");
    }

    @Test
    void crossOriginRedirectIsRejectedWithoutRequest() throws IOException {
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
            server.createContext("/rest/api/content/cross", exchange -> {
                exchange.getResponseHeaders().add("Location", otherBase + "/secret");
                exchange.sendResponseHeaders(302, -1);
                exchange.close();
            });
            ConfluenceConnector connector = connector();
            SourceRecord source = source("{\"spaceKey\":\"ENG\","
                    + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":false}");

            org.assertj.core.api.Assertions.assertThatThrownBy(
                    () -> connector.fetch(source, candidate("cross")))
                    .isInstanceOf(ConnectorException.class)
                    .hasMessageContaining("cross-origin");
            assertThat(hits).hasValue(0);
        } finally {
            other.stop(0);
        }
    }

    @Test
    void sameHostHttpToHttpsRedirectIsRejectedAndNamesBaseUri() {
        server.createContext("/rest/api/content/scheme", exchange -> {
            exchange.getResponseHeaders().add("Location",
                    "https://127.0.0.1:" + server.getAddress().getPort()
                            + "/rest/api/content/101");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\","
                + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":false}");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> connector.fetch(source, candidate("scheme")))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining(base)
                .hasMessageContaining("HTTPS");
    }

    @Test
    void errorMessagesNeverContainResponseBodiesOrQueryTokens() {
        server.createContext("/rest/api/content/leakredirect", exchange -> {
            exchange.getResponseHeaders().add("Location",
                    base + "/rest/api/content/leak?token=SECRET-QUERY");
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });
        server.createContext("/rest/api/content/leak", exchange -> {
            byte[] body = "SECRET-BODY".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(403, body.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(body);
            }
        });
        ConfluenceConnector connector = connector();
        SourceRecord source = source("{\"spaceKey\":\"ENG\","
                + "\"tokenEnv\":\"TEST_CONFLUENCE_TOKEN\",\"incremental\":false}");

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> connector.fetch(source, candidate("leakredirect")))
                .isInstanceOf(ConnectorException.class)
                .hasMessageContaining("403")
                .hasMessageNotContaining("SECRET-BODY")
                .hasMessageNotContaining("SECRET-QUERY")
                .hasMessageNotContaining("token=");
    }

    @Test
    void cleartextWarningOnlyAppliesToOffLoopbackHttpWithAuth() {
        assertThat(ConfluenceConnector.isCleartextNonLoopbackAuth(
                "http://confluence.example.com", "bearer"))
                .isTrue();
        assertThat(ConfluenceConnector.isCleartextNonLoopbackAuth(
                "http://confluence.example.com", "basic"))
                .isTrue();
        assertThat(ConfluenceConnector.isCleartextNonLoopbackAuth(
                "http://127.0.0.1:8090", "bearer"))
                .isFalse();
        assertThat(ConfluenceConnector.isCleartextNonLoopbackAuth(
                "http://localhost:8090", "bearer"))
                .isFalse();
        assertThat(ConfluenceConnector.isCleartextNonLoopbackAuth(
                "https://confluence.example.com", "bearer"))
                .isFalse();
        assertThat(ConfluenceConnector.isCleartextNonLoopbackAuth(
                "http://confluence.example.com", "none"))
                .isFalse();
    }

    private ConfluenceConnector connector() {
        return new ConfluenceConnector(new SourceConfigCodec(new ObjectMapper()), new ObjectMapper());
    }

    private SourceRecord source(String configJson) {
        return new SourceRecord(1L, SourceKind.CONFLUENCE, "confluence", base, "COMPANY_INTERNAL",
                configJson, true, Instant.parse("2026-10-23T00:00:00Z"));
    }

    private IngestCandidate candidate(String id) {
        return new IngestCandidate(id, base + "/spaces/ENG/pages/" + id, "Page " + id, "internal",
                null, "de", ConfluenceStorageParser.STORAGE_MIME);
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
        ifNoneMatch.set(exchange.getRequestHeaders().getFirst("If-None-Match"));
    }

    private static DocumentRecord document(String etag, String lastModified) {
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        return new DocumentRecord(1L, 1L, "101", "http://localhost/101", "Lock Table",
                "internal", null, "de", ConfluenceStorageParser.STORAGE_MIME, "COMPANY_INTERNAL",
                "hash", etag, lastModified, "raw/a", 1L, DocumentStatus.ACTIVE, now, now);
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
