package io.github.dkruempe.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import javax.sql.DataSource;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.metrics.MetricSnapshotService;
import io.github.dkruempe.kb.store.MetricSnapshot;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The snapshot table is append-only; the newest run must be selectable with one
 * query and its JSON attributes must survive the round trip on Derby.
 */
class JdbcMetricSnapshotRepositoryTest {

    private DataSource dataSource;
    private JdbcMetricSnapshotRepository repository;

    @BeforeEach
    void setUp() {
        dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        repository = new JdbcMetricSnapshotRepository(JdbcClient.create(dataSource));
    }

    @Test
    void roundTripsAllColumnsAndReturnsTheNewestRun() {
        Instant older = Instant.parse("2026-10-01T10:00:00Z");
        Instant newer = Instant.parse("2026-10-02T10:00:00Z");
        repository.saveAll(List.of(
                new MetricSnapshot(older, "instance", "kb", "documents", 1.0, null, "count",
                        "{\"run\":\"old\"}"),
                new MetricSnapshot(older, "instance", "kb", "chunks", 2.0, null, "count", null)));
        repository.saveAll(List.of(
                new MetricSnapshot(newer, "instance", "kb", "documents", 3.0, null, "count",
                        "{\"run\":\"new\"}"),
                new MetricSnapshot(newer, "instance", "kb", "status", null, "READY", null,
                        "{\"reasons\":[]}")));

        List<MetricSnapshot> latest = repository.latest("kb", "instance");

        assertThat(latest).extracting(MetricSnapshot::metric)
                .containsExactly("documents", "status");
        assertThat(latest).extracting(MetricSnapshot::capturedAt)
                .containsOnly(newer);
        assertThat(latest.get(0).value()).isEqualTo(3.0);
        assertThat(latest.get(0).unit()).isEqualTo("count");
        assertThat(latest.get(0).attributes()).isEqualTo("{\"run\":\"new\"}");
        assertThat(latest.get(1).textValue()).isEqualTo("READY");
        assertThat(latest).allSatisfy(row -> assertThat(row.id()).isNotNull());
    }

    @Test
    void emptyTableReturnsNoRows() {
        assertThat(repository.latest("kb", "instance")).isEmpty();
    }

    @Test
    void deleteOlderThanRemovesOnlyOldRuns() {
        Instant now = Instant.now();
        repository.saveAll(List.of(
                new MetricSnapshot(now.minus(31, ChronoUnit.DAYS), "instance", "kb",
                        "documents", 1.0, null, "count", null),
                new MetricSnapshot(now.minus(1, ChronoUnit.DAYS), "instance", "kb",
                        "documents", 2.0, null, "count", null)));

        int deleted = repository.deleteOlderThan(now.minus(30, ChronoUnit.DAYS));

        assertThat(deleted).isEqualTo(1);
        assertThat(repository.latest("kb", "instance"))
                .singleElement()
                .satisfies(row -> assertThat(row.value()).isEqualTo(2.0));
    }

    @Test
    void serviceWritePrunesTheRetentionWindow() {
        Instant now = Instant.now();
        repository.saveAll(List.of(new MetricSnapshot(now.minus(31, ChronoUnit.DAYS),
                "instance", "kb", "documents", 1.0, null, "count", null)));
        MetricSnapshotService service = new MetricSnapshotService(repository);

        service.write(List.of(new MetricSnapshot(now, "instance", "kb", "documents",
                2.0, null, "count", null)));

        assertThat(repository.latest("kb", "instance"))
                .singleElement()
                .satisfies(row -> assertThat(row.value()).isEqualTo(2.0));
        assertThat(repository.latest("kb", "instance")).isNotEmpty();
    }

    @Test
    void roundTripsTheQuotedValueColumnOnH2() {
        DataSource h2 = h2Database();
        new DatabaseBootstrap(h2).afterPropertiesSet();
        JdbcMetricSnapshotRepository h2Repository =
                new JdbcMetricSnapshotRepository(JdbcClient.create(h2));
        Instant now = Instant.now();

        h2Repository.saveAll(List.of(new MetricSnapshot(now, "instance", "kb", "documents",
                7.0, null, "count", "{\"run\":\"h2\"}")));

        assertThat(h2Repository.latest("kb", "instance"))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.value()).isEqualTo(7.0);
                    assertThat(row.attributes()).isEqualTo("{\"run\":\"h2\"}");
                });
    }

    @Test
    void latestIsScopedBySourceAndScope() {
        Instant now = Instant.now();
        repository.saveAll(List.of(
                new MetricSnapshot(now, "instance", "kb", "documents", 1.0, null, "count", null),
                new MetricSnapshot(now, "test", "junit", "tests", 5.0, null, "count", null),
                new MetricSnapshot(now, "entity:climate", "homeassistant", "temperature",
                        21.5, null, "celsius", "{\"unit\":\"C\"}")));

        assertThat(repository.latest("junit", "test"))
                .singleElement()
                .satisfies(row -> assertThat(row.textValue()).isNull(),
                        row -> assertThat(row.value()).isEqualTo(5.0));
        assertThat(repository.latest("homeassistant", "entity:climate"))
                .singleElement()
                .satisfies(row -> assertThat(row.unit()).isEqualTo("celsius"));
    }

    private static DataSource memoryDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-metric-" + System.nanoTime() + ";create=true");
        return dataSource;
    }

    private static DataSource h2Database() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.h2.Driver");
        dataSource.setUrl("jdbc:h2:mem:kb-metric-h2-" + System.nanoTime()
                + ";DB_CLOSE_DELAY=-1");
        dataSource.setUsername("sa");
        return dataSource;
    }
}
