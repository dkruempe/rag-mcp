package io.github.dkruempe.kb.admin;

import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public class AdminJobRepository {

    private static final RowMapper<AdminJob> MAPPER = (rs, rowNum) -> new AdminJob(
            rs.getString("id"),
            AdminJobType.valueOf(rs.getString("type")),
            AdminJobStatus.valueOf(rs.getString("status")),
            rs.getString("params_json"),
            rs.getString("message"),
            rs.getString("created_by"),
            instant(rs, "created_at"),
            instant(rs, "started_at"),
            instant(rs, "finished_at"),
            nullableLong(rs, "execution_id"),
            rs.getLong("processed"),
            rs.getLong("total"),
            rs.getString("unit"),
            rs.getDouble("rate_per_second"),
            nullableLong(rs, "eta_seconds"),
            rs.getString("detail"));

    private final JdbcClient jdbc;

    public AdminJobRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public void save(AdminJob job) {
        boolean exists = jdbc.sql("SELECT COUNT(*) FROM admin_job WHERE id = :id")
                .param("id", job.id())
                .query(Long.class)
                .single() > 0;
        if (exists) {
            jdbc.sql("""
                    UPDATE admin_job
                       SET status = :status, params_json = :params, message = :message,
                           started_at = :startedAt, finished_at = :finishedAt,
                           execution_id = :executionId, processed = :processed,
                           total = :total, unit = :unit, rate_per_second = :rate,
                           eta_seconds = :eta, detail = :detail
                     WHERE id = :id
                    """)
                    .param("id", job.id())
                    .param("status", job.status().name())
                    .param("params", job.paramsJson(), Types.VARCHAR)
                    .param("message", job.message(), Types.VARCHAR)
                    .param("startedAt", timestamp(job.startedAt()), Types.TIMESTAMP)
                    .param("finishedAt", timestamp(job.finishedAt()), Types.TIMESTAMP)
                    .param("executionId", job.executionId(), Types.BIGINT)
                    .param("processed", job.processed())
                    .param("total", job.total())
                    .param("unit", job.unit(), Types.VARCHAR)
                    .param("rate", job.ratePerSecond())
                    .param("eta", job.etaSeconds(), Types.BIGINT)
                    .param("detail", job.detail(), Types.VARCHAR)
                    .update();
            return;
        }
        jdbc.sql("""
                INSERT INTO admin_job
                    (id, type, status, params_json, message, created_by, created_at,
                     started_at, finished_at, execution_id, processed, total, unit,
                     rate_per_second, eta_seconds, detail)
                VALUES
                    (:id, :type, :status, :params, :message, :createdBy, :createdAt,
                     :startedAt, :finishedAt, :executionId, :processed, :total, :unit,
                     :rate, :eta, :detail)
                """)
                .param("id", job.id())
                .param("type", job.type().name())
                .param("status", job.status().name())
                .param("params", job.paramsJson(), Types.VARCHAR)
                .param("message", job.message(), Types.VARCHAR)
                .param("createdBy", job.createdBy(), Types.VARCHAR)
                .param("createdAt", timestamp(job.createdAt()), Types.TIMESTAMP)
                .param("startedAt", timestamp(job.startedAt()), Types.TIMESTAMP)
                .param("finishedAt", timestamp(job.finishedAt()), Types.TIMESTAMP)
                .param("executionId", job.executionId(), Types.BIGINT)
                .param("processed", job.processed())
                .param("total", job.total())
                .param("unit", job.unit(), Types.VARCHAR)
                .param("rate", job.ratePerSecond())
                .param("eta", job.etaSeconds(), Types.BIGINT)
                .param("detail", job.detail(), Types.VARCHAR)
                .update();
    }

    public Optional<AdminJob> findById(String id) {
        return jdbc.sql("SELECT * FROM admin_job WHERE id = :id")
                .param("id", id)
                .query(MAPPER)
                .optional();
    }

    public List<AdminJob> findRecent(int limit) {
        return jdbc.sql("SELECT * FROM admin_job ORDER BY created_at DESC FETCH FIRST "
                        + Math.max(1, Math.min(100, limit)) + " ROWS ONLY")
                .query(MAPPER)
                .list();
    }

    private static Instant instant(java.sql.ResultSet rs, String column)
            throws java.sql.SQLException {
        java.sql.Timestamp value = rs.getTimestamp(column);
        return value == null ? null : value.toInstant();
    }

    private static java.sql.Timestamp timestamp(Instant instant) {
        return instant == null ? null : java.sql.Timestamp.from(instant);
    }

    private static Long nullableLong(java.sql.ResultSet rs, String column) throws java.sql.SQLException {
        long value = rs.getLong(column);
        return rs.wasNull() ? null : value;
    }
}
