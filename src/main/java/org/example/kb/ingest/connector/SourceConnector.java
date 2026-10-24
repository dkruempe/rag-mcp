package org.example.kb.ingest.connector;

import java.util.List;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;

public interface SourceConnector {

    SourceKind kind();

    List<IngestCandidate> discover(SourceRecord source);

    RawDocument fetch(SourceRecord source, IngestCandidate candidate);
}
