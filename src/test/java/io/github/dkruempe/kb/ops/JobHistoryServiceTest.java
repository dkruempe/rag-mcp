package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

import io.github.dkruempe.kb.admin.AdminJob;
import io.github.dkruempe.kb.admin.AdminJobRepository;
import io.github.dkruempe.kb.admin.AdminJobStatus;
import io.github.dkruempe.kb.admin.AdminJobType;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.beans.factory.ObjectProvider;

class JobHistoryServiceTest {

    private AdminJobRepository adminJobs;
    private ObjectProvider<JobExplorer> explorerProvider;
    private JobHistoryService service;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        adminJobs = mock(AdminJobRepository.class);
        explorerProvider = mock(ObjectProvider.class);
        when(explorerProvider.getIfAvailable()).thenReturn(null);
        service = new JobHistoryService(adminJobs, explorerProvider);
    }

    @Test
    void adminJobsAreMappedWithDurationAndProgress() {
        when(adminJobs.findRecent(anyInt())).thenReturn(List.of(
                admin("a", AdminJobStatus.COMPLETED, AdminJobType.BACKUP,
                        Instant.parse("2026-12-13T10:00:00Z"),
                        Instant.parse("2026-12-13T10:00:01Z"),
                        Instant.parse("2026-12-13T10:00:21Z"), 10, 10, null)));

        JobHistoryService.History history = service.history(10, 0, null, null);

        assertThat(history.items()).hasSize(1);
        JobHistoryService.JobRunView run = history.items().get(0);
        assertThat(run.status()).isEqualTo("completed");
        assertThat(run.type()).isEqualTo("backup");
        assertThat(run.percent()).isEqualTo(100);
        assertThat(run.durationMs()).isEqualTo(20_000L);
    }

    @Test
    void aLinkedBatchExecutionIsNotListedTwice() {
        JobExplorer explorer = mock(JobExplorer.class);
        when(explorerProvider.getIfAvailable()).thenReturn(explorer);
        JobInstance instance = new JobInstance(1L, "ingestJob");
        JobExecution linked = execution(7L, instance, BatchStatus.COMPLETED);
        JobExecution standalone = execution(8L, instance, BatchStatus.FAILED);
        when(explorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of(instance));
        when(explorer.getJobExecutions(instance)).thenReturn(List.of(linked, standalone));
        when(adminJobs.findRecent(anyInt())).thenReturn(List.of(
                admin("a", AdminJobStatus.COMPLETED, AdminJobType.INGEST,
                        Instant.parse("2026-12-13T10:00:00Z"),
                        Instant.parse("2026-12-13T10:00:01Z"),
                        Instant.parse("2026-12-13T10:00:02Z"), 5, 5, 7L)));

        JobHistoryService.History history = service.history(10, 0, null, null);

        assertThat(history.items()).extracting(JobHistoryService.JobRunView::id)
                .containsExactlyInAnyOrder("a", "batch-8");
        assertThat(history.total()).isEqualTo(2);
    }

    @Test
    void statusAndTypeFiltersApplyAfterMerging() {
        when(adminJobs.findRecent(anyInt())).thenReturn(List.of(
                admin("a", AdminJobStatus.FAILED, AdminJobType.INGEST,
                        Instant.parse("2026-12-13T10:00:00Z"), null, null, 1, 5, null),
                admin("b", AdminJobStatus.COMPLETED, AdminJobType.BACKUP,
                        Instant.parse("2026-12-13T09:00:00Z"), null, null, 1, 1, null)));

        assertThat(service.history(10, 0, "failed", null).items())
                .extracting(JobHistoryService.JobRunView::id).containsExactly("a");
        assertThat(service.history(10, 0, null, "backup").items())
                .extracting(JobHistoryService.JobRunView::id).containsExactly("b");
    }

    @Test
    void paginationIsStableNewestFirst() {
        when(adminJobs.findRecent(anyInt())).thenReturn(List.of(
                admin("old", AdminJobStatus.COMPLETED, AdminJobType.BACKUP,
                        Instant.parse("2026-12-11T10:00:00Z"), null, null, 1, 1, null),
                admin("new", AdminJobStatus.COMPLETED, AdminJobType.BACKUP,
                        Instant.parse("2026-12-13T10:00:00Z"), null, null, 1, 1, null)));

        JobHistoryService.History first = service.history(1, 0, null, null);
        JobHistoryService.History second = service.history(1, 1, null, null);

        assertThat(first.items().get(0).id()).isEqualTo("new");
        assertThat(first.total()).isEqualTo(2);
        assertThat(second.items().get(0).id()).isEqualTo("old");
    }

    @Test
    void offeredTypesCoverEveryAdminJobTypeAndEveryFilterWorks() {
        List<AdminJob> jobs = new ArrayList<>();
        int index = 0;
        for (AdminJobType type : AdminJobType.values()) {
            jobs.add(admin("job-" + index, AdminJobStatus.COMPLETED, type,
                    Instant.parse("2026-12-13T10:00:00Z").minusSeconds(index),
                    null, null, 1, 1, null));
            index++;
        }
        when(adminJobs.findRecent(anyInt())).thenReturn(jobs);

        JobHistoryService.History history = service.history(200, 0, null, null);

        List<String> expected = Arrays.stream(AdminJobType.values())
                .map(type -> type.name().toLowerCase(Locale.ROOT)).toList();
        assertThat(history.types()).containsExactlyElementsOf(expected);
        for (AdminJobType type : AdminJobType.values()) {
            String filter = type.name().toLowerCase(Locale.ROOT);
            assertThat(service.history(200, 0, null, filter).total())
                    .as("filter for %s", filter).isEqualTo(1);
        }
    }

    @Test
    void aStartedBatchExecutionCountsAsRunning() {
        JobExplorer explorer = mock(JobExplorer.class);
        when(explorerProvider.getIfAvailable()).thenReturn(explorer);
        JobInstance instance = new JobInstance(1L, "ingestJob");
        JobExecution started = execution(9L, instance, BatchStatus.STARTED);
        when(explorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of(instance));
        when(explorer.getJobExecutions(instance)).thenReturn(List.of(started));
        when(adminJobs.findRecent(anyInt())).thenReturn(List.of());

        JobHistoryService.History history = service.history(10, 0, null, null);

        assertThat(history.items()).singleElement().satisfies(run -> {
            assertThat(run.status()).isEqualTo("started");
            assertThat(run.running()).isTrue();
        });
        assertThat(history.types()).contains("ingest");
        assertThat(service.history(10, 0, "started", "ingest").total()).isEqualTo(1);
    }

    @Test
    void aRetryLinkIsExposedWhenParamsCarryIt() {
        AdminJob retry = new AdminJob("r", AdminJobType.INGEST, AdminJobStatus.QUEUED,
                "{\"retry_of\":\"original\"}", "queued", "test",
                Instant.parse("2026-12-13T10:00:00Z"), null, null, null,
                0, 0, "documents", 0.0, null, null);
        when(adminJobs.findRecent(anyInt())).thenReturn(List.of(retry));

        assertThat(service.history(10, 0, null, null).items().get(0).retryOf())
                .isEqualTo("original");
    }

    private static AdminJob admin(String id, AdminJobStatus status, AdminJobType type,
            Instant createdAt, Instant startedAt, Instant finishedAt, long processed,
            long total, Long executionId) {
        return new AdminJob(id, type, status, "{}", "message", "test", createdAt, startedAt,
                finishedAt, executionId, processed, total, "documents", 0.0, null, null);
    }

    private static JobExecution execution(long id, JobInstance instance, BatchStatus status) {
        JobExecution execution = new JobExecution(id, instance, new JobParameters());
        execution.setStatus(status);
        execution.setCreateTime(LocalDateTime.parse("2026-12-13T10:00:00"));
        execution.setStartTime(LocalDateTime.parse("2026-12-13T10:00:01"));
        execution.setEndTime(LocalDateTime.parse("2026-12-13T10:00:05"));
        return execution;
    }
}
