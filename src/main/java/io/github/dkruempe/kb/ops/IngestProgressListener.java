package io.github.dkruempe.kb.ops;

import io.github.dkruempe.kb.progress.IngestProgressTracker;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;

/**
 * Publishes the lifecycle of an {@code ingestJob} to the progress tracker. The
 * detailed totals are filled in by discovery, the ingest step and the index
 * catch-up; this listener only marks the run as started, completed or failed.
 */
public class IngestProgressListener implements JobExecutionListener {

    private final IngestProgressTracker tracker;

    public IngestProgressListener(IngestProgressTracker tracker) {
        this.tracker = tracker;
    }

    @Override
    public void beforeJob(JobExecution jobExecution) {
        String source = jobExecution.getJobParameters().getString("source");
        String fullRescan = jobExecution.getJobParameters().getString("fullRescan");
        tracker.begin(
                jobExecution.getId(),
                source == null || source.isBlank() ? null : source,
                Boolean.parseBoolean(fullRescan),
                IngestProgressTracker.Phase.DISCOVER,
                "documents",
                0,
                "Discovering sources");
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        if (jobExecution.getStatus() != null && jobExecution.getStatus().isUnsuccessful()) {
            tracker.fail("Ingest failed: " + jobExecution.getStatus());
        } else {
            tracker.complete("Ingest completed");
        }
    }
}
