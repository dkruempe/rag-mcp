package io.github.dkruempe.kb.ingest.batch;

import java.time.Instant;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.ingest.IngestOutcome;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.listener.SkipListener;

/**
 * Makes skips visible: the document leaves PENDING and becomes FAILED, and the
 * reason is kept in {@code skipped_item} for {@code --kb.mode=retry-failed}.
 */
public class IngestSkipListener implements SkipListener<DocumentRecord, IngestOutcome> {

    private static final Logger log = LoggerFactory.getLogger(IngestSkipListener.class);
    private static final int REASON_MAX = 2000;

    private final DocumentRepository documents;
    private final SkippedItemRepository skippedItems;

    public IngestSkipListener(DocumentRepository documents, SkippedItemRepository skippedItems) {
        this.documents = documents;
        this.skippedItems = skippedItems;
    }

    @Override
    public void onSkipInRead(Throwable throwable) {
        log.warn("Skipping unreadable item: {}", reason(throwable));
    }

    @Override
    public void onSkipInProcess(DocumentRecord item, Throwable throwable) {
        record(item, throwable);
    }

    @Override
    public void onSkipInWrite(IngestOutcome item, Throwable throwable) {
        record(item.document(), throwable);
    }

    private void record(DocumentRecord item, Throwable throwable) {
        String reason = reason(throwable);
        log.warn("Skipping document {} ({}): {}", item.id(), item.externalId(), reason);
        documents.markFailed(item.id(), reason);
        skippedItems.insert(item.id(), item.sourceId(), item.externalId(), reason, Instant.now());
    }

    private static String reason(Throwable throwable) {
        if (throwable == null) {
            return "unknown error";
        }
        String message = throwable.getMessage();
        if (message == null || message.isBlank()) {
            message = throwable.getClass().getSimpleName();
        }
        return message.length() <= REASON_MAX ? message : message.substring(0, REASON_MAX);
    }
}
