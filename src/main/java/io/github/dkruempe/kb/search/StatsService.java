package io.github.dkruempe.kb.search;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.index.SearchIndex;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.stereotype.Service;

@Service
public class StatsService {

    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final SourceRepository sources;
    private final IndexStateRepository indexState;
    private final QueryLogRepository queryLog;
    private final SkippedItemRepository skippedItems;
    private final SearchIndex index;
    private final EmbeddingService embeddings;

    public StatsService(DocumentRepository documents, ChunkRepository chunks, SourceRepository sources,
            IndexStateRepository indexState, QueryLogRepository queryLog,
            SkippedItemRepository skippedItems, SearchIndex index, EmbeddingService embeddings) {
        this.documents = documents;
        this.chunks = chunks;
        this.sources = sources;
        this.indexState = indexState;
        this.queryLog = queryLog;
        this.skippedItems = skippedItems;
        this.index = index;
        this.embeddings = embeddings;
    }

    /**
     * Lightweight index provenance for the search/document hot path. One
     * primary-key read; no document counts, no corpus hash, no 20k query-log
     * scan. {@code updatedAt} is null when the index state is still empty
     * ({@code Instant.EPOCH} is not a real timestamp).
     */
    public Provenance provenance() {
        IndexState state = indexState.load();
        if (state == null) {
            return new Provenance(0L, 0L, 0L, null);
        }
        Instant updatedAt = state.updatedAt();
        if (updatedAt != null && Instant.EPOCH.equals(updatedAt)) {
            updatedAt = null;
        }
        return new Provenance(state.derbyRev(), state.luceneGen(), state.chunkCount(),
                updatedAt);
    }

    /** Minimal index-state view for per-response provenance. */
    public record Provenance(long derbyRev, long luceneGen, long chunkCount, Instant updatedAt) {
    }

    /** ACTIVE chunks grouped by kind; empty when the repository has no data. */
    public Map<io.github.dkruempe.kb.domain.ChunkKind, Long> chunkKinds() {
        Map<io.github.dkruempe.kb.domain.ChunkKind, Long> kinds = chunks.countByKind();
        return kinds == null ? Map.of() : kinds;
    }

    /** Content-derived fingerprint for provenance; null when unavailable. */
    public String corpusFingerprint() {
        String documentsFingerprint = documents.corpusFingerprint();
        return documentsFingerprint == null
                ? null
                : chunks.countActive() + ":" + documentsFingerprint;
    }

    public KbStats stats() {
        IndexState state = indexState.load();
        long indexedChunks;
        try {
            indexedChunks = index.stats().chunkCount();
        } catch (IOException e) {
            indexedChunks = -1;
        }
        long chunkCount = chunks.countActive();
        boolean embeddingAvailable = embeddings.available();
        // Distinct cache rows are vectors (identical chunk text shares one hash);
        // coveredChunks is what actually matters for search quality.
        long embeddedVectors = embeddingAvailable ? embeddings.cachedCount() : 0L;
        long coveredChunks = embeddingAvailable ? embeddings.coveredCount() : 0L;
        return new KbStats(
                documents.count(),
                chunkCount,
                indexedChunks,
                state.derbyRev(),
                state.luceneGen(),
                state.updatedAt(),
                Instant.now(),
                queryLog.count(),
                embeddedVectors,
                embeddings.modelId(),
                embeddingAvailable,
                documents.attachVersions(sources.findAllSummaries()),
                documents.countByStatus(DocumentStatus.FAILED),
                skippedItems.countUnresolved(),
                coveredChunks,
                coverageRatio(coveredChunks, chunkCount),
                onlineMetrics());
    }

    /**
     * Stats view for callers that already computed a {@link RuntimeStatus}. The
     * runtime status contains the same document, chunk and embedding counts, so
     * the overview pages do not have to run those Derby queries a second time.
     *
     * <p>Falls back to the full {@link #stats()} when the status is unavailable
     * or was produced while Derby was down.</p>
     */
    public KbStats stats(RuntimeStatus status) {
        if (status == null || status.details() == null) {
            return stats();
        }
        Map<String, Object> details = status.details();
        Long chunkCount = longDetail(details, "chunks");
        if (chunkCount == null) {
            return stats();
        }
        long documentsCount = longDetail(details, "documents", 0L);
        long coveredChunks = longDetail(details, "covered_chunks", 0L);
        double coverage = doubleDetail(details, "embedding_coverage_ratio",
                coverageRatio(coveredChunks, chunkCount));
        String embeddingModel = stringDetail(details, "embedding_model");
        return new KbStats(
                documentsCount,
                chunkCount,
                longDetail(details, "indexed_chunks", -1L),
                longDetail(details, "derby_rev", 0L),
                longDetail(details, "lucene_gen", 0L),
                instantDetail(details, "indexed_at"),
                Instant.now(),
                queryLog.count(),
                longDetail(details, "embedded_vectors", 0L),
                embeddingModel == null || embeddingModel.isBlank()
                        ? embeddings.modelId() : embeddingModel,
                embeddings.available(),
                this.documents.attachVersions(sources.findAllSummaries()),
                longDetail(details, "failed_documents", 0L),
                longDetail(details, "unresolved_skipped_items", 0L),
                coveredChunks,
                coverage,
                onlineMetrics());
    }

    private static Long longDetail(Map<String, Object> details, String key) {
        Object value = details.get(key);
        return value instanceof Number number ? number.longValue() : null;
    }

    private static long longDetail(Map<String, Object> details, String key, long fallback) {
        Long value = longDetail(details, key);
        return value == null ? fallback : value;
    }

    private static double doubleDetail(Map<String, Object> details, String key, double fallback) {
        Object value = details.get(key);
        return value instanceof Number number ? number.doubleValue() : fallback;
    }

    private static String stringDetail(Map<String, Object> details, String key) {
        Object value = details.get(key);
        return value == null ? null : String.valueOf(value);
    }

    private static Instant instantDetail(Map<String, Object> details, String key) {
        String value = stringDetail(details, key);
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /**
     * Online metrics from {@code query_log}. Rates stay {@code null} when their
     * denominator is empty; old rows with a NULL verdict are excluded from the
     * answerable-rate denominator but still count as queries for zero hits.
     */
    public OnlineMetrics onlineMetrics() {
        QueryLogRepository.OnlineQueryCounts counts = queryLog.onlineQueryCounts();
        Map<String, List<Integer>> latenciesByProduct = new LinkedHashMap<>();
        List<Integer> allLatencies = new ArrayList<>();
        for (QueryLogRepository.LatencySample sample : queryLog.latencySamples()) {
            allLatencies.add(sample.latencyMs());
            latenciesByProduct.computeIfAbsent(productLabel(sample.product()),
                    key -> new ArrayList<>()).add(sample.latencyMs());
        }
        List<Integer> resolve = new ArrayList<>();
        List<Integer> embedding = new ArrayList<>();
        List<Integer> lucene = new ArrayList<>();
        List<Integer> passage = new ArrayList<>();
        List<Integer> cross = new ArrayList<>();
        List<Integer> answerability = new ArrayList<>();
        for (QueryLogRepository.StageLatencySample sample : queryLog.stageLatencySamples()) {
            addIfPresent(resolve, sample.resolveMs());
            addIfPresent(embedding, sample.embeddingMs());
            addIfPresent(lucene, sample.luceneMs());
            addIfPresent(passage, sample.passageRerankMs());
            addIfPresent(cross, sample.crossEncoderMs());
            addIfPresent(answerability, sample.answerabilityMs());
        }
        List<ProductMetrics> byProduct = new ArrayList<>();
        for (QueryLogRepository.ProductQueryCounts product : queryLog.productQueryCounts()) {
            String label = productLabel(product.product());
            List<Integer> latencies =
                    latenciesByProduct.getOrDefault(label, List.of());
            byProduct.add(new ProductMetrics(label, product.queries(), product.zeroHits(),
                    ratio(product.zeroHits(), product.queries()),
                    product.rowsWithVerdict(), product.answerable(),
                    ratio(product.answerable(), product.rowsWithVerdict()),
                    percentile(latencies, 0.50), percentile(latencies, 0.95)));
        }
        byProduct.sort(Comparator.comparing(ProductMetrics::product));
        return new OnlineMetrics(counts.queries(), counts.zeroHits(),
                ratio(counts.zeroHits(), counts.queries()),
                counts.rowsWithVerdict(), counts.answerable(),
                ratio(counts.answerable(), counts.rowsWithVerdict()),
                percentile(allLatencies, 0.50), percentile(allLatencies, 0.95),
                List.copyOf(byProduct),
                new StageMetrics(
                        percentile(resolve, 0.50), percentile(resolve, 0.95),
                        percentile(embedding, 0.50), percentile(embedding, 0.95),
                        percentile(lucene, 0.50), percentile(lucene, 0.95),
                        percentile(passage, 0.50), percentile(passage, 0.95),
                        percentile(cross, 0.50), percentile(cross, 0.95),
                        percentile(answerability, 0.50), percentile(answerability, 0.95),
                        allLatencies.size()));
    }

    private static void addIfPresent(List<Integer> values, Integer value) {
        if (value != null) {
            values.add(value);
        }
    }

    private static String productLabel(String product) {
        return product == null || product.isBlank() ? "unscoped" : product;
    }

    /** Rounded ratio, or {@code null} instead of a silent division by zero. */
    static Double ratio(long numerator, long denominator) {
        if (denominator <= 0) {
            return null;
        }
        double value = (double) numerator / denominator;
        return Math.round(value * 10_000.0) / 10_000.0;
    }

    /** Nearest-rank percentile over a copy of the samples; null for no samples. */
    static Integer percentile(List<Integer> values, double percentile) {
        if (values == null || values.isEmpty()) {
            return null;
        }
        List<Integer> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        int rank = (int) Math.ceil(percentile * sorted.size());
        int index = Math.min(sorted.size() - 1, Math.max(0, rank - 1));
        return sorted.get(index);
    }

    /**
     * Fill rate of the answerability decision columns in {@code query_log}. Rows
     * written before the v4 migration count as unfilled, not as unanswerable.
     */
    public QueryLogRepository.AnswerabilityFillRate answerabilityFillRate() {
        return queryLog.answerabilityFillRate();
    }

    /** Covered chunks divided by active chunks, rounded to four decimals (0..1). */
    static double coverageRatio(long coveredChunks, long chunks) {
        if (chunks <= 0) {
            return coveredChunks <= 0 ? 1.0 : 0.0;
        }
        double ratio = Math.min(1.0, Math.max(0.0, (double) coveredChunks / chunks));
        return Math.round(ratio * 10_000.0) / 10_000.0;
    }

    public record KbStats(
            long documents,
            long chunks,
            long indexedChunks,
            long derbyRev,
            long luceneGen,
            Instant indexedAt,
            Instant retrievedAt,
            long queryCount,
            long embeddedVectors,
            String embeddingModel,
            boolean embeddingAvailable,
            List<SourceSummary> sources,
            long failedDocuments,
            long unresolvedSkippedItems,
            long coveredChunks,
            double embeddingCoverageRatio,
            OnlineMetrics onlineMetrics) {

        @Override
        public OnlineMetrics onlineMetrics() {
            return onlineMetrics == null ? OnlineMetrics.empty() : onlineMetrics;
        }

        /**
         * @deprecated the old name mixed cache rows with chunks. Use
         *     {@link #embeddedVectors()} for distinct cache rows and
         *     {@link #coveredChunks()} for chunks that actually have a vector.
         */
        @Deprecated
        public long embeddedChunks() {
            return embeddedVectors;
        }

        /**
         * Compatibility constructor for callers that predate the online metrics;
         * they get an empty metric block instead of failing.
         */
        public KbStats(long documents, long chunks, long indexedChunks, long derbyRev,
                long luceneGen, Instant indexedAt, Instant retrievedAt, long queryCount,
                long embeddedVectors, String embeddingModel, boolean embeddingAvailable,
                List<SourceSummary> sources, long failedDocuments, long unresolvedSkippedItems,
                long coveredChunks, double embeddingCoverageRatio) {
            this(documents, chunks, indexedChunks, derbyRev, luceneGen, indexedAt, retrievedAt,
                    queryCount, embeddedVectors, embeddingModel, embeddingAvailable, sources,
                    failedDocuments, unresolvedSkippedItems, coveredChunks,
                    embeddingCoverageRatio, OnlineMetrics.empty());
        }

        /**
         * Compatibility constructor for callers that only need the original fields;
         * they get zero failure counters and assume every cache row covers a chunk.
         */
        public KbStats(long documents, long chunks, long indexedChunks, long derbyRev,
                long luceneGen, Instant indexedAt, Instant retrievedAt, long queryCount,
                long embeddedVectors, String embeddingModel, boolean embeddingAvailable,
                List<SourceSummary> sources) {
            this(documents, chunks, indexedChunks, derbyRev, luceneGen, indexedAt, retrievedAt,
                    queryCount, embeddedVectors, embeddingModel, embeddingAvailable, sources,
                    0L, 0L, Math.min(chunks, embeddedVectors),
                    coverageRatio(Math.min(chunks, embeddedVectors), chunks),
                    OnlineMetrics.empty());
        }
    }

    /** Overall online metrics; rates are null when the denominator is empty. */
    public record OnlineMetrics(
            long queries,
            long zeroHits,
            Double zeroHitRate,
            long rowsWithVerdict,
            long answerable,
            Double answerableRate,
            Integer latencyP50Ms,
            Integer latencyP95Ms,
            List<ProductMetrics> byProduct,
            StageMetrics stages) {

        public static OnlineMetrics empty() {
            return new OnlineMetrics(0, 0, null, 0, 0, null, null, null, List.of(),
                    StageMetrics.empty());
        }

        /** Compatibility constructor for callers that predate stage metrics. */
        public OnlineMetrics(long queries, long zeroHits, Double zeroHitRate,
                long rowsWithVerdict, long answerable, Double answerableRate,
                Integer latencyP50Ms, Integer latencyP95Ms, List<ProductMetrics> byProduct) {
            this(queries, zeroHits, zeroHitRate, rowsWithVerdict, answerable, answerableRate,
                    latencyP50Ms, latencyP95Ms, byProduct, StageMetrics.empty());
        }

        public OnlineMetrics {
            byProduct = byProduct == null ? List.of() : List.copyOf(byProduct);
            stages = stages == null ? StageMetrics.empty() : stages;
        }
    }

    /**
     * Per-stage percentiles from the query log. Each stage has its own sample
     * population; a null percentile means the stage never ran in the window.
     */
    public record StageMetrics(
            Integer resolveP50Ms,
            Integer resolveP95Ms,
            Integer embeddingP50Ms,
            Integer embeddingP95Ms,
            Integer luceneP50Ms,
            Integer luceneP95Ms,
            Integer passageRerankP50Ms,
            Integer passageRerankP95Ms,
            Integer crossEncoderP50Ms,
            Integer crossEncoderP95Ms,
            Integer answerabilityP50Ms,
            Integer answerabilityP95Ms,
            int sampleCount) {

        public static StageMetrics empty() {
            return new StageMetrics(null, null, null, null, null, null, null, null,
                    null, null, null, null, 0);
        }
    }

    /** Per-product online metrics; {@code product} is "unscoped" for NULL rows. */
    public record ProductMetrics(
            String product,
            long queries,
            long zeroHits,
            Double zeroHitRate,
            long rowsWithVerdict,
            long answerable,
            Double answerableRate,
            Integer latencyP50Ms,
            Integer latencyP95Ms) {
    }
}
