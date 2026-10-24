package org.example.kb.ingest.connector;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;

public interface SourceConnector {

    SourceKind kind();

    Discovery discover(SourceRecord source);

    RawDocument fetch(SourceRecord source, IngestCandidate candidate);
}
