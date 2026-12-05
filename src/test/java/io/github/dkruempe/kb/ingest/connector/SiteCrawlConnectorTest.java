package io.github.dkruempe.kb.ingest.connector;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import com.sun.net.httpserver.HttpServer;

import tools.jackson.databind.ObjectMapper;

class SiteCrawlConnectorTest {

    private HttpServer server;
    private String base;
    private final SourceConfigCodec codec = new SourceConfigCodec(new ObjectMapper());

    @BeforeEach
    void startServer() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        base = "http://127.0.0.1:" + server.getAddress().getPort();
        server.createContext("/", exchange -> {
            String path = exchange.getRequestURI().getPath();
            String body = switch (path) {
                case "/robots.txt" -> "User-agent: *\nDisallow: /private\n";
                case "/" -> page("/docs/a.html", "/docs/b.html", "/private/secret.html",
                        "https://external.invalid/elsewhere.html", "/docs/file.pdf");
                case "/docs/a.html" -> page("/docs/b.html", "/docs/deep/c.html");
                case "/docs/b.html" -> page();
                case "/docs/deep/c.html" -> page();
                default -> null;
            };
            if (body == null) {
                exchange.sendResponseHeaders(404, -1);
                exchange.close();
                return;
            }
            byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
            boolean robots = "/robots.txt".equals(path);
            exchange.getResponseHeaders().add("Content-Type",
                    robots ? "text/plain" : "text/html; charset=utf-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });
        server.start();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void crawlsSameOriginPagesAndHonoursRobotsAndGlobs() {
        SourceRecord source = source(base + "/", """
                {"product":"demo","version":"current","lang":"en","requestDelayMs":0,
                 "maxDepth":2,"includeGlobs":["docs/**"],
                 "excludeGlobs":["docs/private*.html"]}
                """);

        List<IngestCandidate> candidates = new SiteCrawlConnector(codec).discover(source)
                .candidates();

        assertThat(candidates).extracting(IngestCandidate::externalId)
                .contains("/docs/a.html", "/docs/b.html", "/docs/deep/c.html",
                        "/docs/file.pdf")
                .doesNotContain("/private/secret.html", "/docs/data.json");
        assertThat(candidates).extracting(IngestCandidate::mime)
                .contains("text/html", "application/pdf");
    }

    @Test
    void stopsAtTheConfiguredDepth() {
        SourceRecord source = source(base + "/docs/a.html", """
                {"product":"demo","requestDelayMs":0,"maxDepth":0,"includeGlobs":["docs/**"]}
                """);

        List<IngestCandidate> candidates = new SiteCrawlConnector(codec).discover(source)
                .candidates();

        assertThat(candidates).extracting(IngestCandidate::externalId)
                .containsExactly("/docs/a.html");
    }

    @Test
    void fetchesDiscoveredPagesThroughTheIngestPath() {
        SiteCrawlConnector connector = new SiteCrawlConnector(codec);
        SourceRecord source = source(base + "/", """
                {"product":"demo","requestDelayMs":0,"maxDepth":1,"includeGlobs":["docs/**"]}
                """);
        IngestCandidate page = connector.discover(source).candidates().stream()
                .filter(candidate -> candidate.externalId().equals("/docs/b.html"))
                .findFirst()
                .orElseThrow();

        RawDocument document = connector.fetch(source, page);

        assertThat(document.content()).asString(StandardCharsets.UTF_8).contains("Page");
        assertThat(document.mime()).isEqualTo("text/html");
    }

    private static String page(String... links) {
        StringBuilder html = new StringBuilder("<html><body><h1>Page</h1><p>Text.</p>");
        for (String link : links) {
            html.append("<a href=\"").append(link).append("\">link</a>");
        }
        return html.append("</body></html>").toString();
    }

    private static SourceRecord source(String baseUri, String config) {
        return new SourceRecord(1L, SourceKind.SITE_CRAWL, "crawl-site", baseUri,
                "COMPANY_INTERNAL", config, true, null);
    }
}
