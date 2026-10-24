package org.example.kb.config;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.example.kb.domain.IndexState;
import org.example.kb.index.SearchIndex;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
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

    private final JdbcTemplate jdbc;
    private final SearchIndex index;
    private final IndexStateRepository indexState;
    private final ChunkRepository chunks;
    private final DocumentRepository documents;

    public RuntimeStatusService(JdbcTemplate jdbc, SearchIndex index, IndexStateRepository indexState,
            ChunkRepository chunks, DocumentRepository documents) {
        this.jdbc = jdbc;
        this.index = index;
        this.indexState = indexState;
        this.chunks = chunks;
        this.documents = documents;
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
        try {
            state = indexState.load();
            dbChunks = chunks.count();
            maxRev = documents.maxRev();
            documentCount = documents.count();
        } catch (RuntimeException e) {
            details.put("derby", "unreachable");
            details.put("error", message(e));
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Derby read failed: " + message(e)),
                    "Check kb.db.url and the Derby log for a broken database.", details);
        }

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

        List<String> reasons = new ArrayList<>();
        if (dbChunks != luceneChunks) {
            details.put("index_lag", true);
            reasons.add("Chunk counts differ: Derby=" + dbChunks + ", Lucene=" + luceneChunks);
        }
        if (state.derbyRev() < maxRev) {
            details.put("index_lag", true);
            reasons.add("Lucene is behind Derby: derby_rev=" + state.derbyRev()
                    + ", max_document_rev=" + maxRev);
        }

        if (reasons.isEmpty()) {
            return new RuntimeStatus(RuntimeStatus.Status.READY, List.of(),
                    "No action required; Derby and Lucene are consistent.", details);
        }
        return new RuntimeStatus(RuntimeStatus.Status.DEGRADED, reasons, REBUILD_HINT, details);
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
