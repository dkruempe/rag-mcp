package org.example.kb.config;

import java.time.Instant;

import org.example.kb.domain.IndexState;
import org.example.kb.index.SearchIndex;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Health shows the two-store contract explicitly: Derby must be reachable and the
 * Lucene chunk count must match the last committed watermark.
 */
@Component("kb")
public class KbHealthIndicator implements HealthIndicator {

    private final JdbcTemplate jdbc;
    private final SearchIndex index;
    private final IndexStateRepository indexState;
    private final ChunkRepository chunks;
    private final DocumentRepository documents;

    public KbHealthIndicator(JdbcTemplate jdbc, SearchIndex index, IndexStateRepository indexState,
            ChunkRepository chunks, DocumentRepository documents) {
        this.jdbc = jdbc;
        this.index = index;
        this.indexState = indexState;
        this.chunks = chunks;
        this.documents = documents;
    }

    @Override
    public Health health() {
        Integer one;
        try {
            one = jdbc.queryForObject("VALUES 1", Integer.class);
        } catch (RuntimeException e) {
            return Health.down(e).withDetail("derby", "unreachable").build();
        }
        if (one == null || one != 1) {
            return Health.down().withDetail("derby", "unexpected probe result").build();
        }

        IndexState state = indexState.load();
        long dbChunks = chunks.count();
        long maxRev = documents.maxRev();
        long luceneChunks;
        int segments;
        try {
            var stats = index.stats();
            luceneChunks = stats.chunkCount();
            segments = stats.segments();
        } catch (Exception e) {
            return Health.down(e).withDetail("lucene", "unreachable").build();
        }

        Health.Builder builder = dbChunks == luceneChunks && state.derbyRev() >= maxRev
                ? Health.up()
                : Health.up().withDetail("index_lag", true);
        return builder
                .withDetail("derby", "up")
                .withDetail("documents", documents.count())
                .withDetail("chunks", dbChunks)
                .withDetail("indexed_chunks", luceneChunks)
                .withDetail("lucene_segments", segments)
                .withDetail("derby_rev", state.derbyRev())
                .withDetail("max_document_rev", maxRev)
                .withDetail("indexed_at", state.updatedAt() == null ? "" : state.updatedAt().toString())
                .withDetail("checked_at", Instant.now().toString())
                .build();
    }
}
