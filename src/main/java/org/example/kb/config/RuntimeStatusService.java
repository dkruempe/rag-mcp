package org.example.kb.config;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.IndexState;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.index.SearchIndex;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
import org.example.kb.store.SkippedItemRepository;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Single source of truth for runtime state. Health, {@code kb status}/{@code kb doctor}
 * and the MCP {@code kb_health} tool all read this view instead of re-deriving it.
 */
@Service
public class RuntimeStatusService {

    private static final String REBUILD_HINT =
            "Run --kb.mode=rebuild-index (or --kb.mode=batch for pending documents) "
                    + "to catch up the Lucene index.";
    private static final String RETRY_HINT =
            "Run --kb.mode=retry-failed to retry failed documents and unresolved skipped items.";
    private static final String REBUILD_AND_RETRY_HINT =
            REBUILD_HINT + " Then run --kb.mode=retry-failed for failed documents and "
                    + "unresolved skipped items.";

    private final JdbcTemplate jdbc;
    private final SearchIndex index;
    private final IndexStateRepository indexState;
    private final ChunkRepository chunks;
    private final DocumentRepository documents;
    private final SkippedItemRepository skippedItems;
    private final EmbeddingService embeddings;

    public RuntimeStatusService(JdbcTemplate jdbc, SearchIndex index, IndexStateRepository indexState,
            ChunkRepository chunks, DocumentRepository documents, SkippedItemRepository skippedItems,
            EmbeddingService embeddings) {
        this.jdbc = jdbc;
        this.index = index;
        this.indexState = indexState;
        this.chunks = chunks;
        this.documents = documents;
        this.skippedItems = skippedItems;
        this.embeddings = embeddings;
    }

    public RuntimeStatus status() {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("checked_at", Instant.now().toString());

        Integer one;
        try {
            one = jdbc.queryForObject("VALUES 1", Integer.class);
        } catch (RuntimeException e) {
            details.put("derby", "unreachable");
            details.put("error", message(e));
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Derby is unreachable: " + message(e)),
                    "Check kb.db.url and that no other process holds the Derby directory.", details);
        }
        if (one == null || one != 1) {
            details.put("derby", "unexpected probe result");
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Derby probe returned " + one + " instead of 1"),
                    "Check kb.db.url and the Derby log for a broken database.", details);
        }

        IndexState state;
        long dbChunks;
        long maxRev;
        long documentCount;
        long failedDocuments;
        long unresolvedSkipped;
        try {
            state = indexState.load();
            dbChunks = chunks.countActive();
            maxRev = documents.maxRev();
            documentCount = documents.count();
            failedDocuments = documents.countByStatus(DocumentStatus.FAILED);
            unresolvedSkipped = skippedItems.countUnresolved();
        } catch (RuntimeException e) {
            details.put("derby", "unreachable");
            details.put("error", message(e));
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Derby read failed: " + message(e)),
                    "Check kb.db.url and the Derby log for a broken database.", details);
        }

        details.put("derby", "up");
        details.put("failed_documents", failedDocuments);
        details.put("unresolved_skipped_items", unresolvedSkipped);

        long luceneChunks;
        int segments;
        try {
            var stats = index.stats();
            luceneChunks = stats.chunkCount();
            segments = stats.segments();
        } catch (Exception e) {
            details.put("derby", "up");
            details.put("lucene", "unreachable");
            details.put("error", message(e));
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Lucene is unreachable: " + message(e)),
                    "Check kb.index.path and the log file, then run --kb.mode=rebuild-index.", details);
        }

        details.put("derby", "up");
        details.put("documents", documentCount);
        details.put("chunks", dbChunks);
        details.put("indexed_chunks", luceneChunks);
        details.put("lucene_segments", segments);
        details.put("derby_rev", state.derbyRev());
        details.put("max_document_rev", maxRev);
        details.put("indexed_at", state.updatedAt() == null ? "" : state.updatedAt().toString());

        long embeddedVectors = 0L;
        long coveredChunks = 0L;
        long orphanedEmbeddings = 0L;
        boolean embeddingAvailable = embeddings.available();
        if (embeddingAvailable) {
            // Distinct cache rows, not chunks: identical chunk text shares one hash,
            // so this is usually smaller than the chunk count by design.
            embeddedVectors = embeddings.cachedCount();
            coveredChunks = embeddings.coveredCount();
            orphanedEmbeddings = embeddings.orphanedCount();
            String modelId = embeddings.modelId();
            details.put("embedding_model", modelId == null ? "" : modelId);
        }
        details.put("embedded_vectors", embeddedVectors);
        details.put("covered_chunks", coveredChunks);
        details.put("embedding_coverage_ratio", coverageRatio(coveredChunks, dbChunks));
        // Chunks per distinct vector: identical chunk text shares one cache row
        // (primary key is chunk_hash + model), so embedded_vectors is normally
        // smaller than covered_chunks by design, not a coverage gap.
        details.put("dedup_factor", dedupFactor(coveredChunks, embeddedVectors));
        // Deprecated aliases, kept for one release: embedded_chunks always meant
        // cache rows (vectors), embedded_coverage always meant covered chunks.
        details.put("embedded_chunks", embeddedVectors);
        details.put("embedded_coverage", coveredChunks);
        details.put("orphaned_embeddings", orphanedEmbeddings);

        List<String> reasons = new ArrayList<>();
        boolean indexLag = false;
        if (dbChunks != luceneChunks) {
            details.put("index_lag", true);
            reasons.add("Chunk counts differ: Derby=" + dbChunks + ", Lucene=" + luceneChunks);
            indexLag = true;
        }
        if (state.derbyRev() < maxRev) {
            details.put("index_lag", true);
            reasons.add("Lucene is behind Derby: derby_rev=" + state.derbyRev()
                    + ", max_document_rev=" + maxRev);
            indexLag = true;
        }
        boolean embeddingNeedsRebuild = false;
        if (embeddingAvailable && coveredChunks < dbChunks) {
            details.put("embedding_lag", true);
            reasons.add("Embedding coverage is incomplete: covered_chunks=" + coveredChunks
                    + " of chunks=" + dbChunks + " (coverage "
                    + coverageRatio(coveredChunks, dbChunks) + ")");
            embeddingNeedsRebuild = true;
        }
        boolean attention = failedDocuments > 0 || unresolvedSkipped > 0;
        if (attention) {
            reasons.add(failedDocuments + " failed documents / " + unresolvedSkipped
                    + " skipped items need attention");
        }

        if (reasons.isEmpty()) {
            return new RuntimeStatus(RuntimeStatus.Status.READY, List.of(),
                    "No action required; Derby and Lucene are consistent.", details);
        }
        boolean rebuild = indexLag || embeddingNeedsRebuild;
        String nextStep;
        if (rebuild && attention) {
            nextStep = REBUILD_AND_RETRY_HINT;
        } else if (rebuild) {
            nextStep = REBUILD_HINT;
        } else {
            nextStep = RETRY_HINT;
        }
        return new RuntimeStatus(RuntimeStatus.Status.DEGRADED, reasons, nextStep, details);
    }

    /** Covered chunks divided by active chunks, rounded to four decimals (0..1). */
    /** Covered chunks per distinct vector; 1.0 when there is nothing to dedupe. */
    static double dedupFactor(long coveredChunks, long embeddedVectors) {
        if (embeddedVectors <= 0) {
            return coveredChunks <= 0 ? 1.0 : (double) coveredChunks;
        }
        return Math.round((double) coveredChunks / embeddedVectors * 1000.0) / 1000.0;
    }

    static double coverageRatio(long coveredChunks, long chunks) {
        if (chunks <= 0) {
            return coveredChunks <= 0 ? 1.0 : 0.0;
        }
        double ratio = Math.min(1.0, Math.max(0.0, (double) coveredChunks / chunks));
        return Math.round(ratio * 10_000.0) / 10_000.0;
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
