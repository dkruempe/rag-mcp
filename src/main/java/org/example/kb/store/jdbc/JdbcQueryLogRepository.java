package org.example.kb.store.jdbc;

import java.time.Instant;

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
    public void log(String queryText, String mode, Long topDocId, int hitCount, int latencyMs) {
        jdbc.sql("""
                INSERT INTO query_log (ts, query_text, mode, top_doc_id, hit_count, latency_ms)
                VALUES (:ts, :queryText, :mode, :topDocId, :hitCount, :latencyMs)
                """)
                .param("ts", JdbcMapping.timestamp(Instant.now()))
                .param("queryText", truncate(queryText, 2000))
                .param("mode", mode)
                .param("topDocId", topDocId)
                .param("hitCount", hitCount)
                .param("latencyMs", latencyMs)
                .update();
    }

    @Override
    public long count() {
        Long count = jdbc.sql("SELECT COUNT(*) FROM query_log").query(Long.class).single();
        return count == null ? 0 : count;
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
