package org.example.kb.ingest;

import org.example.kb.domain.DocumentRecord;

public sealed interface IngestOutcome permits UnchangedDocument, ChangedDocument {

    DocumentRecord document();
}
