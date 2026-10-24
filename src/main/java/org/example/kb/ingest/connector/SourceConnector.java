package org.example.kb.ingest.connector;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;

public interface SourceConnector {

    SourceKind kind();

    Discovery discover(SourceRecord source);

    RawDocument fetch(SourceRecord source, IngestCandidate candidate);

    /**
     * Conditional fetch used by the ingest pipeline. Connectors that support
     * HTTP validators override this and throw {@link NotModifiedException} on
     * 304; the default keeps the unconditional behaviour for file and git
     * sources.
     *
     * @param previous current document state, never {@code null} in the
     *        pipeline; may carry {@code etag} and {@code lastModified}
     */
    default RawDocument fetch(SourceRecord source, IngestCandidate candidate,
            DocumentRecord previous) {
        return fetch(source, candidate);
    }
}
