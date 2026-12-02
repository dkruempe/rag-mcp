package io.github.dkruempe.kb.store.jdbc;

import java.sql.Types;
import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.store.MetricSnapshot;
import io.github.dkruempe.kb.store.MetricSnapshotRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcMetricSnapshotRepository implements MetricSnapshotRepository {

    // VALUE is a reserved word in H2 2.x; quote the column and alias it for the
    // row mapper so the same SQL runs on Derby and H2.
    private static final String COLUMNS =
            "id, captured_at, scope, source, metric, \"value\" AS metric_value, "
                    + "text_value, unit, attributes";

    private final JdbcClient jdbc;

    public JdbcMetricSnapshotRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    @Transactional
    public void saveAll(List<MetricSnapshot> snapshots) {
        if (snapshots == null || snapshots.isEmpty()) {
            return;
        }
        for (MetricSnapshot snapshot : snapshots) {
            jdbc.sql("""
                    INSERT INTO metric_snapshot
                        (captured_at, scope, source, metric, "value", text_value, unit,
                         attributes)
                    VALUES
                        (:capturedAt, :scope, :source, :metric, :value, :textValue, :unit,
                         :attributes)
                    """)
                    .param("capturedAt", JdbcMapping.timestamp(snapshot.capturedAt()),
                            Types.TIMESTAMP)
                    .param("scope", truncate(snapshot.scope(), 64))
                    .param("source", truncate(snapshot.source(), 64))
                    .param("metric", truncate(snapshot.metric(), 128))
                    .param("value", snapshot.value())
                    .param("textValue", truncate(snapshot.textValue(), 2000))
                    .param("unit", truncate(snapshot.unit(), 32))
                    .param("attributes", snapshot.attributes(), Types.CLOB)
                    .update();
        }
    }

    @Override
    public List<MetricSnapshot> latest(String source, String scope) {
        return jdbc.sql("""
                SELECT %s
                  FROM metric_snapshot
                 WHERE source = :source
                   AND scope = :scope
                   AND captured_at = (
                       SELECT MAX(captured_at)
                         FROM metric_snapshot
                        WHERE source = :source
                          AND scope = :scope)
                 ORDER BY id
                """.formatted(COLUMNS))
                .param("source", source)
                .param("scope", scope)
                .query((rs, rowNum) -> new MetricSnapshot(
                        rs.getLong("id"),
                        JdbcMapping.instant(rs, "captured_at"),
                        rs.getString("scope"),
                        rs.getString("source"),
                        rs.getString("metric"),
                        rs.getObject("metric_value") == null
                                ? null : rs.getDouble("metric_value"),
                        rs.getString("text_value"),
                        rs.getString("unit"),
                        rs.getString("attributes")))
                .list();
    }

    @Override
    @Transactional
    public int deleteOlderThan(Instant cutoff) {
        if (cutoff == null) {
            return 0;
        }
        return jdbc.sql("DELETE FROM metric_snapshot WHERE captured_at < :cutoff")
                .param("cutoff", JdbcMapping.timestamp(cutoff), Types.TIMESTAMP)
                .update();
    }

    private static String truncate(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
