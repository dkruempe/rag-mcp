package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OnnxGuardrailsTest {

    @Test
    void keepsExplicitThreadCountsUpToTheStableMaximum() {
        assertThat(OnnxGuardrails.resolveThreads(1, 8, "kb.embedding.threads")).isEqualTo(1);
        assertThat(OnnxGuardrails.resolveThreads(2, 1, "kb.rerank.threads")).isEqualTo(2);
    }

    @Test
    void clampsUnsafeThreadCountsToTheStableMaximum() {
        assertThat(OnnxGuardrails.resolveThreads(4, 8, "kb.embedding.threads")).isEqualTo(2);
        assertThat(OnnxGuardrails.clampThreads(4, "kb.embedding.threads")).isEqualTo(2);
        assertThat(OnnxGuardrails.clampThreads(64, "kb.rerank.threads")).isEqualTo(2);
    }

    @Test
    void resolvesAutoThreadsFromTheProcessorCount() {
        assertThat(OnnxGuardrails.resolveThreads(OnnxGuardrails.AUTO_THREADS, 1,
                "kb.embedding.threads")).isEqualTo(1);
        assertThat(OnnxGuardrails.resolveThreads(OnnxGuardrails.AUTO_THREADS, 2,
                "kb.embedding.threads")).isEqualTo(1);
        assertThat(OnnxGuardrails.resolveThreads(OnnxGuardrails.AUTO_THREADS, 3,
                "kb.rerank.threads")).isEqualTo(1);
        assertThat(OnnxGuardrails.resolveThreads(OnnxGuardrails.AUTO_THREADS, 4,
                "kb.embedding.threads")).isEqualTo(2);
        assertThat(OnnxGuardrails.resolveThreads(OnnxGuardrails.AUTO_THREADS, 8,
                "kb.rerank.threads")).isEqualTo(2);
    }

    @Test
    void clampsUnsafeBatchSizesToTheStableMaximum() {
        assertThat(OnnxGuardrails.clampBatchSize(16, "kb.embedding.batch-size")).isEqualTo(8);
        assertThat(OnnxGuardrails.clampBatchSize(1_000, "kb.rerank.batch-size")).isEqualTo(8);
    }

    @Test
    void keepsSafeValuesUnchanged() {
        assertThat(OnnxGuardrails.clampBatchSize(5, "kb.rerank.batch-size")).isEqualTo(5);
        assertThat(OnnxGuardrails.clampBatchSize(8, "kb.embedding.batch-size")).isEqualTo(8);
    }

    @Test
    void raisesNonPositiveValuesToTheMinimum() {
        assertThat(OnnxGuardrails.resolveThreads(-3, 8, "kb.rerank.threads")).isEqualTo(1);
        assertThat(OnnxGuardrails.clampBatchSize(0, "kb.embedding.batch-size")).isEqualTo(1);
        assertThat(OnnxGuardrails.clampBatchSize(-8, "kb.rerank.batch-size")).isEqualTo(1);
    }
}
