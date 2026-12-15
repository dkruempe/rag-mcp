package io.github.dkruempe.kb.store.jdbc;

import java.time.Instant;

import io.github.dkruempe.kb.store.QueryLogEntry;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcQueryLogRepository implements QueryLogRepository {

    private final JdbcClient jdbc;

    public JdbcQueryLogRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void log(QueryLogEntry entry) {
        jdbc.sql("""
                INSERT INTO query_log (ts, query_text, mode, top_doc_id, hit_count, latency_ms,
                        product, answerable, confidence, answerability_method, top_chunk_id,
                        expanded_query, top_score, result_mode, resolve_ms, embedding_ms,
                        lucene_ms, passage_rerank_ms, cross_encoder_ms, answerability_ms,
                        cache_hit, coalesced, attempts)
                VALUES (:ts, :queryText, :mode, :topDocId, :hitCount, :latencyMs,
                        :product, :answerable, :confidence, :answerabilityMethod, :topChunkId,
                        :expandedQuery, :topScore, :resultMode, :resolveMs, :embeddingMs,
                        :luceneMs, :passageRerankMs, :crossEncoderMs, :answerabilityMs,
                        :cacheHit, :coalesced, :attempts)
                """)
                .param("ts", JdbcMapping.timestamp(Instant.now()))
                .param("queryText", truncate(entry.queryText(), 2000))
                .param("mode", entry.mode())
                .param("topDocId", entry.topDocId())
                .param("hitCount", entry.hitCount())
                .param("latencyMs", entry.latencyMs())
                .param("product", truncate(entry.product(), 64))
                .param("answerable", entry.answerable())
                .param("confidence", entry.confidence())
                .param("answerabilityMethod", truncate(entry.answerabilityMethod(), 64))
                .param("topChunkId", entry.topChunkId())
                .param("expandedQuery", truncate(entry.expandedQuery(), 2000))
                .param("topScore", entry.topScore())
                .param("resultMode", truncate(entry.resultMode(), 16))
                .param("resolveMs", entry.timings().resolveMs())
                .param("embeddingMs", entry.timings().embeddingMs())
                .param("luceneMs", entry.timings().luceneMs())
                .param("passageRerankMs", entry.timings().passageRerankMs())
                .param("crossEncoderMs", entry.timings().crossEncoderMs())
                .param("answerabilityMs", entry.timings().answerabilityMs())
                .param("cacheHit", entry.timings().cacheHit())
                .param("coalesced", entry.timings().coalesced())
                .param("attempts", entry.timings().attempts())
                .update();
    }

    @Override
    public java.util.List<StageLatencySample> stageLatencySamples() {
        return jdbc.sql("""
                SELECT resolve_ms, embedding_ms, lucene_ms, passage_rerank_ms,
                       cross_encoder_ms, answerability_ms
                  FROM query_log
                 WHERE latency_ms IS NOT NULL
                 ORDER BY id DESC
                 FETCH FIRST 20000 ROWS ONLY
                """)
                .query((rs, rowNum) -> new StageLatencySample(
                        nullableInt(rs, 1), nullableInt(rs, 2), nullableInt(rs, 3),
                        nullableInt(rs, 4), nullableInt(rs, 5), nullableInt(rs, 6)))
                .list();
    }

    private static Integer nullableInt(java.sql.ResultSet rs, int index) throws java.sql.SQLException {
        int value = rs.getInt(index);
        return rs.wasNull() ? null : value;
    }

    @Override
    public long count() {
        Long count = jdbc.sql("SELECT COUNT(*) FROM query_log").query(Long.class).single();
        return count == null ? 0 : count;
    }

    @Override
    public long countOlderThan(java.time.Instant cutoff) {
        Long count = jdbc.sql("SELECT COUNT(*) FROM query_log WHERE ts < :cutoff")
                .param("cutoff", JdbcMapping.timestamp(cutoff))
                .query(Long.class)
                .single();
        return count == null ? 0 : count;
    }

    @Override
    public long deleteOlderThan(java.time.Instant cutoff) {
        return jdbc.sql("DELETE FROM query_log WHERE ts < :cutoff")
                .param("cutoff", JdbcMapping.timestamp(cutoff))
                .update();
    }

    @Override
    public AnswerabilityFillRate answerabilityFillRate() {
        return jdbc.sql("""
                SELECT COUNT(*), COUNT(answerable) FROM query_log
                """)
                .query((rs, rowNum) -> {
                    long total = rs.getLong(1);
                    long answerable = rs.getLong(2);
                    double ratio = total == 0 ? 0.0 : (double) answerable / total;
                    return new AnswerabilityFillRate(total, answerable,
                            Math.round(ratio * 10_000.0) / 10_000.0);
                })
                .single();
    }

    @Override
    public OnlineQueryCounts onlineQueryCounts() {
        return jdbc.sql("""
                SELECT COUNT(*),
                       COUNT(CASE WHEN hit_count = 0 THEN 1 END),
                       COUNT(answerable),
                       COUNT(CASE WHEN answerable = TRUE THEN 1 END)
                  FROM query_log
                """)
                .query((rs, rowNum) -> new OnlineQueryCounts(
                        rs.getLong(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)))
                .single();
    }

    @Override
    public java.util.List<ProductQueryCounts> productQueryCounts() {
        return jdbc.sql("""
                SELECT product,
                       COUNT(*),
                       COUNT(CASE WHEN hit_count = 0 THEN 1 END),
                       COUNT(answerable),
                       COUNT(CASE WHEN answerable = TRUE THEN 1 END)
                  FROM query_log
                 GROUP BY product
                 ORDER BY product
                """)
                .query((rs, rowNum) -> new ProductQueryCounts(
                        rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4),
                        rs.getLong(5)))
                .list();
    }

    /**
     * Recent latency samples, bounded so the overview pages do not load the
     * entire query history on every refresh. Percentiles are order-independent,
     * so the newest rows are as useful as a full scan.
     */
    @Override
    public java.util.List<LatencySample> latencySamples() {
        return jdbc.sql("""
                SELECT product, latency_ms
                  FROM query_log
                 WHERE latency_ms IS NOT NULL
                 ORDER BY id DESC
                 FETCH FIRST 20000 ROWS ONLY
                """)
                .query((rs, rowNum) -> new LatencySample(
                        rs.getString(1), rs.getInt(2)))
                .list();
    }

    @Override
    public java.util.List<QueryLogRepository.QueryLogRow> sample(int limit, long seed) {
        if (limit <= 0) {
            return java.util.List.of();
        }
        java.util.List<QueryLogRepository.QueryLogRow> rows = jdbc.sql("""
                SELECT id, query_text, mode, top_doc_id FROM query_log
                """)
                .query((rs, rowNum) -> new QueryLogRepository.QueryLogRow(
                        rs.getLong("id"), rs.getString("query_text"), rs.getString("mode"),
                        rs.getObject("top_doc_id") == null ? null : rs.getLong("top_doc_id")))
                .list();
        if (rows.size() <= limit) {
            return rows;
        }
        java.util.Random random = new java.util.Random(seed);
        java.util.List<QueryLogRepository.QueryLogRow> reservoir =
                new java.util.ArrayList<>(limit);
        for (int index = 0; index < rows.size(); index++) {
            QueryLogRepository.QueryLogRow row = rows.get(index);
            if (index < limit) {
                reservoir.add(row);
            } else {
                int slot = random.nextInt(index + 1);
                if (slot < limit) {
                    reservoir.set(slot, row);
                }
            }
        }
        return reservoir;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
