package io.github.dkruempe.kb.ingest;

import io.github.dkruempe.kb.domain.DocumentRecord;

public sealed interface IngestOutcome permits UnchangedDocument, ChangedDocument {

    DocumentRecord document();
}
