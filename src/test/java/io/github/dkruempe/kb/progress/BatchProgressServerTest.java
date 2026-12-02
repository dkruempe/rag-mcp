package io.github.dkruempe.kb.progress;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

class BatchProgressServerTest {

    @Test
    void servesHtmlAndJsonWithoutSpringWeb(@TempDir Path home) throws Exception {
        int port;
        try (ServerSocket socket = new ServerSocket(0)) {
            port = socket.getLocalPort();
        }

        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        properties.getProgress().setPort(port);
        properties.getProgress().setBind("127.0.0.1");

        IngestProgressTracker tracker = new IngestProgressTracker(properties);
        tracker.begin(9L, "ibm-db2", true, IngestProgressTracker.Phase.INGEST,
                "documents", 10, "Parsing");
        tracker.advance(4);

        BatchProgressServer server = new BatchProgressServer(tracker, properties);
        server.start();
        try {
            HttpClient client = HttpClient.newHttpClient();
            HttpResponse<String> json = client.send(HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + port + "/api/progress"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(json.statusCode()).isEqualTo(200);
            assertThat(json.body()).contains("\"status\":\"RUNNING\"");
            assertThat(json.body()).contains("\"processed\":4");
            assertThat(json.body()).contains("\"total\":10");

            HttpResponse<String> html = client.send(HttpRequest.newBuilder(
                            URI.create("http://127.0.0.1:" + port + "/"))
                    .GET().build(), HttpResponse.BodyHandlers.ofString());
            assertThat(html.statusCode()).isEqualTo(200);
            assertThat(html.body()).contains("kb ingest progress");
        } finally {
            server.stop();
        }
    }

    @Test
    void staysDisabledWithoutAPort(@TempDir Path home) {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        IngestProgressTracker tracker = new IngestProgressTracker(properties);
        BatchProgressServer server = new BatchProgressServer(tracker, properties);

        assertThat(server.enabled()).isFalse();
        server.start();
        server.stop();
    }
}
