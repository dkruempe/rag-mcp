package org.example.kb.search;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.IndexState;
import org.example.kb.domain.SourceSummary;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.index.SearchIndex;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
import org.example.kb.store.QueryLogRepository;
import org.example.kb.store.SkippedItemRepository;
import org.example.kb.store.SourceRepository;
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
                coverageRatio(coveredChunks, chunkCount));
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
            double embeddingCoverageRatio) {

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
                    coverageRatio(Math.min(chunks, embeddedVectors), chunks));
        }
    }
}
