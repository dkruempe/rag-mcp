package io.github.dkruempe.kb.ingest;

import java.util.List;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.norm.NormDoc;

public record ChangedDocument(
        DocumentRecord document,
        String contentHash,
        String mime,
        String rawPath,
        String etag,
        String lastModified,
        NormDoc normDoc,
        List<ChunkDraft> chunks,
        List<DocumentAsset> assets) implements IngestOutcome {

    public ChangedDocument {
        chunks = List.copyOf(chunks);
        assets = assets == null ? List.of() : List.copyOf(assets);
    }

    public ChangedDocument(DocumentRecord document, String contentHash, String mime,
            String rawPath, NormDoc normDoc, List<ChunkDraft> chunks) {
        this(document, contentHash, mime, rawPath, null, null, normDoc, chunks, List.of());
    }

    /** Compatibility constructor for callers that do not capture assets. */
    public ChangedDocument(DocumentRecord document, String contentHash, String mime,
            String rawPath, String etag, String lastModified, NormDoc normDoc,
            List<ChunkDraft> chunks) {
        this(document, contentHash, mime, rawPath, etag, lastModified, normDoc, chunks,
                List.of());
    }
}
