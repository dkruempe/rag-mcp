package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.mcp.AdminIngestService.IngestStatus;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;

/**
 * Read-only status view of {@code kb_ingest}: latest execution, explicit ids, summed
 * step counts and safe failures for unknown or missing executions.
 */
class AdminIngestStatusTest {

    private KbProperties properties;
    private Job ingestJob;
    private JobExplorer jobExplorer;
    private AdminIngestService adminIngest;

    @BeforeEach
    void setUp() {
        properties = new KbProperties();
        properties.getAdmin().setEnabled(true);
        ingestJob = mock(Job.class);
        when(ingestJob.getName()).thenReturn("ingestJob");
        jobExplorer = mock(JobExplorer.class);
        adminIngest = new AdminIngestService(mock(JobLauncher.class), ingestJob, jobExplorer,
                mock(JobRepository.class), mock(SourceRepository.class), properties);
    }

    @Test
    void reportsNewestExecutionOfLatestJobInstanceWhenIdIsNull() {
        JobInstance instance = new JobInstance(3L, "ingestJob");
        JobExecution older = execution(5L, parameters("db2", false),
                LocalDateTime.of(2026, 10, 27, 9, 0), LocalDateTime.of(2026, 10, 27, 9, 1),
                4L, 1L, BatchStatus.COMPLETED);
        JobExecution newer = execution(9L, parameters("", true),
                LocalDateTime.of(2026, 10, 27, 10, 0), LocalDateTime.of(2026, 10, 27, 10, 1, 30),
                30L, 7L, BatchStatus.COMPLETED);
        when(jobExplorer.getJobInstances("ingestJob", 0, 1)).thenReturn(List.of(instance));
        when(jobExplorer.getJobExecutions(instance)).thenReturn(List.of(older, newer));

        IngestStatus status = adminIngest.status(null);

        assertThat(status.executionId()).isEqualTo(9L);
        assertThat(status.status()).isEqualTo("COMPLETED");
        assertThat(status.exitCode()).isEqualTo("COMPLETED");
        assertThat(status.source()).isNull();
        assertThat(status.fullRescan()).isTrue();
        assertThat(status.startTime()).isNotNull();
        assertThat(status.endTime()).isNotNull();
        assertThat(status.durationMs()).isEqualTo(90_000L);
        assertThat(status.readCount()).isEqualTo(30L);
        assertThat(status.writeCount()).isEqualTo(7L);
    }

    @Test
    void reportsExecutionByExplicitId() {
        JobExecution execution = execution(42L, parameters("ibm-db2", true),
                LocalDateTime.of(2026, 10, 27, 11, 0), LocalDateTime.of(2026, 10, 27, 11, 2),
                12L, 3L, BatchStatus.FAILED);
        when(jobExplorer.getJobExecution(42L)).thenReturn(execution);

        IngestStatus status = adminIngest.status(42L);

        assertThat(status.executionId()).isEqualTo(42L);
        assertThat(status.status()).isEqualTo("FAILED");
        assertThat(status.source()).isEqualTo("ibm-db2");
        assertThat(status.fullRescan()).isTrue();
        assertThat(status.readCount()).isEqualTo(12L);
        assertThat(status.writeCount()).isEqualTo(3L);
    }

    @Test
    void runningExecutionHasNoEndTimeAndZeroDuration() {
        JobExecution execution = execution(43L, parameters("", false),
                LocalDateTime.of(2026, 10, 27, 11, 0), null, 5L, 0L, BatchStatus.STARTED);
        execution.setExitStatus(ExitStatus.EXECUTING);
        when(jobExplorer.getJobExecution(43L)).thenReturn(execution);

        IngestStatus status = adminIngest.status(43L);

        assertThat(status.status()).isEqualTo("STARTED");
        assertThat(status.exitCode()).isEqualTo("EXECUTING");
        assertThat(status.endTime()).isNull();
        assertThat(status.durationMs()).isZero();
    }

    @Test
    void unknownExecutionIdIsRejected() {
        when(jobExplorer.getJobExecution(404L)).thenReturn(null);

        assertThatThrownBy(() -> adminIngest.status(404L))
                .isInstanceOf(AdminIngestException.class)
                .hasMessage("Unknown execution id: 404");
    }

    @Test
    void missingExecutionIsRejected() {
        when(jobExplorer.getJobInstances("ingestJob", 0, 1)).thenReturn(List.of());

        assertThatThrownBy(() -> adminIngest.status(null))
                .isInstanceOf(AdminIngestException.class)
                .hasMessage("No ingest execution found");
    }

    @Test
    void disabledAdminRejectsStatusWithoutTouchingJobExplorer() {
        properties.getAdmin().setEnabled(false);

        assertThatThrownBy(() -> adminIngest.status(null))
                .isInstanceOf(AdminIngestException.class)
                .hasMessageContaining("admin disabled");
        verifyNoInteractions(jobExplorer);
    }

    private static JobParameters parameters(String source, boolean fullRescan) {
        return new JobParametersBuilder()
                .addLong("run.id", 1L)
                .addString("source", source)
                .addString("fullRescan", Boolean.toString(fullRescan))
                .toJobParameters();
    }

    private static JobExecution execution(long id, JobParameters parameters,
            LocalDateTime start, LocalDateTime end, long readCount, long writeCount,
            BatchStatus status) {
        JobExecution execution = new JobExecution(id, new JobInstance(id, "ingestJob"), parameters);
        execution.setCreateTime(start);
        execution.setStartTime(start);
        if (end != null) {
            execution.setEndTime(end);
        }
        execution.setStatus(status);
        execution.setExitStatus(new ExitStatus(status.name()));
        StepExecution step = new StepExecution("ingestStep", execution);
        step.setReadCount(readCount);
        step.setWriteCount(writeCount);
        execution.addStepExecutions(List.of(step));
        return execution;
    }
}
