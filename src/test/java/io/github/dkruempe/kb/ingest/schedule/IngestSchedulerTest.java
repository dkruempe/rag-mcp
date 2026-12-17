package io.github.dkruempe.kb.ingest.schedule;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;

import io.github.dkruempe.kb.admin.AdminJob;
import io.github.dkruempe.kb.admin.AdminJobConflictException;
import io.github.dkruempe.kb.admin.AdminJobService;
import io.github.dkruempe.kb.admin.AdminJobStatus;
import io.github.dkruempe.kb.admin.AdminJobType;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.mcp.AdminIngestService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class IngestSchedulerTest {

    private static final Instant NOW = Instant.parse("2026-11-02T10:15:30Z");
    private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

    private final AdminJobService jobs = mock(AdminJobService.class);
    private final AdminIngestService ingest = mock(AdminIngestService.class);
    private final IngestScheduleState state = new IngestScheduleState();
    private final KbProperties properties = new KbProperties();

    private IngestScheduler scheduler;

    @BeforeEach
    void setUp() {
        scheduler = new IngestScheduler(jobs, ingest, state, properties, CLOCK,
                "0 0 3 * * *", "UTC", Duration.ofMinutes(5), Duration.ofMillis(1));
    }

    @Test
    void disabledByDefaultAndInertWithoutCron() {
        IngestScheduleState disabledState = new IngestScheduleState();
        IngestScheduler disabled = new IngestScheduler(jobs, ingest, disabledState,
                properties, CLOCK, "", "UTC", Duration.ofMinutes(5), Duration.ofMillis(1));

        disabled.scheduledRun();

        IngestScheduleState.Snapshot snapshot = disabledState.snapshot();
        assertThat(snapshot.enabled()).isFalse();
        assertThat(snapshot.cron()).isEmpty();
        assertThat(snapshot.nextRun()).isNull();
        assertThat(snapshot.lastStatus()).isEqualTo(IngestScheduleState.Status.NEVER_RUN);
        verify(jobs, never()).start(any(), anyMap(), anyString());
    }

    @Test
    void runNowSkipsWhenAnotherJobIsActive() {
        when(jobs.isBusy()).thenReturn(true);

        IngestScheduler.RunResult result = scheduler.runNow();

        assertThat(result.status()).isEqualTo(IngestScheduleState.Status.SKIPPED);
        assertThat(result.message()).contains("another admin job");
        IngestScheduleState.Snapshot snapshot = state.snapshot();
        assertThat(snapshot.lastStatus()).isEqualTo(IngestScheduleState.Status.SKIPPED);
        assertThat(snapshot.lastError()).contains("another admin job");
        assertThat(snapshot.lastStartedAt()).isNull();
        assertThat(snapshot.lastFinishedAt()).isNull();
        assertThat(snapshot.nextRun()).isEqualTo(Instant.parse("2026-11-03T03:00:00Z"));
        verify(jobs, never()).start(any(), anyMap(), anyString());
    }

    @Test
    void runNowSkipsWhenDirectIngestExecutionIsActive() {
        when(ingest.isRunning()).thenReturn(true);

        IngestScheduler.RunResult result = scheduler.runNow();

        assertThat(result.status()).isEqualTo(IngestScheduleState.Status.SKIPPED);
        assertThat(state.snapshot().lastError()).contains("another admin job");
        verify(jobs, never()).start(any(), anyMap(), anyString());
    }

    @Test
    @SuppressWarnings("unchecked")
    void runNowUsesSafeEmbeddingSettingsAndRecordsFreshness() {
        AdminJob running = job(AdminJobStatus.RUNNING, "Running");
        AdminJob completed = job(AdminJobStatus.COMPLETED, "Ingest completed");
        when(jobs.start(eq(AdminJobType.INGEST), anyMap(), eq("scheduler"))).thenAnswer(invocation -> {
            assertThat(properties.getEmbedding().getThreads())
                    .isEqualTo(IngestScheduler.SAFE_EMBEDDING_THREADS);
            assertThat(properties.getEmbedding().getBatchSize())
                    .isEqualTo(IngestScheduler.SAFE_EMBEDDING_BATCH_SIZE);
            return running;
        });
        when(jobs.get("job-1")).thenReturn(completed);

        IngestScheduler.RunResult result = scheduler.runNow();

        assertThat(result.status()).isEqualTo(IngestScheduleState.Status.SUCCEEDED);
        IngestScheduleState.Snapshot snapshot = state.snapshot();
        assertThat(snapshot.enabled()).isTrue();
        assertThat(snapshot.cron()).isEqualTo("0 0 3 * * *");
        assertThat(snapshot.lastStatus()).isEqualTo(IngestScheduleState.Status.SUCCEEDED);
        assertThat(snapshot.lastStartedAt()).isEqualTo(NOW);
        assertThat(snapshot.lastFinishedAt()).isEqualTo(NOW);
        assertThat(snapshot.lastExecutionId()).isEqualTo(42L);
        assertThat(snapshot.lastError()).isEmpty();
        assertThat(snapshot.nextRun()).isEqualTo(Instant.parse("2026-11-03T03:00:00Z"));
        // The global config is restored after the run (threads default = AUTO).
        assertThat(properties.getEmbedding().getThreads()).isZero();
        assertThat(properties.getEmbedding().getBatchSize()).isEqualTo(16);

        ArgumentCaptor<Map<String, String>> params = ArgumentCaptor.forClass(Map.class);
        verify(jobs).start(eq(AdminJobType.INGEST), params.capture(), eq("scheduler"));
        assertThat(params.getValue()).containsEntry("fullRescan", "false");
    }

    @Test
    void failureRecordsErrorAndDoesNotThrow() {
        when(jobs.start(eq(AdminJobType.INGEST), anyMap(), eq("scheduler")))
                .thenReturn(job(AdminJobStatus.RUNNING, "Running"));
        when(jobs.get("job-1"))
                .thenReturn(job(AdminJobStatus.FAILED, "Ingest ended with status FAILED"));

        IngestScheduler.RunResult result = scheduler.runNow();

        assertThat(result.status()).isEqualTo(IngestScheduleState.Status.FAILED);
        IngestScheduleState.Snapshot snapshot = state.snapshot();
        assertThat(snapshot.lastStatus()).isEqualTo(IngestScheduleState.Status.FAILED);
        assertThat(snapshot.lastError()).contains("Ingest ended with status FAILED");
        assertThat(snapshot.lastFinishedAt()).isEqualTo(NOW);
        assertThat(snapshot.nextRun()).isEqualTo(Instant.parse("2026-11-03T03:00:00Z"));
    }

    @Test
    void atomicConflictAtStartIsSkippedNotFailed() {
        when(jobs.start(eq(AdminJobType.INGEST), anyMap(), eq("scheduler")))
                .thenThrow(new AdminJobConflictException("Another job is already running: ingest:x"));

        IngestScheduler.RunResult result = scheduler.runNow();

        assertThat(result.status()).isEqualTo(IngestScheduleState.Status.SKIPPED);
        assertThat(result.message()).contains("another admin job");
        IngestScheduleState.Snapshot snapshot = state.snapshot();
        assertThat(snapshot.lastStatus()).isEqualTo(IngestScheduleState.Status.SKIPPED);
        assertThat(snapshot.lastStartedAt()).isNull();
        assertThat(snapshot.lastError()).contains("another admin job");
        assertThat(properties.getEmbedding().getBatchSize()).isEqualTo(16);
    }

    @Test
    void startFailureRecordsErrorAndDoesNotThrow() {
        when(jobs.start(eq(AdminJobType.INGEST), anyMap(), eq("scheduler")))
                .thenThrow(new IllegalStateException("conflict"));

        IngestScheduler.RunResult result = scheduler.runNow();

        assertThat(result.status()).isEqualTo(IngestScheduleState.Status.FAILED);
        assertThat(result.message()).contains("conflict");
        IngestScheduleState.Snapshot snapshot = state.snapshot();
        assertThat(snapshot.lastStatus()).isEqualTo(IngestScheduleState.Status.FAILED);
        assertThat(snapshot.lastError()).contains("conflict");
        assertThat(snapshot.lastStartedAt()).isEqualTo(NOW);
        assertThat(properties.getEmbedding().getBatchSize()).isEqualTo(16);
    }

    @Test
    void timeoutCancelsJobAndRecordsTimedOut() {
        IngestScheduleState timeoutState = new IngestScheduleState();
        IngestScheduler shortRuntime = new IngestScheduler(jobs, ingest, timeoutState,
                properties, CLOCK, "0 0 3 * * *", "UTC", Duration.ofMillis(1),
                Duration.ofMillis(1));
        when(jobs.start(eq(AdminJobType.INGEST), anyMap(), eq("scheduler")))
                .thenReturn(job(AdminJobStatus.RUNNING, "Running"));
        when(jobs.get("job-1")).thenReturn(job(AdminJobStatus.RUNNING, "Running"));

        IngestScheduler.RunResult result = shortRuntime.runNow();

        assertThat(result.status()).isEqualTo(IngestScheduleState.Status.TIMED_OUT);
        verify(jobs).cancel("job-1", "scheduler");
        IngestScheduleState.Snapshot snapshot = timeoutState.snapshot();
        assertThat(snapshot.lastStatus()).isEqualTo(IngestScheduleState.Status.TIMED_OUT);
        assertThat(snapshot.lastError()).contains("runtime limit");
        // A cancelled batch may still be finishing; safe values stay in place.
        assertThat(properties.getEmbedding().getBatchSize())
                .isEqualTo(IngestScheduler.SAFE_EMBEDDING_BATCH_SIZE);
    }

    @Test
    void cronAndZoneDriveNextRun() {
        IngestScheduleState hourlyState = new IngestScheduleState();
        IngestScheduler hourly = new IngestScheduler(jobs, ingest, hourlyState,
                properties, CLOCK, "0 */15 * * * *", "Europe/Berlin", Duration.ofMinutes(5),
                Duration.ofMillis(1));
        when(jobs.start(eq(AdminJobType.INGEST), anyMap(), eq("scheduler")))
                .thenReturn(job(AdminJobStatus.RUNNING, "Running"));
        when(jobs.get("job-1")).thenReturn(job(AdminJobStatus.COMPLETED, "Ingest completed"));

        hourly.runNow();

        // 10:15:30 UTC = 11:15:30 Europe/Berlin; next quarter hour is 11:30 local.
        assertThat(hourlyState.snapshot().nextRun())
                .isEqualTo(Instant.parse("2026-11-02T10:30:00Z"));
    }

    private static AdminJob job(AdminJobStatus status, String message) {
        return new AdminJob("job-1", AdminJobType.INGEST, status,
                "{\"fullRescan\":\"false\"}", message, "scheduler", NOW, NOW,
                status.running() ? null : NOW, 42L, 10L, 20L, "documents", 1.0, 0L, null);
    }
}
