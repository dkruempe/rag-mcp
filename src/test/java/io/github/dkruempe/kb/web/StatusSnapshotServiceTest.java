package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.metrics.MetricSnapshotService;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import io.github.dkruempe.kb.search.StatsService.OnlineMetrics;
import io.github.dkruempe.kb.search.StatsService.ProductMetrics;
import io.github.dkruempe.kb.store.MetricSnapshot;
import io.github.dkruempe.kb.store.jdbc.JdbcMetricSnapshotRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class StatusSnapshotServiceTest {

    private RuntimeStatusService runtimeStatus;
    private StatsService stats;
    private RuntimeStatus status;
    private KbStats kbStats;

    @BeforeEach
    void setUp() {
        runtimeStatus = mock(RuntimeStatusService.class);
        stats = mock(StatsService.class);
        status = new RuntimeStatus(RuntimeStatus.Status.READY, List.of(), "No action required.",
                Map.of("chunks", 1L));
        kbStats = new KbStats(1, 1, 1, 0, 0, null, null, 0, 1, "model", true, List.of());
        when(runtimeStatus.status(false)).thenReturn(status);
        when(stats.stats(any())).thenReturn(kbStats);
    }

    @Test
    void cachesStatusAndStatsWithinTheTtl() {
        StatusSnapshotService service = new StatusSnapshotService(runtimeStatus, stats, 60_000L);

        StatusSnapshotService.Snapshot first = service.snapshot();
        StatusSnapshotService.Snapshot second = service.snapshot();

        assertThat(first.status()).isSameAs(status);
        assertThat(first.stats()).isSameAs(kbStats);
        assertThat(second).isSameAs(first);
        verify(runtimeStatus, times(1)).status(false);
        verify(stats, times(1)).stats(any());
    }

    @Test
    void zeroTtlRefreshesEveryCall() {
        StatusSnapshotService service = new StatusSnapshotService(runtimeStatus, stats, 0L);

        service.snapshot();
        service.snapshot();

        verify(runtimeStatus, times(2)).status(false);
        verify(stats, times(2)).stats(any());
    }

    @Test
    void statusFailureBecomesADownSnapshotAndStillTriesStats() {
        when(runtimeStatus.status(false)).thenThrow(new IllegalStateException("derby down"));
        StatusSnapshotService service = new StatusSnapshotService(runtimeStatus, stats, 60_000L);

        StatusSnapshotService.Snapshot snapshot = service.snapshot();

        assertThat(snapshot.status().status()).isEqualTo(RuntimeStatus.Status.DOWN);
        assertThat(snapshot.status().reasons())
                .containsExactly("Status check failed. See KB_HOME/logs/kb.log for details.");
        assertThat(snapshot.stats()).isSameAs(kbStats);
    }

    @Test
    void statsFailureKeepsTheStatusAndReportsTheError() {
        when(stats.stats(any())).thenThrow(new IllegalStateException("stats offline"));
        StatusSnapshotService service = new StatusSnapshotService(runtimeStatus, stats, 60_000L);

        StatusSnapshotService.Snapshot snapshot = service.snapshot();

        assertThat(snapshot.status().status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(snapshot.stats()).isNull();
        assertThat(snapshot.statsError()).isEqualTo("see KB_HOME/logs/kb.log for details");
    }

    @Test
    void emptyTableComputesLiveAndWritesOneSnapshotRun() {
        Fixture fixture = metricStore();
        MetricSnapshotService metrics = fixture.metrics();
        StatusSnapshotService service = serviceWith(metrics);

        StatusSnapshotService.Snapshot snapshot = service.snapshot();

        assertThat(snapshot.persisted()).isTrue();
        assertThat(snapshot.stale()).isFalse();
        assertThat(metrics.latest(MetricSnapshotService.SOURCE_KB,
                MetricSnapshotService.SCOPE_INSTANCE))
                .extracting(MetricSnapshot::metric)
                .contains(StatusSnapshotService.METRIC_STATUS,
                        StatusSnapshotService.METRIC_DOCUMENTS,
                        StatusSnapshotService.METRIC_ONLINE_METRICS);
        verify(runtimeStatus, times(1)).status(false);
        verify(stats, times(1)).stats(any());
    }

    @Test
    void servesThePersistedSnapshotWithoutTouchingDerbyAgain() {
        when(stats.stats(any())).thenReturn(richStats());
        MetricSnapshotService metrics = metricStore().metrics();
        StatusSnapshotService first = serviceWith(metrics);
        StatusSnapshotService.Snapshot live = first.snapshot();

        RuntimeStatusService unusedRuntime = mock(RuntimeStatusService.class);
        StatsService unusedStats = mock(StatsService.class);
        StatusSnapshotService second = new StatusSnapshotService(unusedRuntime, unusedStats,
                60_000L, metrics, 120_000L, 30_000L);
        StatusSnapshotService.Snapshot persisted = second.snapshot();

        assertThat(persisted.persisted()).isTrue();
        assertThat(persisted.stale()).isFalse();
        assertThat(persisted.capturedAt()).isEqualTo(live.capturedAt());
        assertThat(persisted.status().status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(persisted.status().reasons()).isEmpty();
        assertThat(persisted.stats().documents()).isEqualTo(12);
        assertThat(persisted.stats().onlineMetrics().queries()).isEqualTo(3);
        assertThat(persisted.stats().sources()).singleElement()
                .satisfies(source -> assertThat(source.name()).isEqualTo("docs"));
        verifyNoInteractions(unusedRuntime, unusedStats);
    }

    @Test
    void stalePersistedSnapshotIsServedWithAFlagUntilTheRefreshWindow() {
        Fixture fixture = metricStore();
        MetricSnapshotService metrics = fixture.metrics();
        serviceWith(metrics).snapshot();
        setCapturedAt(fixture.dataSource(), Instant.now().minusSeconds(60));

        RuntimeStatusService unusedRuntime = mock(RuntimeStatusService.class);
        StatsService unusedStats = mock(StatsService.class);
        StatusSnapshotService service = new StatusSnapshotService(unusedRuntime, unusedStats,
                60_000L, metrics, 600_000L, 30_000L);

        StatusSnapshotService.Snapshot snapshot = service.snapshot();

        assertThat(snapshot.persisted()).isTrue();
        assertThat(snapshot.stale()).isTrue();
        verifyNoInteractions(unusedRuntime, unusedStats);
    }

    @Test
    void tooOldPersistedSnapshotFallsBackToLiveAndIsReplaced() {
        Fixture fixture = metricStore();
        MetricSnapshotService metrics = fixture.metrics();
        serviceWith(metrics).snapshot();
        setCapturedAt(fixture.dataSource(), Instant.now().minusSeconds(700));

        RuntimeStatusService freshRuntime = mock(RuntimeStatusService.class);
        StatsService freshStats = mock(StatsService.class);
        when(freshRuntime.status(false)).thenReturn(status);
        when(freshStats.stats(any())).thenReturn(kbStats);
        StatusSnapshotService service = new StatusSnapshotService(freshRuntime, freshStats,
                60_000L, metrics, 600_000L, 30_000L);

        StatusSnapshotService.Snapshot snapshot = service.snapshot();

        assertThat(snapshot.persisted()).isTrue();
        assertThat(snapshot.capturedAt()).isAfter(Instant.now().minusSeconds(5));
        verify(freshRuntime, times(1)).status(false);
        verify(freshStats, times(1)).stats(any());
    }

    @Test
    void readFailureFallsBackToLiveAndWritesAgain() {
        MetricSnapshotService metrics = mock(MetricSnapshotService.class);
        when(metrics.latest(MetricSnapshotService.SOURCE_KB,
                MetricSnapshotService.SCOPE_INSTANCE))
                .thenThrow(new IllegalStateException("snapshot table unavailable"));
        StatusSnapshotService service = serviceWith(metrics);

        StatusSnapshotService.Snapshot snapshot = service.snapshot();

        assertThat(snapshot.persisted()).isTrue();
        verify(runtimeStatus, times(1)).status(false);
        verify(metrics, times(1)).write(any());
    }

    @Test
    void writeFailureStillServesTheLiveSnapshot() {
        MetricSnapshotService metrics = mock(MetricSnapshotService.class);
        when(metrics.latest(MetricSnapshotService.SOURCE_KB,
                MetricSnapshotService.SCOPE_INSTANCE))
                .thenReturn(List.of());
        doThrow(new IllegalStateException("disk full")).when(metrics).write(any());
        StatusSnapshotService service = serviceWith(metrics);

        StatusSnapshotService.Snapshot snapshot = service.snapshot();

        assertThat(snapshot.persisted()).isFalse();
        assertThat(snapshot.status().status()).isEqualTo(RuntimeStatus.Status.READY);
        verify(metrics, times(1)).write(any());
    }

    private StatusSnapshotService serviceWith(MetricSnapshotService metrics) {
        return new StatusSnapshotService(runtimeStatus, stats, 60_000L, metrics,
                120_000L, 30_000L);
    }

    private static Fixture metricStore() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-status-snapshot-" + System.nanoTime()
                + ";create=true");
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        MetricSnapshotService metrics = new MetricSnapshotService(
                new JdbcMetricSnapshotRepository(JdbcClient.create(dataSource)));
        return new Fixture(metrics, dataSource);
    }

    private record Fixture(MetricSnapshotService metrics, DataSource dataSource) {
    }

    private static KbStats richStats() {
        Instant indexedAt = Instant.parse("2026-10-25T09:59:00Z");
        return new KbStats(12, 34, 34, 8, 7, indexedAt,
                Instant.parse("2026-10-25T10:00:00Z"), 41, 34, "multilingual-e5-small", true,
                List.of(new SourceSummary(1, SourceKind.PUBLIC_WEB, "docs",
                        "https://example.test/docs", "TEST", true,
                        Instant.parse("2026-10-25T09:00:00Z"), 12, List.of("v1"))),
                1, 2, 33, 0.9706,
                new OnlineMetrics(3, 1, 0.3333, 2, 1, 0.5, 10, 20,
                        List.of(new ProductMetrics("db2", 3, 1, 0.3333, 2, 1, 0.5, 10, 20))));
    }

    private static void setCapturedAt(DataSource dataSource, Instant capturedAt) {
        // The repository has no update path; the test ages the rows directly.
        try (Connection connection = dataSource.getConnection();
                PreparedStatement update = connection.prepareStatement(
                        "UPDATE metric_snapshot SET captured_at = ?")) {
            update.setTimestamp(1, Timestamp.from(capturedAt));
            update.executeUpdate();
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
