package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class OnnxGuardrailsTest {

    @Test
    void clampsUnsafeThreadCountsToTheStableMaximum() {
        assertThat(OnnxGuardrails.clampThreads(4, "kb.embedding.threads")).isEqualTo(2);
        assertThat(OnnxGuardrails.clampThreads(64, "kb.rerank.threads")).isEqualTo(2);
    }

    @Test
    void clampsUnsafeBatchSizesToTheStableMaximum() {
        assertThat(OnnxGuardrails.clampBatchSize(16, "kb.embedding.batch-size")).isEqualTo(8);
        assertThat(OnnxGuardrails.clampBatchSize(1_000, "kb.rerank.batch-size")).isEqualTo(8);
    }

    @Test
    void keepsSafeValuesUnchanged() {
        assertThat(OnnxGuardrails.clampThreads(1, "kb.embedding.threads")).isEqualTo(1);
        assertThat(OnnxGuardrails.clampThreads(2, "kb.rerank.threads")).isEqualTo(2);
        assertThat(OnnxGuardrails.clampBatchSize(5, "kb.rerank.batch-size")).isEqualTo(5);
        assertThat(OnnxGuardrails.clampBatchSize(8, "kb.embedding.batch-size")).isEqualTo(8);
    }

    @Test
    void raisesNonPositiveValuesToTheMinimum() {
        assertThat(OnnxGuardrails.clampThreads(0, "kb.embedding.threads")).isEqualTo(1);
        assertThat(OnnxGuardrails.clampThreads(-3, "kb.rerank.threads")).isEqualTo(1);
        assertThat(OnnxGuardrails.clampBatchSize(0, "kb.embedding.batch-size")).isEqualTo(1);
        assertThat(OnnxGuardrails.clampBatchSize(-8, "kb.rerank.batch-size")).isEqualTo(1);
    }
}
