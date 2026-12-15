package io.github.dkruempe.kb.answer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.IOException;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import com.sun.net.httpserver.HttpServer;
import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class OllamaAnswerProviderTest {

    private HttpServer server;
    private final AtomicReference<String> lastBody = new AtomicReference<>();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/api/tags", exchange -> {
            byte[] response = "{\"models\":[]}".getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.createContext("/api/generate", exchange -> {
            lastBody.set(new String(exchange.getRequestBody().readAllBytes(),
                    StandardCharsets.UTF_8));
            byte[] response = ("{\"response\":\"Answer with citation [7:L1-L2].\"}")
                    .getBytes(StandardCharsets.UTF_8);
            exchange.sendResponseHeaders(200, response.length);
            exchange.getResponseBody().write(response);
            exchange.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void sendsTheEvidenceAndReturnsTheGeneratedText() {
        OllamaAnswerProvider provider = new OllamaAnswerProvider(properties(
                "http://127.0.0.1:" + server.getAddress().getPort()));

        AnswerDraft draft = provider.generate(new AnswerRequest("question?",
                List.of(new Evidence(7L, 42L, "Manual", "[42:L1-L2]", "Evidence text.")), 500));

        assertThat(provider.id()).isEqualTo("ollama");
        assertThat(provider.available()).isTrue();
        assertThat(draft.text()).contains("[7:L1-L2]");
        assertThat(lastBody.get()).contains("\"model\":\"qwen2.5:3b\"")
                .contains("\"stream\":false")
                .contains("\"temperature\":0")
                .contains("Evidence text.");
    }

    @Test
    void aNon200ResponseIsAnAnswerException() {
        server.removeContext("/api/generate");
        server.createContext("/api/generate", exchange -> {
            exchange.sendResponseHeaders(500, -1);
            exchange.close();
        });
        OllamaAnswerProvider provider = new OllamaAnswerProvider(properties(
                "http://127.0.0.1:" + server.getAddress().getPort()));

        assertThatThrownBy(() -> provider.generate(new AnswerRequest("q",
                List.of(new Evidence(7L, 42L, "M", "[42:L1-L2]", "x")), 100)))
                .isInstanceOf(AnswerException.class);
    }

    @Test
    void noEndpointMeansNotAvailable() {
        assertThat(new OllamaAnswerProvider(properties("")).available()).isFalse();
    }

    @Test
    void anUnreachableEndpointIsNotAvailable() {
        OllamaAnswerProvider provider = new OllamaAnswerProvider(
                properties("http://127.0.0.1:1"));

        assertThat(provider.available()).isFalse();
    }

    private static KbProperties properties(String endpoint) {
        KbProperties properties = new KbProperties();
        properties.getAnswer().setProvider("ollama");
        properties.getAnswer().setEndpoint(endpoint);
        properties.getAnswer().setModel("qwen2.5:3b");
        properties.getAnswer().setTimeoutSeconds(5);
        return properties;
    }
}
