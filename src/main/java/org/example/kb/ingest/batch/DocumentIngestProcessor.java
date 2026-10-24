package org.example.kb.ingest.batch;

import java.util.List;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.SourceRecord;
import org.example.kb.domain.norm.NormDoc;
import org.example.kb.ingest.ChangedDocument;
import org.example.kb.ingest.ChunkDraft;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.IngestOutcome;
import org.example.kb.ingest.MalformedDocumentException;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.UnchangedDocument;
import org.example.kb.ingest.chunk.StructureAwareChunker;
import org.example.kb.ingest.connector.ConnectorRegistry;
import org.example.kb.ingest.connector.NotModifiedException;
import org.example.kb.ingest.connector.SourceConnector;
import org.example.kb.ingest.fetch.BlobStore;
import org.example.kb.ingest.parse.DocumentParser;
import org.example.kb.ingest.parse.ParserRegistry;
import org.example.kb.ingest.SourceConfig;
import org.example.kb.ingest.SourceConfigCodec;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SourceRepository;
import org.example.kb.util.Hashes;
import org.springframework.batch.item.ItemProcessor;

/**
 * fetch -> hash comparison -> parse -> chunk. A document whose content hash did
 * not change is reported as unchanged and causes no revision bump, which keeps
 * re-runs idempotent.
 */
public class DocumentIngestProcessor implements ItemProcessor<DocumentRecord, IngestOutcome> {

    private final SourceRepository sources;
    private final DocumentRepository documents;
    private final ConnectorRegistry connectors;
    private final ParserRegistry parsers;
    private final StructureAwareChunker chunker;
    private final BlobStore blobs;
    private final SourceConfigCodec configCodec;
    private boolean fullRescan;

    public DocumentIngestProcessor(SourceRepository sources, DocumentRepository documents,
            ConnectorRegistry connectors, ParserRegistry parsers, StructureAwareChunker chunker,
            BlobStore blobs, SourceConfigCodec configCodec) {
        this.sources = sources;
        this.documents = documents;
        this.connectors = connectors;
        this.parsers = parsers;
        this.chunker = chunker;
        this.blobs = blobs;
        this.configCodec = configCodec;
    }

    public void setFullRescan(boolean fullRescan) {
        this.fullRescan = fullRescan;
    }

    @Override
    public IngestOutcome process(DocumentRecord document) throws Exception {
        SourceRecord source = sources.findById(document.sourceId())
                .orElseThrow(() -> new MalformedDocumentException(
                        "Document " + document.id() + " references missing source " + document.sourceId()));
        SourceConnector connector = connectors.connectorFor(source.kind());
        IngestCandidate candidate = new IngestCandidate(
                document.externalId(),
                document.uri(),
                document.title(),
                document.product(),
                document.productVersion(),
                document.lang(),
                document.mime());

        RawDocument raw;
        try {
            raw = connector.fetch(source, candidate, document);
        } catch (NotModifiedException e) {
            // Server confirmed the cached content is current; no parse or write.
            return new UnchangedDocument(document);
        }
        String contentHash = Hashes.sha256Hex(raw.content());
        if (!fullRescan && contentHash.equals(document.contentHash())) {
            return new UnchangedDocument(document);
        }

        SourceConfig config = configCodec.parse(source.configJson());
        DocumentParser parser = parsers.forDocument(raw, candidate);
        NormDoc normDoc = parser.parse(raw, candidate, config);
        List<ChunkDraft> chunks = chunker.chunk(normDoc);
        if (chunks.isEmpty()) {
            throw new MalformedDocumentException("Document " + document.id() + " produced no chunks");
        }
        String rawPath = blobs.store(raw.content(), contentHash);
        return new ChangedDocument(document, contentHash, raw.mime(), rawPath, raw.etag(),
                raw.lastModified(), normDoc, chunks);
    }
}
