package io.github.dkruempe.kb.embed;

import java.io.IOException;
import java.nio.FloatBuffer;
import java.nio.LongBuffer;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.locks.Lock;
import java.util.concurrent.locks.ReentrantReadWriteLock;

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
 * ONNX Runtime implementation of multilingual-e5-small (XLM-R tokenizer).
 *
 * <p>Vectors are mean-pooled over the attention mask and L2-normalized, which
 * is what the e5 model card prescribes for retrieval. Model and tokenizer are
 * loaded lazily so keyword-only installs pay nothing; a missing model file
 * degrades to keyword search with one warning instead of failing startup.
 */
@Component
public class OnnxEmbeddingModel implements EmbeddingModel {

    private static final Logger log = LoggerFactory.getLogger(OnnxEmbeddingModel.class);

    /** Fixed short text that validates a freshly loaded session. */
    static final String LOAD_SELF_TEST_TEXT = "kb onnx load self-test";

    private final KbProperties.Embedding config;
    private final Path modelPath;
    private final Path tokenizerPath;
    private final int dim;
    private final int threads;
    private final boolean threadsFromAuto;
    private final int batchSize;

    private volatile boolean initialized;
    private volatile boolean failed;
    private volatile boolean shuttingDown;
    private volatile OrtSession session;
    private volatile HuggingFaceTokenizer tokenizer;
    private volatile String outputName;
    /** Serializes session teardown against in-flight native inference. */
    private final ReentrantReadWriteLock inferenceLock = new ReentrantReadWriteLock();

    public OnnxEmbeddingModel(KbProperties properties) {
        this.config = properties.getEmbedding();
        this.modelPath = Path.of(config.getModelPath()).toAbsolutePath().normalize();
        this.tokenizerPath = Path.of(config.getTokenizerPath()).toAbsolutePath().normalize();
        this.dim = Math.max(1, config.getDim());
        // Resolve where the session is created; the properties stay untouched.
        this.threadsFromAuto = config.getThreads() == OnnxGuardrails.AUTO_THREADS;
        this.threads = OnnxGuardrails.resolveThreads(config.getThreads(),
                Runtime.getRuntime().availableProcessors(), "kb.embedding.threads");
        this.batchSize = OnnxGuardrails.clampBatchSize(config.getBatchSize(),
                "kb.embedding.batch-size");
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
    public int dimension() {
        return dim;
    }

    @Override
    public boolean available() {
        if (!config.isEnabled() || failed) {
            return false;
        }
        if (!Files.isRegularFile(modelPath) || !Files.isRegularFile(tokenizerPath)) {
            logOnce("Embedding model files missing ({} / {}); vector search falls back to keyword",
                    modelPath, tokenizerPath);
            return false;
        }
        return true;
    }

    private void requireModel() {
        if (shuttingDown) {
            throw new IllegalStateException("Embedding model is shutting down");
        }
        if (!available()) {
            throw new IllegalStateException("Embedding model is not available");
        }
        initialize();
        if (shuttingDown) {
            throw new IllegalStateException("Embedding model is shutting down");
        }
        if (session == null || tokenizer == null) {
            throw new IllegalStateException("Embedding model failed to initialize: " + modelPath);
        }
    }

    @Override
    public float[] embedQuery(String text) {
        return embed(List.of(text), config.getQueryPrefix()).get(0);
    }

    @Override
    public List<float[]> embedPassages(List<String> texts) {
        return embed(texts, config.getPassagePrefix());
    }

    private List<float[]> embed(List<String> texts, String prefix) {
        requireModel();
        if (texts.isEmpty()) {
            return List.of();
        }
        List<float[]> result = new ArrayList<>(texts.size());
        for (int start = 0; start < texts.size(); start += batchSize) {
            int end = Math.min(texts.size(), start + batchSize);
            result.addAll(embedBatchLocked(texts.subList(start, end), prefix));
        }
        return result;
    }

    /**
     * One inference batch under the read lock. Holding the lock for the whole
     * embedding call would make a graceful shutdown wait for minutes; one batch
     * keeps the close delay in the low seconds without exposing the native
     * session to teardown.
     */
    private List<float[]> embedBatchLocked(List<String> texts, String prefix) {
        Lock readLock = inferenceLock.readLock();
        readLock.lock();
        try {
            // close() sets this flag before taking the write lock. A caller that
            // arrives after shutdown must not use a closed native session.
            if (shuttingDown || session == null || tokenizer == null) {
                throw new IllegalStateException("Embedding model is shutting down");
            }
            List<Encoding> encodings = new ArrayList<>(texts.size());
            for (String text : texts) {
                encodings.add(tokenizer.encode(prefix + (text == null ? "" : text)));
            }
            return embedBatch(encodings);
        } finally {
            readLock.unlock();
        }
    }

    private List<float[]> embedBatch(List<Encoding> encodings) {
        int batch = encodings.size();
        int maxLength = 0;
        for (Encoding encoding : encodings) {
            maxLength = Math.max(maxLength, encoding.getIds().length);
        }
        long padId = Math.max(0, config.getPadTokenId());
        long[] ids = new long[batch * maxLength];
        long[] mask = new long[batch * maxLength];
        java.util.Arrays.fill(ids, padId);
        int[] lengths = new int[batch];
        for (int row = 0; row < batch; row++) {
            long[] rowIds = encodings.get(row).getIds();
            long[] rowMask = encodings.get(row).getAttentionMask();
            lengths[row] = rowIds.length;
            System.arraycopy(rowIds, 0, ids, row * maxLength, rowIds.length);
            System.arraycopy(rowMask, 0, mask, row * maxLength, rowMask.length);
        }

        long[] shape = new long[] {batch, maxLength};
        Map<String, OnnxTensor> inputs = new LinkedHashMap<>();
        try (OnnxTensor idTensor = OnnxTensor.createTensor(environment(), LongBuffer.wrap(ids), shape);
                OnnxTensor maskTensor = OnnxTensor.createTensor(environment(), LongBuffer.wrap(mask), shape)) {
            inputs.put(inputName("input_ids"), idTensor);
            inputs.put(inputName("attention_mask"), maskTensor);
            String typeIds = inputNameOrNull("token_type_ids");
            OnnxTensor typeTensor = null;
            try {
                if (typeIds != null) {
                    typeTensor = OnnxTensor.createTensor(environment(),
                            LongBuffer.wrap(new long[batch * maxLength]), shape);
                    inputs.put(typeIds, typeTensor);
                }
                try (OrtSession.Result result = session.run(inputs)) {
                    OnnxValue value = result.get(outputName).orElseGet(() -> result.get(0));
                    if (!(value instanceof OnnxTensor tensor)) {
                        throw new IllegalStateException("Model output is not a float tensor");
                    }
                    return pool(tensor, batch, maxLength, lengths);
                }
            } finally {
                if (typeTensor != null) {
                    typeTensor.close();
                }
            }
        } catch (OrtException e) {
            throw new IllegalStateException("Embedding inference failed: " + e.getMessage(), e);
        }
    }

    private List<float[]> pool(OnnxTensor output, int batch, int maxLength, int[] lengths) {
        TensorInfo info = (TensorInfo) output.getInfo();
        long[] shape = info.getShape();
        if (shape.length != 3 || shape[0] != batch || shape[1] != maxLength) {
            throw new IllegalStateException("Unexpected embedding shape: "
                    + java.util.Arrays.toString(shape));
        }
        int outputDim = (int) shape[2];
        if (outputDim != dim) {
            throw new IllegalStateException("Model dimension " + outputDim
                    + " does not match kb.embedding.dim=" + dim);
        }
        FloatBuffer buffer = output.getFloatBuffer();
        List<float[]> vectors = new ArrayList<>(batch);
        for (int row = 0; row < batch; row++) {
            float[] vector = new float[dim];
            int tokens = lengths[row];
            for (int token = 0; token < tokens; token++) {
                int offset = (row * maxLength + token) * dim;
                for (int d = 0; d < dim; d++) {
                    vector[d] += buffer.get(offset + d);
                }
            }
            for (int d = 0; d < dim; d++) {
                vector[d] /= Math.max(1, tokens);
            }
            vectors.add(VectorCodec.normalize(vector));
        }
        return vectors;
    }

    private String inputName(String logical) {
        String name = inputNameOrNull(logical);
        if (name == null) {
            throw new IllegalStateException("Model has no input named '" + logical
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
        if (shuttingDown) {
            throw new IllegalStateException("Embedding model is shutting down");
        }
        try (OrtSession.SessionOptions options = new OrtSession.SessionOptions()) {
            options.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT);
            options.setIntraOpNumThreads(threads);
            options.setInterOpNumThreads(1);
            session = environment().createSession(modelPath.toString(), options);
            tokenizer = HuggingFaceTokenizer.builder()
                    .optTokenizerPath(tokenizerPath)
                    .optAddSpecialTokens(true)
                    .optTruncation(true)
                    .optMaxLength(Math.max(16, config.getMaxTokens()))
                    .optPadding(false)
                    .build();
            outputName = session.getOutputNames().stream()
                    .filter(name -> name.contains("last_hidden_state"))
                    .findFirst()
                    .orElseGet(() -> session.getOutputNames().iterator().next());
            // Validate the session with one short inference. A mismatched dimension
            // or a broken model fails here, during warmup, instead of mid-ingest.
            embedBatch(List.of(tokenizer.encode(config.getQueryPrefix() + LOAD_SELF_TEST_TEXT)));
            initialized = true;
            log.info("Embedding model '{}' loaded from {} (dim={}, output={}, threads={}{}, batch={})",
                    config.getModel(), modelPath, dim, outputName, threads,
                    threadsFromAuto ? " auto" : "", batchSize);
        } catch (IOException | OrtException | RuntimeException | LinkageError e) {
            failed = true;
            initialized = true;
            close();
            log.error("Cannot load embedding model {}: {}", modelPath, e.getMessage(), e);
        }
    }

    private OrtEnvironment environment() {
        return OrtEnvironment.getEnvironment();
    }

    private static final java.util.concurrent.atomic.AtomicBoolean WARNED =
            new java.util.concurrent.atomic.AtomicBoolean();

    private static void logOnce(String message, Object... args) {
        if (WARNED.compareAndSet(false, true)) {
            log.warn(message, args);
        }
    }

    @Override
    @PreDestroy
    public synchronized void close() {
        shuttingDown = true;
        Lock writeLock = inferenceLock.writeLock();
        writeLock.lock();
        try {
            if (tokenizer != null) {
                tokenizer.close();
                tokenizer = null;
            }
            if (session != null) {
                try {
                    session.close();
                } catch (OrtException e) {
                    log.debug("Cannot close ONNX session: {}", e.getMessage());
                }
                session = null;
            }
        } finally {
            writeLock.unlock();
        }
    }

    @Override
    public String toString() {
        return "OnnxEmbeddingModel{" + config.getModel() + ", dim=" + dim + ", available="
                + (session != null) + '}';
    }
}
