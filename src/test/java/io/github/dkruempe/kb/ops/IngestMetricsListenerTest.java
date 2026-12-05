package io.github.dkruempe.kb.ops;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.LocalDateTime;

import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;

class IngestMetricsListenerTest {

    private final KbMetrics metrics = mock(KbMetrics.class);
    private final IngestMetricsListener listener = new IngestMetricsListener(metrics);

    @Test
    void recordsCompletedJobDuration() {
        LocalDateTime start = LocalDateTime.parse("2026-10-24T10:00:00");
        JobExecution execution = mock(JobExecution.class);
        when(execution.getStartTime()).thenReturn(start);
        when(execution.getEndTime()).thenReturn(start.plusNanos(250_000_000L));
        when(execution.getStatus()).thenReturn(BatchStatus.COMPLETED);

        listener.afterJob(execution);

        verify(metrics).ingest("completed", 250_000_000L);
    }

    @Test
    void recordsFailedJobDuration() {
        LocalDateTime start = LocalDateTime.parse("2026-10-24T10:00:00");
        JobExecution execution = mock(JobExecution.class);
        when(execution.getStartTime()).thenReturn(start);
        when(execution.getEndTime()).thenReturn(start.plusSeconds(2));
        when(execution.getStatus()).thenReturn(BatchStatus.FAILED);

        listener.afterJob(execution);

        verify(metrics).ingest("failed", 2_000_000_000L);
    }

    @Test
    void ignoresJobWithoutTimestamps() {
        JobExecution execution = mock(JobExecution.class);

        listener.afterJob(execution);

        verifyNoInteractions(metrics);
    }
}
