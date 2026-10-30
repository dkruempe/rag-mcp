package org.example.kb.store.jdbc;

import java.time.Instant;

import org.example.kb.store.QueryLogEntry;
import org.example.kb.store.QueryLogRepository;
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
                        expanded_query, top_score, result_mode)
                VALUES (:ts, :queryText, :mode, :topDocId, :hitCount, :latencyMs,
                        :product, :answerable, :confidence, :answerabilityMethod, :topChunkId,
                        :expandedQuery, :topScore, :resultMode)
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
                .update();
    }

    @Override
    public long count() {
        Long count = jdbc.sql("SELECT COUNT(*) FROM query_log").query(Long.class).single();
        return count == null ? 0 : count;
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

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
