package io.github.dkruempe.kb.ingest.batch;

import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.listener.JobExecutionListener;
import org.springframework.batch.core.step.StepExecution;

/**
 * Assembles the ingest digest after the job, including failed or partial runs.
 * The line is stored in the job execution context; only the CLI batch mode
 * prints it, so the stdio/MCP stdout contract stays untouched.
 *
 * <p>Digest assembly must never hide the real job result, therefore any failure
 * while reading step contexts or Derby counts is logged and ignored.
 */
public class IngestDigestListener implements JobExecutionListener {

    public static final String DIGEST_KEY = "ingest.digest";

    private static final Logger log = LoggerFactory.getLogger(IngestDigestListener.class);

    private final DocumentRepository documents;
    private final SkippedItemRepository skippedItems;

    public IngestDigestListener(DocumentRepository documents, SkippedItemRepository skippedItems) {
        this.documents = documents;
        this.skippedItems = skippedItems;
    }

    @Override
    public void afterJob(JobExecution jobExecution) {
        try {
            IngestDigest digest = assemble(jobExecution);
            jobExecution.getExecutionContext().putString(DIGEST_KEY, digest.line());
        } catch (RuntimeException e) {
            log.warn("Could not assemble ingest digest: {}", e.getMessage());
        }
    }

    private IngestDigest assemble(JobExecution jobExecution) {
        StepExecution discover = findStep(jobExecution, "discoverStep");
        StepExecution ingest = findStep(jobExecution, "ingestStep");
        return new IngestDigest(
                count(discover, IngestDigest.CANDIDATES_KEY),
                count(discover, IngestDigest.DELETED_KEY),
                count(ingest, IngestDigest.CHANGED_KEY),
                count(ingest, IngestDigest.UNCHANGED_KEY),
                ingest == null ? 0L : ingest.getSkipCount(),
                skippedItems.countUnresolved(),
                documents.countByStatus(DocumentStatus.ACTIVE),
                documents.countByStatus(DocumentStatus.FAILED),
                documents.countByStatus(DocumentStatus.PENDING),
                documents.countByStatus(DocumentStatus.DELETED));
    }

    private static StepExecution findStep(JobExecution jobExecution, String name) {
        if (jobExecution == null) {
            return null;
        }
        return jobExecution.getStepExecutions().stream()
                .filter(step -> name.equals(step.getStepName()))
                .findFirst()
                .orElse(null);
    }

    private static int count(StepExecution stepExecution, String key) {
        if (stepExecution == null) {
            return 0;
        }
        Object value = stepExecution.getExecutionContext().get(key);
        return value instanceof Number number ? number.intValue() : 0;
    }
}
