package io.github.dkruempe.kb.config;

import org.springframework.stereotype.Component;

/**
 * Holds the result of the startup ONNX self-tests so health can distinguish
 * "model intentionally unavailable" (keyword-only install, still READY) from
 * "model was present but failed to load or infer" (fallback, DEGRADED).
 *
 * <p>The state is written once during bean initialization by
 * {@link EmbeddingWarmup} and only read afterwards. A native SIGSEGV cannot be
 * recorded here because the process dies; the JVM crash log and the health
 * fallback cover the cases Java can observe.</p>
 */
@Component
public class OnnxSelfTestState {

    public static final String NOT_RUN = "not_run";
    public static final String SKIPPED = "skipped";
    public static final String PASSED = "passed";
    public static final String FAILED = "failed";

    public record Result(String status, String detail, long durationMs) {

        public Result {
            detail = detail == null ? "" : detail;
        }

        public static Result notRun() {
            return new Result(NOT_RUN, "", 0L);
        }

        public static Result skipped(String detail) {
            return new Result(SKIPPED, detail, 0L);
        }

        public static Result passed(long durationMs) {
            return new Result(PASSED, "", durationMs);
        }

        public static Result failed(String detail, long durationMs) {
            return new Result(FAILED, detail, durationMs);
        }

        public boolean failed() {
            return FAILED.equals(status);
        }
    }

    private volatile Result embedding = Result.notRun();
    private volatile Result rerank = Result.notRun();

    public Result embedding() {
        return embedding;
    }

    public Result rerank() {
        return rerank;
    }

    public void recordEmbedding(Result result) {
        if (result != null) {
            embedding = result;
        }
    }

    public void recordRerank(Result result) {
        if (result != null) {
            rerank = result;
        }
    }
}
