package io.github.dkruempe.kb.embed;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.LongAdder;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.OnnxSelfTestState;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.store.EmbeddingRepository;
import io.github.dkruempe.kb.util.Hashes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Cache-first embedding service. Identical chunk hashes share one vector across
 * documents and products; the Derby {@code embedding} table survives Lucene
 * rebuilds, so re-indexing never re-runs inference for unchanged text.
 */
@Service
public class EmbeddingService {

    /**
     * Heading vectors live in the same cache table as body vectors. The suffix
     * keeps the two vector spaces apart without a schema change (§7.5 option A).
     */
    static final String HEADING_MODEL_SUFFIX = "#heading";

    /** Matches {@code kb.search.query-cache-size}; 0 disables the cache. */
    static final int DEFAULT_QUERY_CACHE_SIZE = 256;

    /** Fixed short query used by the startup self-test. */
    static final String SELF_TEST_TEXT = "kb embedding self-test";

    private static final Logger log = LoggerFactory.getLogger(EmbeddingService.class);

    private final EmbeddingModel model;
    private final EmbeddingRepository repository;
    private final boolean headingContext;
    private final int queryCacheSize;
    private final Map<QueryVectorKey, float[]> queryCache;
    private final LongAdder queryCacheHits = new LongAdder();
    private final LongAdder queryCacheMisses = new LongAdder();
    private volatile boolean queryFailureLogged;
    /**
     * Set after a failed startup self-test. Vector and hybrid search then fall
     * back to keyword for the lifetime of the process instead of retrying a
     * model that already failed to load or infer.
     */
    private volatile boolean inferenceDisabled;

    public EmbeddingService(EmbeddingModel model, EmbeddingRepository repository) {
        this(model, repository, false, DEFAULT_QUERY_CACHE_SIZE);
    }

    public EmbeddingService(EmbeddingModel model, EmbeddingRepository repository,
            boolean headingContext) {
        this(model, repository, headingContext, DEFAULT_QUERY_CACHE_SIZE);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public EmbeddingService(EmbeddingModel model, EmbeddingRepository repository,
            KbProperties properties) {
        this(model, repository,
                properties != null && properties.getEmbedding() != null
                        && properties.getEmbedding().isHeadingContext(),
                properties != null && properties.getSearch() != null
                        ? properties.getSearch().getQueryCacheSize()
                        : DEFAULT_QUERY_CACHE_SIZE);
    }

    EmbeddingService(EmbeddingModel model, EmbeddingRepository repository, boolean headingContext,
            int queryCacheSize) {
        this.model = model;
        this.repository = repository;
        this.headingContext = headingContext;
        this.queryCacheSize = Math.max(0, queryCacheSize);
        this.queryCache = this.queryCacheSize == 0
                ? null
                : new QueryVectorLru(this.queryCacheSize);
    }

    public boolean available() {
        return !inferenceDisabled && model.available();
    }

    /**
     * Startup self-test: embeds one fixed short text through the real model.
     *
     * <p>Missing model files stay a deliberate keyword-only install and are
     * reported as {@code skipped}. A model that is present but fails to load or
     * infer disables vector use for this process, logs a warning and lets health
     * report the fallback; startup itself is not aborted. A native SIGSEGV
     * cannot be caught here, which is why the configuration is also clamped.</p>
     */
    public OnnxSelfTestState.Result selfTest() {
        if (!available()) {
            return OnnxSelfTestState.Result.skipped("embedding model unavailable");
        }
        long start = System.nanoTime();
        try {
            float[] vector = model.embedQuery(SELF_TEST_TEXT);
            int expected = model.dimension();
            if (vector == null || vector.length != expected) {
                throw new IllegalStateException("self-test vector length "
                        + (vector == null ? "null" : vector.length) + " != " + expected);
            }
            for (float value : vector) {
                if (!Float.isFinite(value)) {
                    throw new IllegalStateException("self-test vector contains non-finite values");
                }
            }
            long ms = elapsedMillis(start);
            log.info("Embedding self-test passed in {} ms (dim={})", ms, expected);
            return OnnxSelfTestState.Result.passed(ms);
        } catch (RuntimeException | LinkageError e) {
            inferenceDisabled = true;
            long ms = elapsedMillis(start);
            String detail = message(e);
            log.warn("Embedding self-test failed; vector/hybrid search falls back to keyword: {}",
                    detail, e);
            return OnnxSelfTestState.Result.failed(detail, ms);
        }
    }

    private static long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000L;
    }

    private static String message(Throwable e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    public String modelId() {
        return model.modelId();
    }

    public int dimension() {
        return model.dimension();
    }

    public long cachedCount() {
        return repository.count(bodyModelId());
    }

    /**
     * Vector, coverage and orphan counts in one query. Returns zeros when the
     * embedding model is unavailable, matching the individual count methods.
     */
    public EmbeddingRepository.Coverage coverage() {
        return available()
                ? repository.coverage(bodyModelId())
                : new EmbeddingRepository.Coverage(0L, 0L, 0L);
    }

    /** Active chunks whose body vector is already in the cache for this model. */
    public long coveredCount() {
        return available() ? repository.countCovered(bodyModelId()) : 0L;
    }

    /**
     * Cached body vectors whose chunk hash is no longer referenced. Informational
     * only: stale rows cost disk, not search quality, and are pruned by
     * {@link #pruneOrphans()}.
     */
    public long orphanedCount() {
        return available() ? repository.countOrphans(bodyModelId()) : 0L;
    }

    /**
     * Query embedding; empty means keyword-only fallback.
     *
     * <p>Successful non-empty vectors are kept in a bounded LRU keyed by model
     * id, dimension and the exact query, so repeated questions skip ONNX
     * inference. The returned array is cache-owned and must not be modified by
     * callers; the search path only reads it.</p>
     */
    public Optional<float[]> queryVector(String query) {
        if (!available()) {
            return Optional.empty();
        }
        QueryVectorKey key = queryCache == null
                ? null
                : new QueryVectorKey(model.modelId(), model.dimension(), query);
        if (key != null) {
            synchronized (queryCache) {
                float[] cached = queryCache.get(key);
                if (cached != null) {
                    queryCacheHits.increment();
                    return Optional.of(cached);
                }
            }
            queryCacheMisses.increment();
        }
        float[] vector;
        try {
            vector = model.embedQuery(query);
        } catch (RuntimeException e) {
            if (!queryFailureLogged) {
                queryFailureLogged = true;
                log.warn("Query embedding failed, falling back to keyword: {}", e.getMessage());
            }
            return Optional.empty();
        }
        // Never cache failures or empty vectors: they would turn a transient
        // model problem into a permanent keyword-only result for that query.
        if (vector == null || vector.length == 0) {
            return Optional.empty();
        }
        if (key != null) {
            synchronized (queryCache) {
                queryCache.put(key, vector);
            }
        }
        return Optional.of(vector);
    }

    /** Cache counters for tests and diagnostics. */
    QueryCacheStats queryCacheStats() {
        int size = 0;
        if (queryCache != null) {
            synchronized (queryCache) {
                size = queryCache.size();
            }
        }
        return new QueryCacheStats(queryCacheHits.sum(), queryCacheMisses.sum(), size,
                queryCacheSize);
    }

    record QueryCacheStats(long hits, long misses, int size, int capacity) {
    }

    private record QueryVectorKey(String modelId, int dimension, String query) {
    }

    /**
     * Removes cached body vectors whose chunk hash is no longer in {@code chunk}.
     * Runs at most once per maintenance mode, never per document or during
     * ingestion, and is a no-op when the model is unavailable.
     *
     * <p>Only the body model is pruned. Heading vectors use a
     * {@code #heading} model id and are keyed by heading text, so they are never
     * referenced by {@code chunk}; pruning them would delete the whole heading
     * cache.</p>
     *
     * <p>Never throws: a failed cleanup must not turn a successful maintenance
     * run into a failure.</p>
     */
    public int pruneOrphans() {
        if (!available()) {
            return 0;
        }
        String model = bodyModelId();
        if (model == null || model.endsWith(HEADING_MODEL_SUFFIX)) {
            log.warn("Refusing to prune heading embedding cache '{}'", model);
            return 0;
        }
        try {
            int removed = repository.deleteOrphans(model);
            if (removed > 0) {
                log.info("Pruned {} orphaned embedding rows for model {}", removed, model);
            }
            return removed;
        } catch (RuntimeException e) {
            log.warn("Embedding cache prune failed for model {}: {}", model, e.getMessage());
            return 0;
        }
    }

    /** Access-order map: {@code get} refreshes an entry, insertion evicts the LRU one. */
    private static final class QueryVectorLru extends LinkedHashMap<QueryVectorKey, float[]> {

        private final int capacity;

        private QueryVectorLru(int capacity) {
            super(Math.min(capacity, 1024) + 1, 0.75f, true);
            this.capacity = capacity;
        }

        @Override
        protected boolean removeEldestEntry(Map.Entry<QueryVectorKey, float[]> eldest) {
            return size() > capacity;
        }
    }

    /**
     * Attaches both the body and the heading vector. Body lookup stays
     * chunk-hash based; heading lookup deduplicates on the heading text so a
     * 30k-chunk corpus only embeds a few thousand distinct heading paths.
     */
    public List<IndexedChunk> prepareForIndexing(List<IndexedChunk> chunks) {
        return withHeadingVectors(withVectors(chunks));
    }

    /**
     * Attaches heading vectors from the cache, embedding only headings that are
     * missing. The heading vector is a passage embedding of the heading path;
     * the search index uses it to re-rank IBM candidates within a document.
     */
    public List<IndexedChunk> withHeadingVectors(List<IndexedChunk> chunks) {
        if (chunks.isEmpty() || !available()) {
            return chunks;
        }
        String headingModel = headingModelId();
        Map<String, float[]> byHash = new HashMap<>();
        Map<String, String> missingTexts = new LinkedHashMap<>();
        List<String> missingHashes = new ArrayList<>();

        for (IndexedChunk chunk : chunks) {
            if (chunk.hasHeadingVector()) {
                continue;
            }
            String heading = headingText(chunk);
            if (heading.isBlank()) {
                continue;
            }
            String hash = headingHash(heading);
            float[] cached = byHash.get(hash);
            if (cached == null) {
                cached = repository.find(hash, headingModel).orElse(null);
            }
            if (cached != null) {
                byHash.put(hash, cached);
            } else if (!missingTexts.containsKey(hash)) {
                missingTexts.put(hash, heading);
                missingHashes.add(hash);
            }
        }

        if (!missingHashes.isEmpty()) {
            List<float[]> vectors;
            try {
                vectors = model.embedPassages(new ArrayList<>(missingTexts.values()));
            } catch (RuntimeException e) {
                log.error("Heading embedding failed, indexing without heading vectors: {}",
                        e.getMessage(), e);
                return chunks;
            }
            if (vectors.size() != missingHashes.size()) {
                throw new IllegalStateException("Embedding model returned " + vectors.size()
                        + " heading vectors for " + missingHashes.size() + " headings");
            }
            for (int i = 0; i < missingHashes.size(); i++) {
                String hash = missingHashes.get(i);
                float[] vector = vectors.get(i);
                repository.save(hash, headingModel, vector);
                byHash.put(hash, vector);
            }
            log.debug("Embedded {} new headings ({} cached)", missingHashes.size(), byHash.size());
        }

        List<IndexedChunk> result = new ArrayList<>(chunks.size());
        for (IndexedChunk chunk : chunks) {
            String heading = headingText(chunk);
            float[] vector = heading.isBlank() ? null : byHash.get(headingHash(heading));
            result.add(vector == null ? chunk : chunk.withHeadingVector(vector));
        }
        return result;
    }

    /**
     * Cache key for body vectors. The suffix keeps the experimental
     * heading-context variant separate from the body-only vectors.
     */
    public String bodyModelId() {
        return headingContext ? model.modelId() + "#ctx" : model.modelId();
    }

    private String passageText(IndexedChunk chunk) {
        if (!headingContext || chunk.headingPath() == null || chunk.headingPath().isBlank()) {
            return chunk.body();
        }
        return chunk.headingPath() + "\n" + chunk.body();
    }

    public String headingModelId() {
        String id = model.modelId() + HEADING_MODEL_SUFFIX;
        if (id.length() > 64) {
            throw new IllegalStateException("Heading embedding cache key '" + id
                    + "' exceeds the embedding.model column (64 characters)");
        }
        return id;
    }

    private static String headingText(IndexedChunk chunk) {
        String heading = chunk.headingPath();
        if (heading == null || heading.isBlank()) {
            heading = chunk.title();
        }
        // The full path is deliberate: the manual title and chapter context
        // make a natural-language question match the right section. Per-document
        // normalisation in the search index removes the cross-document bias that
        // the repeated title would otherwise introduce.
        return heading == null ? "" : heading.strip().replaceAll("\\s+", " ");
    }

    private static String headingHash(String heading) {
        return Hashes.sha256Hex(heading);
    }

    /**
     * Attaches vectors to chunks, reading the cache first and embedding only
     * hashes that are missing. Chunks without a hash are returned unchanged.
     */
    public List<IndexedChunk> withVectors(List<IndexedChunk> chunks) {
        if (chunks.isEmpty() || !available()) {
            return chunks;
        }
        String bodyModel = bodyModelId();
        Map<String, float[]> byHash = new HashMap<>();
        Map<String, String> missingTexts = new LinkedHashMap<>();
        List<String> missingHashes = new ArrayList<>();

        for (IndexedChunk chunk : chunks) {
            if (chunk.hasVector() || chunk.chunkHash() == null || chunk.chunkHash().isBlank()) {
                continue;
            }
            float[] cached = byHash.get(chunk.chunkHash());
            if (cached == null) {
                cached = repository.find(chunk.chunkHash(), bodyModel).orElse(null);
            }
            if (cached != null) {
                byHash.put(chunk.chunkHash(), cached);
            } else if (!missingTexts.containsKey(chunk.chunkHash())) {
                missingTexts.put(chunk.chunkHash(), passageText(chunk));
                missingHashes.add(chunk.chunkHash());
            }
        }

        if (!missingHashes.isEmpty()) {
            if (missingHashes.size() >= 100) {
                log.info("Embedding {} chunks with {} (this may take a while)",
                        missingHashes.size(), model.modelId());
            }
            List<float[]> vectors;
            try {
                vectors = model.embedPassages(new ArrayList<>(missingTexts.values()));
            } catch (RuntimeException e) {
                log.error("Embedding failed, indexing without vectors: {}", e.getMessage(), e);
                return chunks;
            }
            if (vectors.size() != missingHashes.size()) {
                throw new IllegalStateException("Embedding model returned " + vectors.size()
                        + " vectors for " + missingHashes.size() + " passages");
            }
            for (int i = 0; i < missingHashes.size(); i++) {
                String hash = missingHashes.get(i);
                float[] vector = vectors.get(i);
                repository.save(hash, bodyModel, vector);
                byHash.put(hash, vector);
            }
            log.debug("Embedded {} new chunks ({} cached)", missingHashes.size(), byHash.size());
        }

        List<IndexedChunk> result = new ArrayList<>(chunks.size());
        for (IndexedChunk chunk : chunks) {
            float[] vector = chunk.chunkHash() == null ? null : byHash.get(chunk.chunkHash());
            result.add(vector == null ? chunk : chunk.withVector(vector));
        }
        return result;
    }
}
