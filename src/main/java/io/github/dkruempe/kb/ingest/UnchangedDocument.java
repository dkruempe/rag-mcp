package io.github.dkruempe.kb.ingest;

import io.github.dkruempe.kb.domain.DocumentRecord;

public record UnchangedDocument(DocumentRecord document) implements IngestOutcome {
}
