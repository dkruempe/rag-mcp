package io.github.dkruempe.kb.store.jdbc;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.domain.SkippedItem;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcSkippedItemRepository implements SkippedItemRepository {

    private static final int REASON_MAX = 2000;

    private static final RowMapper<SkippedItem> SKIPPED_ITEM_MAPPER = (rs, rowNum) -> new SkippedItem(
            rs.getLong("id"),
            nullableLong(rs, "doc_id"),
            nullableLong(rs, "source_id"),
            rs.getString("external_id"),
            rs.getString("reason"),
            JdbcMapping.instant(rs, "failed_at"),
            rs.getInt("retry_count"),
            rs.getBoolean("resolved"));

    private final JdbcClient jdbc;

    public JdbcSkippedItemRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void insert(long docId, Long sourceId, String externalId, String reason, Instant failedAt) {
        jdbc.sql("""
                INSERT INTO skipped_item (doc_id, source_id, external_id, reason, failed_at,
                                          retry_count, resolved)
                VALUES (:docId, :sourceId, :externalId, :reason, :failedAt, 0, FALSE)
                """)
                .param("docId", docId)
                .param("sourceId", sourceId, Types.BIGINT)
                .param("externalId", externalId, Types.VARCHAR)
                .param("reason", truncate(reason, REASON_MAX))
                .param("failedAt", JdbcMapping.timestamp(failedAt))
                .update();
    }

    @Override
    public int markResolved(Long sourceId) {
        if (sourceId == null) {
            return jdbc.sql("""
                    UPDATE skipped_item SET resolved = TRUE, retry_count = retry_count + 1
                    WHERE resolved = FALSE
                    """)
                    .update();
        }
        return jdbc.sql("""
                UPDATE skipped_item SET resolved = TRUE, retry_count = retry_count + 1
                WHERE resolved = FALSE AND source_id = :sourceId
                """)
                .param("sourceId", sourceId)
                .update();
    }

    @Override
    public List<SkippedItem> findUnresolved(Long sourceId) {
        if (sourceId == null) {
            return jdbc.sql("""
                    SELECT * FROM skipped_item WHERE resolved = FALSE ORDER BY failed_at DESC, id DESC
                    """)
                    .query(SKIPPED_ITEM_MAPPER)
                    .list();
        }
        return jdbc.sql("""
                SELECT * FROM skipped_item
                WHERE resolved = FALSE AND source_id = :sourceId
                ORDER BY failed_at DESC, id DESC
                """)
                .param("sourceId", sourceId)
                .query(SKIPPED_ITEM_MAPPER)
                .list();
    }

    @Override
    public long countUnresolved() {
        Long count = jdbc.sql("SELECT COUNT(*) FROM skipped_item WHERE resolved = FALSE")
                .query(Long.class)
                .single();
        return count == null ? 0 : count;
    }

    private static String truncate(String value, int max) {
        if (value == null || value.isBlank()) {
            return "unknown error";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static Long nullableLong(ResultSet rs, String column) throws SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
