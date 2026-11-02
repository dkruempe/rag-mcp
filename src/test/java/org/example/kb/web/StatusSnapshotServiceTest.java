package org.example.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.config.RuntimeStatusService;
import org.example.kb.search.StatsService;
import org.example.kb.search.StatsService.KbStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
                .containsExactly("Status check failed: derby down");
        assertThat(snapshot.stats()).isSameAs(kbStats);
    }

    @Test
    void statsFailureKeepsTheStatusAndReportsTheError() {
        when(stats.stats(any())).thenThrow(new IllegalStateException("stats offline"));
        StatusSnapshotService service = new StatusSnapshotService(runtimeStatus, stats, 60_000L);

        StatusSnapshotService.Snapshot snapshot = service.snapshot();

        assertThat(snapshot.status().status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(snapshot.stats()).isNull();
        assertThat(snapshot.statsError()).isEqualTo("stats offline");
    }
}
