package io.github.dkruempe.kb.rerank;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.OnnxGuardrails;
import org.junit.jupiter.api.Test;

/**
 * Real-model smoke test. Skipped when the reranker has not been downloaded
 * (see {@code scripts/download-reranker.sh}), so CI stays offline-friendly.
 */
class OnnxCrossEncoderModelTest {

    @Test
    void clampsUnsafeThreadAndBatchSettingsWithoutLoadingTheModel() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setModelPath("/nonexistent/kb-rerank-test.onnx");
        properties.getRerank().setTokenizerPath("/nonexistent/kb-rerank-test.json");
        properties.getRerank().setThreads(8);
        properties.getRerank().setBatchSize(32);

        try (OnnxCrossEncoderModel model = new OnnxCrossEncoderModel(properties)) {
            assertThat(model.effectiveThreads()).isEqualTo(2);
            assertThat(model.effectiveBatchSize()).isEqualTo(8);
            assertThat(model.available()).isFalse();
        }
    }

    @Test
    void resolvesAutoThreadsFromTheAvailableProcessors() {
        KbProperties properties = new KbProperties();
        properties.getRerank().setModelPath("/nonexistent/kb-rerank-test.onnx");
        properties.getRerank().setTokenizerPath("/nonexistent/kb-rerank-test.json");
        properties.getRerank().setThreads(0);

        int expected = OnnxGuardrails.resolveThreads(0,
                Runtime.getRuntime().availableProcessors(), "kb.rerank.threads");

        try (OnnxCrossEncoderModel model = new OnnxCrossEncoderModel(properties)) {
            assertThat(model.effectiveThreads()).isEqualTo(expected);
        }
    }

    @Test
    void availabilityDoesNotDependOnTheRerankFeatureFlag() {
        Path modelPath = Path.of("data/models/mmarco-mMiniLMv2-L12-H384-v1.onnx");
        Path tokenizerPath = Path.of("data/models/mmarco-mMiniLMv2-L12-H384-v1.tokenizer.json");
        assumeTrue(Files.isRegularFile(modelPath) && Files.isRegularFile(tokenizerPath),
                "rerank model not downloaded");

        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(false);
        properties.getRerank().setModelPath(modelPath.toAbsolutePath().toString());
        properties.getRerank().setTokenizerPath(tokenizerPath.toAbsolutePath().toString());

        try (OnnxCrossEncoderModel model = new OnnxCrossEncoderModel(properties)) {
            assertThat(model.available()).isTrue();
        }
    }

    @Test
    void ranksTheRelevantPassageHigher() {
        Path modelPath = Path.of("data/models/mmarco-mMiniLMv2-L12-H384-v1.onnx");
        Path tokenizerPath = Path.of("data/models/mmarco-mMiniLMv2-L12-H384-v1.tokenizer.json");
        assumeTrue(Files.isRegularFile(modelPath) && Files.isRegularFile(tokenizerPath),
                "rerank model not downloaded");

        KbProperties properties = new KbProperties();
        properties.getRerank().setEnabled(true);
        properties.getRerank().setModelPath(modelPath.toAbsolutePath().toString());
        properties.getRerank().setTokenizerPath(tokenizerPath.toAbsolutePath().toString());
        properties.getRerank().setBatchSize(2);

        try (OnnxCrossEncoderModel model = new OnnxCrossEncoderModel(properties)) {
            assertThat(model.available()).isTrue();

            double[] scores = model.score("How do I lock a table explicitly?", List.of(
                    "LOCK TABLE table-name IN EXCLUSIVE MODE acquires an exclusive lock.",
                    "Sending an email with JavaMailSender and SMTP."));

            assertThat(scores).hasSize(2);
            assertThat(scores[0]).isGreaterThan(scores[1]);
        }
    }
}
