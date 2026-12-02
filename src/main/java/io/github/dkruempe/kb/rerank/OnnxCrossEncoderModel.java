package io.github.dkruempe.kb.rerank;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicBoolean;

import ai.djl.huggingface.tokenizers.Encoding;
import ai.djl.huggingface.tokenizers.HuggingFaceTokenizer;
import ai.onnxruntime.OnnxTensor;
import ai.onnxruntime.OnnxValue;
import ai.onnxruntime.OrtEnvironment;
import ai.onnxruntime.OrtException;
import ai.onnxruntime.OrtSession;
import ai.onnxruntime.TensorInfo;
import jakarta.annotation.PreDestroy;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.OnnxGuardrails;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * ONNX Runtime implementation of a multilingual cross-encoder
 * ({@code mmarco-mMiniLMv2-L12-H384-v1}). The model takes a query/passage pair
 * and emits one logit; only the final top-N hits are scored, so the extra
 * inference stays inside the latency budget while the retrieval itself keeps
 * using the cheap bi-encoder.
 *
 * <p>Loading is lazy and a missing model degrades to "no rerank" with a single
 * warning instead of failing startup. Scoring is synchronized because the ONNX
 * session and the tokenizer are shared; the internal batches of one call still
 * overlap on the session's intra-op pool.
 */
@Component
public class OnnxCrossEncoderModel implements CrossEncoderModel {

    private static final Logger log = LoggerFactory.getLogger(OnnxCrossEncoderModel.class);
    private static final AtomicBoolean MISSING_LOGGED = new AtomicBoolean();

    /** Fixed short pair that validates a freshly loaded session. */
    static final String LOAD_SELF_TEST_QUERY = "kb onnx load self-test";
    static final String LOAD_SELF_TEST_PASSAGE = "The database lock is released at commit.";

    private final KbProperties.Rerank config;
    private final Path modelPath;
    private final Path tokenizerPath;
    private final int threads;
    private final boolean threadsFromAuto;
    private final int batchSize;

    private volatile boolean initialized;
    private volatile boolean failed;
    private volatile OrtSession session;
    private volatile HuggingFaceTokenizer tokenizer;
    private volatile String outputName;
    private volatile java.util.concurrent.ExecutorService parallelPool;

    public OnnxCrossEncoderModel(KbProperties properties) {
        this.config = properties.getRerank();
        this.modelPath = Path.of(config.getModelPath()).toAbsolutePath().normalize();
        this.tokenizerPath = Path.of(config.getTokenizerPath()).toAbsolutePath().normalize();
        // Resolve where the session is created; the properties stay untouched.
        this.threadsFromAuto = config.getThreads() == OnnxGuardrails.AUTO_THREADS;
        this.threads = OnnxGuardrails.resolveThreads(config.getThreads(),
                Runtime.getRuntime().availableProcessors(), "kb.rerank.threads");
        this.batchSize = OnnxGuardrails.clampBatchSize(config.getBatchSize(),
                "kb.rerank.batch-size");
    }

    /** Effective intra-op thread count after the hard guardrail. */
    int effectiveThreads() {
        return threads;
    }

    /** Effective inference batch size after the hard guardrail. */
    int effectiveBatchSize() {
        return batchSize;
    }

    @Override
    public String modelId() {
        return config.getModel();
    }

    @Override
    public boolean available() {
        // Model availability is independent of the chunk-rerank feature flag:
        // the opt-in passage cascade shares this model while the chunk reranker
        // may be disabled. CrossEncoderReranker gates its own feature flag.
        if (failed) {
            return false;
        }
        if (!Files.isRegularFile(modelPath) || !Files.isRegularFile(tokenizerPath)) {
            if (MISSING_LOGGED.compareAndSet(false, true)) {
                log.warn("Rerank model files missing ({} / {}); hybrid search keeps its "
                        + "retrieval order", modelPath, tokenizerPath);
            }
            return false;
        }
        return true;
    }

    @Override
    public synchronized double[] score(String query, List<String> passages) {
        if (!available() || passages == null || passages.isEmpty()) {
            return new double[0];
        }
        initialize();
        if (session == null || tokenizer == null) {
            return new double[0];
        }
        try {
            List<Encoding> encodings = new ArrayList<>(passages.size());
            for (String passage : passages) {
                encodings.add(tokenizer.encode(query == null ? "" : query,
                        passage == null ? "" : passage));
            }
            double[] scores = new double[passages.size()];
            int batches = (encodings.size() + batchSize - 1) / batchSize;
            if (batches <= 1) {
                double[] batch = scoreBatch(encodings);
                System.arraycopy(batch, 0, scores, 0, batch.length);
                return scores;
            }
            // One run per batch, but the runs overlap: the session's intra-op pool
            // schedules two independent graphs instead of one, which keeps the
            // cores busy while a single small batch cannot. Rows, masks and batch
            // composition stay unchanged, so the logits are identical.
            int parallelism = Math.min(2, batches);
            List<Future<double[]>> futures = new ArrayList<>(batches);
            List<Integer> starts = new ArrayList<>(batches);
            for (int start = 0; start < encodings.size(); start += batchSize) {
                int from = start;
                int to = Math.min(encodings.size(), start + batchSize);
                starts.add(from);
                futures.add(parallelPool(parallelism).submit(
                        () -> scoreBatch(encodings.subList(from, to))));
            }
            for (int index = 0; index < futures.size(); index++) {
                double[] batch;
                try {
                    batch = futures.get(index).get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException("Rerank batch interrupted", e);
                } catch (ExecutionException e) {
                    throw new IllegalStateException("Rerank batch failed: "
                            + e.getCause(), e.getCause());
                }
                System.arraycopy(batch, 0, scores, starts.get(index), batch.length);
            }
            return scores;
        } catch (RuntimeException e) {
            log.warn("Cross-encoder scoring failed; keeping retrieval order: {}",
                    e.getMessage());
            return new double[0];
        }
    }

    private double[] scoreBatch(List<Encoding> encodings) {
        int batch = encodings.size();
        int maxLength = 0;
        for (Encoding encoding : encodings) {
            maxLength = Math.max(maxLength, encoding.getIds().length);
        }
        int padId = Math.max(0, config.getPadTokenId());
        long[] ids = new long[batch * maxLength];
        long[] mask = new long[batch * maxLength];
        long[] typeIds = new long[batch * maxLength];
        java.util.Arrays.fill(ids, padId);
        for (int row = 0; row < batch; row++) {
            Encoding encoding = encodings.get(row);
            long[] rowIds = encoding.getIds();
            long[] rowMask = encoding.getAttentionMask();
            long[] rowTypes = encoding.getTypeIds();
            System.arraycopy(rowIds, 0, ids, row * maxLength, rowIds.length);
            System.arraycopy(rowMask, 0, mask, row * maxLength, rowMask.length);
            if (rowTypes != null && rowTypes.length == rowIds.length) {
                System.arraycopy(rowTypes, 0, typeIds, row * maxLength, rowTypes.length);
            }
        }

        long[] shape = new long[] {batch, maxLength};
        Map<String, OnnxTensor> inputs = new LinkedHashMap<>();
        try (OnnxTensor idTensor = OnnxTensor.createTensor(environment(),
                LongBuffer.wrap(ids), shape);
                OnnxTensor maskTensor = OnnxTensor.createTensor(environment(),
                        LongBuffer.wrap(mask), shape)) {
            inputs.put(inputName("input_ids"), idTensor);
            inputs.put(inputName("attention_mask"), maskTensor);
            String typeInput = inputNameOrNull("token_type_ids");
            OnnxTensor typeTensor = null;
            try {
                if (typeInput != null) {
                    typeTensor = OnnxTensor.createTensor(environment(),
                            LongBuffer.wrap(typeIds), shape);
                    inputs.put(typeInput, typeTensor);
                }
                try (OrtSession.Result result = session.run(inputs)) {
                    OnnxValue value = result.get(outputName).orElseGet(() -> result.get(0));
                    if (!(value instanceof OnnxTensor tensor)) {
                        throw new IllegalStateException("Rerank output is not a float tensor");
                    }
                    return logits(tensor, batch);
                }
            } finally {
                if (typeTensor != null) {
                    typeTensor.close();
                }
            }
        } catch (OrtException e) {
            throw new IllegalStateException("Cross-encoder inference failed: " + e.getMessage(), e);
        }
    }

    private static double[] logits(OnnxTensor tensor, int batch) {
        TensorInfo info = (TensorInfo) tensor.getInfo();
        long[] shape = info.getShape();
        FloatBuffer buffer = tensor.getFloatBuffer();
        double[] scores = new double[batch];
        if (shape.length == 1) {
            for (int row = 0; row < batch; row++) {
                scores[row] = buffer.get(row);
            }
            return scores;
        }
        if (shape.length != 2 || shape[0] != batch) {
            throw new IllegalStateException("Unexpected rerank shape: "
                    + java.util.Arrays.toString(shape));
        }
        int labels = (int) shape[1];
        for (int row = 0; row < batch; row++) {
            // Single-label sequence classification: logits[batch, 1].
            scores[row] = buffer.get(row * labels);
        }
        return scores;
    }

    private String inputName(String logical) {
        String name = inputNameOrNull(logical);
        if (name == null) {
            throw new IllegalStateException("Rerank model has no input named '" + logical
                    + "' (inputs: " + session.getInputNames() + ")");
        }
        return name;
    }

    private String inputNameOrNull(String logical) {
        for (String name : session.getInputNames()) {
            if (name.equals(logical) || name.contains(logical)) {
                return name;
            }
        }
        return null;
    }

    private synchronized void initialize() {
        if (initialized) {
            return;
        }
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            options.setIntraOpNumThreads(threads);
            options.setInterOpNumThreads(1);
            // A single query at a time on loopback: idle worker threads must sleep
            // instead of spinning while Lucene/DB work runs between two searches.
            options.addConfigEntry("session.intra_op.allow_spinning", "0");
            options.addConfigEntry("session.inter_op.allow_spinning", "0");
            session = environment().createSession(modelPath.toString(), options);
            tokenizer = HuggingFaceTokenizer.builder()
                    .optTokenizerPath(tokenizerPath)
                    .optAddSpecialTokens(true)
                    .optTruncation(true)
                    .optMaxLength(Math.max(32, config.getMaxLength()))
                    .optPadding(false)
                    .build();
            outputName = session.getOutputNames().stream()
                    .filter(name -> name.contains("logits"))
                    .findFirst()
                    .orElseGet(() -> session.getOutputNames().iterator().next());
            // Validate with one short pair so a broken export fails at load time.
            double[] probe = scoreBatch(List.of(tokenizer.encode(LOAD_SELF_TEST_QUERY,
                    LOAD_SELF_TEST_PASSAGE)));
            if (probe.length != 1 || !Double.isFinite(probe[0])) {
                throw new IllegalStateException("Rerank load self-test returned "
                        + java.util.Arrays.toString(probe));
            }
            initialized = true;
            log.info("Rerank model '{}' loaded from {} (maxLength={}, threads={}{}, batch={})",
                    config.getModel(), modelPath, config.getMaxLength(), threads,
                    threadsFromAuto ? " auto" : "", batchSize);
        } catch (IOException | OrtException | RuntimeException | LinkageError e) {
            failed = true;
            initialized = true;
            close();
            log.error("Cannot load rerank model {}: {}", modelPath, e.getMessage(), e);
        }
    }

    private OrtEnvironment environment() {
        return OrtEnvironment.getEnvironment();
    }

    private synchronized ExecutorService parallelPool(int threads) {
        if (parallelPool == null || ((ThreadPoolExecutor) parallelPool)
                .getMaximumPoolSize() < threads) {
            if (parallelPool != null) {
                parallelPool.shutdownNow();
            }
            parallelPool = Executors.newFixedThreadPool(threads, runnable -> {
                Thread thread = new Thread(runnable, "rerank-batch");
                thread.setDaemon(true);
                return thread;
            });
        }
        return parallelPool;
    }

    @Override
    @PreDestroy
    public synchronized void close() {
        if (parallelPool != null) {
            parallelPool.shutdownNow();
            parallelPool = null;
        }
        if (tokenizer != null) {
            tokenizer.close();
            tokenizer = null;
        }
        if (session != null) {
            try {
                session.close();
            } catch (OrtException e) {
                log.debug("Cannot close rerank session: {}", e.getMessage());
            }
            session = null;
        }
    }

    @Override
    public String toString() {
        return "OnnxCrossEncoderModel{" + config.getModel() + ", available="
                + (session != null) + '}';
    }
}
