package io.github.dkruempe.kb.ingest.batch;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.step.StepExecution;

class IngestDigestListenerTest {

    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SkippedItemRepository skippedItems = mock(SkippedItemRepository.class);
    private final IngestDigestListener listener = new IngestDigestListener(documents, skippedItems);

    @Test
    void assemblesCountersFromDiscoverAndIngestStepContexts() {
        JobExecution job = jobExecution();
        StepExecution discover = step(job, "discoverStep");
        discover.getExecutionContext().putInt(IngestDigest.CANDIDATES_KEY, 42);
        discover.getExecutionContext().putInt(IngestDigest.DELETED_KEY, 1);
        StepExecution ingest = step(job, "ingestStep");
        ingest.getExecutionContext().putInt(IngestDigest.CHANGED_KEY, 6);
        ingest.getExecutionContext().putInt(IngestDigest.UNCHANGED_KEY, 35);
        ingest.setProcessSkipCount(2L);
        job.addStepExecutions(List.of(discover, ingest));
        stubStatusCounts(112L, 0L, 0L, 1L);
        when(skippedItems.countUnresolved()).thenReturn(3L);

        listener.afterJob(job);

        assertThat(digest(job)).isEqualTo(
                "ingest-digest: candidates=42 deleted=1 changed=6 unchanged=35 failed=2"
                        + " skipped=3 active=112 failed_docs=0 pending=0 deleted_docs=1");
    }

    @Test
    void zeroWorkRunStillProducesAStableLine() {
        JobExecution job = jobExecution();
        stubStatusCounts(0L, 0L, 0L, 0L);
        when(skippedItems.countUnresolved()).thenReturn(0L);

        listener.afterJob(job);

        assertThat(digest(job)).isEqualTo(
                "ingest-digest: candidates=0 deleted=0 changed=0 unchanged=0 failed=0"
                        + " skipped=0 active=0 failed_docs=0 pending=0 deleted_docs=0");
    }

    @Test
    void missingIngestStepLeavesIngestCountersAtZero() {
        JobExecution job = jobExecution();
        StepExecution discover = step(job, "discoverStep");
        discover.getExecutionContext().putInt(IngestDigest.CANDIDATES_KEY, 5);
        discover.getExecutionContext().putInt(IngestDigest.DELETED_KEY, 2);
        job.addStepExecutions(List.of(discover));
        stubStatusCounts(5L, 1L, 1L, 2L);
        when(skippedItems.countUnresolved()).thenReturn(1L);

        listener.afterJob(job);

        assertThat(digest(job)).isEqualTo(
                "ingest-digest: candidates=5 deleted=2 changed=0 unchanged=0 failed=0"
                        + " skipped=1 active=5 failed_docs=1 pending=1 deleted_docs=2");
    }

    @Test
    void failedJobStillGetsTheSameDigestLine() {
        JobExecution job = jobExecution();
        job.setStatus(BatchStatus.FAILED);
        StepExecution discover = step(job, "discoverStep");
        discover.getExecutionContext().putInt(IngestDigest.CANDIDATES_KEY, 4);
        job.addStepExecutions(List.of(discover));
        stubStatusCounts(3L, 1L, 0L, 0L);
        when(skippedItems.countUnresolved()).thenReturn(1L);

        listener.afterJob(job);

        assertThat(digest(job)).isEqualTo(
                "ingest-digest: candidates=4 deleted=0 changed=0 unchanged=0 failed=0"
                        + " skipped=1 active=3 failed_docs=1 pending=0 deleted_docs=0");
    }

    @Test
    void repositoryFailureDoesNotThrowOrHideTheJobResult() {
        JobExecution job = jobExecution();
        job.setStatus(BatchStatus.FAILED);
        when(documents.countByStatus(any(DocumentStatus.class)))
                .thenThrow(new IllegalStateException("Derby unavailable"));

        listener.afterJob(job);

        assertThat(job.getStatus()).isEqualTo(BatchStatus.FAILED);
        assertThat(digest(job)).isNull();
    }

    private static JobExecution jobExecution() {
        return new JobExecution(1L, new JobInstance(1L, "ingestJob"), new JobParameters());
    }

    private static StepExecution step(JobExecution job, String name) {
        return new StepExecution(name, job);
    }

    private static String digest(JobExecution job) {
        Object value = job.getExecutionContext().get(IngestDigestListener.DIGEST_KEY);
        return value instanceof String line ? line : null;
    }

    private void stubStatusCounts(long active, long failed, long pending, long deleted) {
        when(documents.countByStatus(DocumentStatus.ACTIVE)).thenReturn(active);
        when(documents.countByStatus(DocumentStatus.FAILED)).thenReturn(failed);
        when(documents.countByStatus(DocumentStatus.PENDING)).thenReturn(pending);
        when(documents.countByStatus(DocumentStatus.DELETED)).thenReturn(deleted);
    }
}
