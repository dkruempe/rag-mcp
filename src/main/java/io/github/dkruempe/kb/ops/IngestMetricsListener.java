package io.github.dkruempe.kb.ops;

import java.time.Duration;
import java.time.LocalDateTime;

import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;

/**
 * Records the total duration of an ingest job once, independent of whether it was
 * launched by {@code --kb.mode=batch} or by a test/integration launcher.
 */
public class IngestMetricsListener implements JobExecutionListener {

    private final KbMetrics metrics;

    public IngestMetricsListener(KbMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        LocalDateTime start = jobExecution.getStartTime();
        LocalDateTime end = jobExecution.getEndTime();
        if (start == null || end == null) {
            return;
        }
        String outcome = jobExecution.getStatus().isUnsuccessful() ? "failed" : "completed";
        metrics.ingest(outcome, Duration.between(start, end).toNanos());
    }
}
