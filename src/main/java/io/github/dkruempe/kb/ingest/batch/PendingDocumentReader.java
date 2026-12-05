package io.github.dkruempe.kb.ingest.batch;

import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.store.DocumentRepository;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.listener.StepExecutionListener;
import org.springframework.batch.infrastructure.item.ItemReader;

/**
 * Restartable reader. It loads the PENDING ids once per step and re-reads each
 * document by primary key, avoiding an update-while-cursor-open conflict in Derby.
 */
public class PendingDocumentReader implements ItemReader<DocumentRecord>, StepExecutionListener {

    private static final String POSITION_KEY = "ingest.pending.position";

    private final DocumentRepository documents;
    private final IngestProgressTracker progress;
    private List<Long> ids = new ArrayList<>();
    private int position;

    public PendingDocumentReader(DocumentRepository documents) {
        this(documents, null);
    }

    public PendingDocumentReader(DocumentRepository documents, IngestProgressTracker progress) {
        this.documents = documents;
        this.progress = progress;
    }

    @Override
    public void beforeStep(StepExecution stepExecution) {
        ids = documents.findPendingIds();
        Object stored = stepExecution.getExecutionContext().get(POSITION_KEY);
        position = stored instanceof Number number ? number.intValue() : 0;
        if (position > ids.size()) {
            position = 0;
        }
        stepExecution.getExecutionContext().putInt("ingest.pending.total", ids.size());
        if (progress != null) {
            progress.phase(IngestProgressTracker.Phase.INGEST, "documents", ids.size(),
                    "Parsing and chunking documents");
        }
    }

    @Override
    public synchronized DocumentRecord read() {
        while (position < ids.size()) {
            long id = ids.get(position++);
            var document = documents.findById(id);
            if (document.isPresent() && document.get().status() == DocumentStatus.PENDING) {
                return document.get();
            }
        }
        return null;
    }

    @Override
    public ExitStatus afterStep(StepExecution stepExecution) {
        stepExecution.getExecutionContext().putInt(POSITION_KEY, position);
        return ExitStatus.COMPLETED;
    }
}
