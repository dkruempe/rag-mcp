package org.example.kb.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Hard bounds for the ONNX Runtime thread and batch settings.
 *
 * <p>{@code threads=4}/{@code batch-size=16} triggered a native SIGSEGV in
 * {@code libonnxruntime.so} on the reference host. A native crash cannot be
 * caught from Java, so unsafe values are clamped where the model sessions are
 * created instead of trusting the configuration. The warning is deliberate:
 * an operator who sets a higher value must see that it was not applied.</p>
 */
public final class OnnxGuardrails {

    /** Highest intra-op thread count that has been stable in production. */
    public static final int MAX_THREADS = 2;
    /** Highest embedding/rerank batch size that has been stable in production. */
    public static final int MAX_BATCH_SIZE = 8;

    static final int MIN_THREADS = 1;
    static final int MIN_BATCH_SIZE = 1;

    private static final Logger log = LoggerFactory.getLogger(OnnxGuardrails.class);

    private OnnxGuardrails() {
    }

    /** Clamps {@code kb.embedding.threads}, {@code kb.rerank.threads} to 1..2. */
    public static int clampThreads(int requested, String property) {
        return clamp(requested, MIN_THREADS, MAX_THREADS, property);
    }

    /** Clamps {@code kb.embedding.batch-size}, {@code kb.rerank.batch-size} to 1..8. */
    public static int clampBatchSize(int requested, String property) {
        return clamp(requested, MIN_BATCH_SIZE, MAX_BATCH_SIZE, property);
    }

    private static int clamp(int requested, int min, int max, String property) {
        int effective = Math.min(max, Math.max(min, requested));
        if (effective != requested) {
            log.warn("ONNX guardrail: {}={} is outside the safe range {}-{}; using {}. "
                            + "Values above threads={} or batch-size={} caused a native SIGSEGV in "
                            + "libonnxruntime.so. Set {}={} in the configuration to make this explicit.",
                    property, requested, min, max, effective,
                    MAX_THREADS, MAX_BATCH_SIZE, property, effective);
        }
        return effective;
    }
}
