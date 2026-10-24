package org.example.kb.ingest;

import java.util.List;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.norm.NormDoc;

public record ChangedDocument(
        DocumentRecord document,
        String contentHash,
        String mime,
        String rawPath,
        String etag,
        String lastModified,
        NormDoc normDoc,
        List<ChunkDraft> chunks) implements IngestOutcome {

    public ChangedDocument {
        chunks = List.copyOf(chunks);
    }

    public ChangedDocument(DocumentRecord document, String contentHash, String mime,
            String rawPath, NormDoc normDoc, List<ChunkDraft> chunks) {
        this(document, contentHash, mime, rawPath, null, null, normDoc, chunks);
    }
}
