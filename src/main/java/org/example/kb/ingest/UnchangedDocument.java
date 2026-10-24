package org.example.kb.ingest;

import org.example.kb.domain.DocumentRecord;

public record UnchangedDocument(DocumentRecord document) implements IngestOutcome {
}
