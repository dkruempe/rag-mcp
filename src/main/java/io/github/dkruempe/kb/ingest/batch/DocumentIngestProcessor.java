package io.github.dkruempe.kb.ingest.batch;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.ChangedDocument;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.IngestOutcome;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.UnchangedDocument;
import io.github.dkruempe.kb.ingest.chunk.StructureAwareChunker;
import io.github.dkruempe.kb.ingest.connector.ConnectorRegistry;
import io.github.dkruempe.kb.ingest.connector.NotModifiedException;
import io.github.dkruempe.kb.ingest.connector.SourceConnector;
import io.github.dkruempe.kb.ingest.diagram.PdfDiagramExtractor;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.parse.DocumentParser;
import io.github.dkruempe.kb.ingest.parse.EmptyDocumentException;
import io.github.dkruempe.kb.ingest.parse.ParserRegistry;
import io.github.dkruempe.kb.ingest.present.AsciiDocPresentationRenderer;
import io.github.dkruempe.kb.ingest.present.PdfChunkPresentationRenderer;
import io.github.dkruempe.kb.ingest.present.PdfImageExtractor;
import io.github.dkruempe.kb.ingest.present.SourceAssetService;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.SourceConfigCodec;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import io.github.dkruempe.kb.util.Hashes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.infrastructure.item.ItemProcessor;

/**
 * fetch -> hash comparison -> parse -> chunk. A document whose content hash did
 * not change is reported as unchanged and causes no revision bump, which keeps
 * re-runs idempotent.
 */
public class DocumentIngestProcessor implements ItemProcessor<DocumentRecord, IngestOutcome> {

    private static final Logger log = LoggerFactory.getLogger(DocumentIngestProcessor.class);

    private final SourceRepository sources;
    private final DocumentRepository documents;
    private final ConnectorRegistry connectors;
    private final ParserRegistry parsers;
    private final StructureAwareChunker chunker;
    private final BlobStore blobs;
    private final SourceConfigCodec configCodec;
    private final SourceAssetService assets;
    private final AsciiDocPresentationRenderer presentation;
    private final PdfImageExtractor pdfImages;
    private final PdfDiagramExtractor pdfDiagrams;
    private boolean fullRescan;

    public DocumentIngestProcessor(SourceRepository sources, DocumentRepository documents,
            ConnectorRegistry connectors, ParserRegistry parsers, StructureAwareChunker chunker,
            BlobStore blobs, SourceConfigCodec configCodec) {
        this(sources, documents, connectors, parsers, chunker, blobs, configCodec, null, null,
                null);
    }

    public DocumentIngestProcessor(SourceRepository sources, DocumentRepository documents,
            ConnectorRegistry connectors, ParserRegistry parsers, StructureAwareChunker chunker,
            BlobStore blobs, SourceConfigCodec configCodec, SourceAssetService assets,
            AsciiDocPresentationRenderer presentation) {
        this(sources, documents, connectors, parsers, chunker, blobs, configCodec, assets,
                presentation, null);
    }

    public DocumentIngestProcessor(SourceRepository sources, DocumentRepository documents,
            ConnectorRegistry connectors, ParserRegistry parsers, StructureAwareChunker chunker,
            BlobStore blobs, SourceConfigCodec configCodec, SourceAssetService assets,
            AsciiDocPresentationRenderer presentation, PdfImageExtractor pdfImages) {
        this(sources, documents, connectors, parsers, chunker, blobs, configCodec, assets,
                presentation, pdfImages, null);
    }

    public DocumentIngestProcessor(SourceRepository sources, DocumentRepository documents,
            ConnectorRegistry connectors, ParserRegistry parsers, StructureAwareChunker chunker,
            BlobStore blobs, SourceConfigCodec configCodec, SourceAssetService assets,
            AsciiDocPresentationRenderer presentation, PdfImageExtractor pdfImages,
            PdfDiagramExtractor pdfDiagrams) {
        this.sources = sources;
        this.documents = documents;
        this.connectors = connectors;
        this.parsers = parsers;
        this.chunker = chunker;
        this.blobs = blobs;
        this.configCodec = configCodec;
        this.assets = assets;
        this.presentation = presentation;
        this.pdfImages = pdfImages;
        this.pdfDiagrams = pdfDiagrams;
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
        NormDoc normDoc;
        try {
            normDoc = parser.parse(raw, candidate, config);
        } catch (EmptyDocumentException e) {
            // Valid stub page (for example front matter plus only Liquid
            // includes). Store the new hash with zero sections/chunks so the
            // writer deletes stale chunks from an earlier version and a later
            // run takes the unchanged fast path instead of re-parsing.
            log.debug("Document {} has no indexable content; clearing its chunks: {}",
                    document.id(), e.getMessage());
            NormDoc emptyDoc = new NormDoc(
                    document.externalId(),
                    document.uri(),
                    document.title(),
                    document.product(),
                    document.productVersion(),
                    document.lang(),
                    null,
                    raw.mime(),
                    List.of());
            String rawPath = blobs.store(raw.content(), contentHash);
            return new ChangedDocument(document, contentHash, raw.mime(), rawPath, raw.etag(),
                    raw.lastModified(), emptyDoc, List.of(), List.of());
        }
        List<ChunkDraft> chunks = chunker.chunk(normDoc);
        if (chunks.isEmpty()) {
            throw new MalformedDocumentException("Document " + document.id() + " produced no chunks");
        }
        String rawPath = blobs.store(raw.content(), contentHash);
        List<DocumentAsset> capturedAssets = List.of();
        if (isAsciiDoc(raw, candidate)) {
            String sourceText = new String(raw.content(), StandardCharsets.UTF_8);
            Map<String, DocumentAsset> assetMap = assets == null
                    ? Map.of()
                    : assets.capture(document.id(), raw, sourceText);
            capturedAssets = List.copyOf(assetMap.values());
            chunks = addPresentation(chunks, sourceText, document.id(), assetMap);
        } else if (isPdf(raw, candidate)) {
            chunks = addPdfPresentation(chunks, normDoc.product(), normDoc.productVersion());
            List<DocumentAsset> pdfAssets = new ArrayList<>(extractPdfImages(document.id(),
                    raw.content()));
            pdfAssets.addAll(extractPdfDiagrams(document.id(), raw.content()));
            capturedAssets = List.copyOf(pdfAssets);
        }
        io.github.dkruempe.kb.domain.DocumentPageInfo pageInfo = isPdf(raw, candidate)
                ? pdfPageInfo(raw.content()) : null;
        return new ChangedDocument(document, contentHash, raw.mime(), rawPath, raw.etag(),
                raw.lastModified(), normDoc, chunks, capturedAssets, pageInfo);
    }

    /**
     * Persisted page structure for a PDF: page count plus resolved bookmarks.
     * The parser already read the same file for text; this second open is
     * small compared to layout extraction and only runs for changed documents.
     * A broken PDF must not fail ingest, so any failure yields null and the
     * API falls back to parsing or the chunk page range.
     */
    private io.github.dkruempe.kb.domain.DocumentPageInfo pdfPageInfo(byte[] content) {
        try (org.apache.pdfbox.pdmodel.PDDocument pdf =
                org.apache.pdfbox.Loader.loadPDF(content)) {
            int pageCount = pdf.getNumberOfPages();
            List<io.github.dkruempe.kb.ingest.parse.PdfOutlineParser.OutlineEntry> entries =
                    io.github.dkruempe.kb.ingest.parse.PdfOutlineParser.readEntries(pdf);
            List<io.github.dkruempe.kb.domain.DocumentOutlineEntry> outline = new ArrayList<>();
            int ordinal = 0;
            for (var entry : entries) {
                outline.add(new io.github.dkruempe.kb.domain.DocumentOutlineEntry(ordinal++,
                        entry.level(), entry.title(), entry.page()));
            }
            return new io.github.dkruempe.kb.domain.DocumentPageInfo(pageCount, outline);
        } catch (Exception e) {
            log.warn("Cannot read page structure for {}: {}", content.length, e.getMessage());
            return null;
        }
    }

    /**
     * Figures are optional presentation data. A broken or unsupported PDF must
     * still ingest as text, so extraction failures only skip the gallery.
     */
    private List<DocumentAsset> extractPdfImages(long docId, byte[] content) {
        if (pdfImages == null) {
            return List.of();
        }
        try {
            return pdfImages.extract(docId, content);
        } catch (Exception e) {
            log.warn("Cannot extract PDF images for document {}: {}", docId, e.getMessage());
            return List.of();
        }
    }

    /**
     * Vector diagrams are optional presentation data as well. Detection or
     * rendering failures only skip the diagram assets and never fail an ingest.
     */
    private List<DocumentAsset> extractPdfDiagrams(long docId, byte[] content) {
        if (pdfDiagrams == null) {
            return List.of();
        }
        try {
            return pdfDiagrams.extract(docId, content);
        } catch (Exception e) {
            log.warn("Cannot extract PDF diagrams for document {}: {}", docId, e.getMessage());
            return List.of();
        }
    }

    private List<ChunkDraft> addPresentation(List<ChunkDraft> chunks, String sourceText, long docId,
            Map<String, DocumentAsset> assetMap) {
        if (presentation == null) {
            return chunks;
        }
        return chunks.stream().map(chunk -> {
            if (chunk.sourceLineStart() == null || chunk.sourceLineEnd() == null) {
                return chunk;
            }
            try {
                String html = presentation.render(sourceText, chunk.sourceLineStart(),
                        chunk.sourceLineEnd(), docId, assetMap);
                return html.isBlank() ? chunk : chunk.withPresentation(chunk.sourceLineStart(),
                        chunk.sourceLineEnd(), html);
            } catch (RuntimeException e) {
                // Presentation is optional; a malformed source window must not
                // turn a successful ingest into a failed document.
                log.warn("Cannot render presentation for document {} chunk {}: {}", docId,
                        chunk.ordinal(), e.getMessage());
                return chunk;
            }
        }).toList();
    }

    /**
     * PDFs have no source-line map, but their chunk kind and text are enough to
     * preserve code indentation, tables and lists in search/reader. The
     * original page remains the home for graphics and vectors.
     */
    private static List<ChunkDraft> addPdfPresentation(List<ChunkDraft> chunks,
            String product, String version) {
        return chunks.stream().map(chunk -> {
            try {
                String html = PdfChunkPresentationRenderer.render(chunk, product, version);
                return html.isBlank() ? chunk : chunk.withPresentation(null, null, html);
            } catch (RuntimeException e) {
                log.warn("Cannot render PDF presentation for chunk {}: {}", chunk.ordinal(),
                        e.getMessage());
                return chunk;
            }
        }).toList();
    }

    private static boolean isAsciiDoc(RawDocument raw, IngestCandidate candidate) {
        String mime = raw.mime() == null ? "" : raw.mime().toLowerCase(Locale.ROOT);
        if (mime.startsWith("text/asciidoc") || mime.startsWith("text/x-asciidoc")) {
            return true;
        }
        String uri = candidate.uri() == null ? "" : candidate.uri().toLowerCase(Locale.ROOT);
        return uri.endsWith(".adoc") || uri.endsWith(".asciidoc") || uri.endsWith(".ad");
    }

    private static boolean isPdf(RawDocument raw, IngestCandidate candidate) {
        String mime = raw.mime() == null ? "" : raw.mime().toLowerCase(Locale.ROOT)
                .split(";", 2)[0].strip();
        if ("application/pdf".equals(mime)) {
            return true;
        }
        String uri = candidate.uri() == null ? "" : candidate.uri().toLowerCase(Locale.ROOT);
        int query = uri.indexOf('?');
        if (query >= 0) {
            uri = uri.substring(0, query);
        }
        int fragment = uri.indexOf('#');
        if (fragment >= 0) {
            uri = uri.substring(0, fragment);
        }
        return uri.endsWith(".pdf");
    }
}
