package io.github.dkruempe.kb.embed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.OnnxGuardrails;
import org.junit.jupiter.api.Test;

/**
 * Real-model smoke test. Skipped when the model has not been downloaded
 * (see {@code scripts/download-model.sh}), so CI stays offline-friendly.
 */
class OnnxEmbeddingModelTest {

    @Test
    void clampsUnsafeThreadAndBatchSettingsWithoutLoadingTheModel() {
        KbProperties properties = new KbProperties();
        properties.getEmbedding().setModelPath("/nonexistent/kb-embedding-test.onnx");
        properties.getEmbedding().setTokenizerPath("/nonexistent/kb-embedding-test.json");
        properties.getEmbedding().setThreads(4);
        properties.getEmbedding().setBatchSize(16);

        try (OnnxEmbeddingModel model = new OnnxEmbeddingModel(properties)) {
            assertThat(model.effectiveThreads()).isEqualTo(2);
            assertThat(model.effectiveBatchSize()).isEqualTo(8);
            assertThat(model.available()).isFalse();
        }
    }

    @Test
    void resolvesAutoThreadsFromTheAvailableProcessors() {
        KbProperties properties = new KbProperties();
        properties.getEmbedding().setModelPath("/nonexistent/kb-embedding-test.onnx");
        properties.getEmbedding().setTokenizerPath("/nonexistent/kb-embedding-test.json");
        properties.getEmbedding().setThreads(0);

        int expected = OnnxGuardrails.resolveThreads(0,
                Runtime.getRuntime().availableProcessors(), "kb.embedding.threads");

        try (OnnxEmbeddingModel model = new OnnxEmbeddingModel(properties)) {
            assertThat(model.effectiveThreads()).isEqualTo(expected);
        }
    }

    @Test
    void embedsRelatedPassageCloserThanUnrelatedOne() {
        Path modelPath = Path.of("data/models/multilingual-e5-small.onnx");
        Path tokenizerPath = Path.of("data/models/tokenizer.json");
        assumeTrue(Files.isRegularFile(modelPath) && Files.isRegularFile(tokenizerPath),
                "embedding model not downloaded");

        KbProperties properties = new KbProperties();
        properties.getEmbedding().setModel("multilingual-e5-small");
        properties.getEmbedding().setDim(384);
        properties.getEmbedding().setModelPath(modelPath.toAbsolutePath().toString());
        properties.getEmbedding().setTokenizerPath(tokenizerPath.toAbsolutePath().toString());
        properties.getEmbedding().setBatchSize(2);

        try (OnnxEmbeddingModel model = new OnnxEmbeddingModel(properties)) {
            assertThat(model.available()).isTrue();
            assertThat(model.dimension()).isEqualTo(384);

            float[] query = model.embedQuery("How do I lock a database table explicitly?");
            List<float[]> passages = model.embedPassages(List.of(
                    "LOCK TABLE table-name IN EXCLUSIVE MODE acquires an exclusive lock.",
                    "Sending an email with JavaMailSender and SMTP."));

            assertThat(dot(query, passages.get(0))).isGreaterThan(dot(query, passages.get(1)));
            assertThat(norm(query)).isCloseTo(1.0, within(1e-4));
            assertThat(norm(passages.get(0))).isCloseTo(1.0, within(1e-4));
        }
    }

    @Test
    void refusesEmbeddingAfterClose() {
        Path modelPath = Path.of("data/models/multilingual-e5-small.onnx");
        Path tokenizerPath = Path.of("data/models/tokenizer.json");
        assumeTrue(Files.isRegularFile(modelPath) && Files.isRegularFile(tokenizerPath),
                "embedding model not downloaded");

        KbProperties properties = new KbProperties();
        properties.getEmbedding().setModel("multilingual-e5-small");
        properties.getEmbedding().setDim(384);
        properties.getEmbedding().setModelPath(modelPath.toAbsolutePath().toString());
        properties.getEmbedding().setTokenizerPath(tokenizerPath.toAbsolutePath().toString());

        try (OnnxEmbeddingModel model = new OnnxEmbeddingModel(properties)) {
            assertThat(model.embedQuery("before shutdown")).isNotEmpty();
            model.close();

            assertThatThrownBy(() -> model.embedQuery("after shutdown"))
                    .isInstanceOf(IllegalStateException.class)
                    .hasMessageContaining("shutting down");
        }
    }

    private static double dot(float[] left, float[] right) {
        double sum = 0.0;
        for (int i = 0; i < left.length; i++) {
            sum += (double) left[i] * right[i];
        }
        return sum;
    }

    private static double norm(float[] vector) {
        return Math.sqrt(dot(vector, vector));
    }
}
