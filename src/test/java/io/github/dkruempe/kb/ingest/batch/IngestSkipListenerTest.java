package org.example.kb.ingest.batch;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.time.Instant;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.ingest.MalformedDocumentException;
import org.example.kb.ingest.UnchangedDocument;
import org.example.kb.ingest.connector.ConnectorException;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SkippedItemRepository;
import org.junit.jupiter.api.Test;

class IngestSkipListenerTest {

    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SkippedItemRepository skippedItems = mock(SkippedItemRepository.class);
    private final IngestSkipListener listener = new IngestSkipListener(documents, skippedItems);

    private final DocumentRecord document = new DocumentRecord(42L, 7L, "page-42", "uri", "Title",
            "demo", null, "en", "text/html", "TEST", "hash", null, null, null, 1L,
            DocumentStatus.PENDING, Instant.EPOCH, Instant.EPOCH);

    @Test
    void processSkipMarksDocumentFailedAndRecordsReason() {
        listener.onSkipInProcess(document, new MalformedDocumentException("produced no chunks"));

        verify(documents).markFailed(42L, "produced no chunks");
        verify(skippedItems).insert(eq(42L), eq(7L), eq("page-42"),
                eq("produced no chunks"), any());
    }

    @Test
    void writeSkipUsesTheDocumentFromTheOutcome() {
        listener.onSkipInWrite(new UnchangedDocument(document), new ConnectorException("upstream down"));

        verify(documents).markFailed(42L, "upstream down");
        verify(skippedItems).insert(eq(42L), eq(7L), eq("page-42"), eq("upstream down"), any());
    }
}
