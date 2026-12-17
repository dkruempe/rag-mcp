package io.github.dkruempe.kb.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.fetch.BlobStore.BlobResource;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.DocumentService.ChunkFocus;
import io.github.dkruempe.kb.search.DocumentService.DocumentDetail;
import io.github.dkruempe.kb.search.DocumentService.SectionDetail;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.web.pdf.PdfPageService;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** JSON document reader, source window and PDF metadata for the React app. */
@RestController
public class DocumentApiController {

    private static final int DEFAULT_MAX_TOKENS = 2000;
    private static final int MIN_MAX_TOKENS = 100;
    private static final int MAX_MAX_TOKENS = 20000;
    private static final int DEFAULT_SOURCE_WINDOW = 400;
    private static final int MAX_SOURCE_WINDOW = 2000;
    private static final long MAX_SOURCE_BYTES = 16L * 1024 * 1024;

    private final DocumentService documents;
    private final DocumentRepository documentRepository;
    private final ChunkRepository chunks;
    private final DocumentAssetRepository assets;
    private final BlobStore blobs;
    private final PdfPageService pdfPages;

    public DocumentApiController(DocumentService documents, DocumentRepository documentRepository,
            ChunkRepository chunks, DocumentAssetRepository assets, BlobStore blobs,
            PdfPageService pdfPages) {
        this.documents = documents;
        this.documentRepository = documentRepository;
        this.chunks = chunks;
        this.assets = assets;
        this.blobs = blobs;
        this.pdfPages = pdfPages;
    }

    @GetMapping(value = "/api/documents/{docId}", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public DocumentView document(@PathVariable("docId") long docId,
            @RequestParam(name = "section", required = false) Integer requestedSection,
            @RequestParam(name = "chunk", required = false) Long chunk,
            @RequestParam(name = "lines", required = false) String lines,
            @RequestParam(name = "max_tokens", required = false) Integer maxTokens) {
        int budget = clamp(maxTokens == null ? DEFAULT_MAX_TOKENS : maxTokens,
                MIN_MAX_TOKENS, MAX_MAX_TOKENS);
        Integer section = requestedSection;
        String requestedLines = lines == null || lines.isBlank() ? null : lines.strip();
        String requestedFocus = chunk != null ? "chunk:" + chunk
                : requestedLines != null ? "lines:" + requestedLines : null;
        boolean focusFound = false;
        Optional<DocumentDetail> outline = documents.get(docId, null, budget);
        if (outline.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown document");
        }
        DocumentDetail outlineDetail = outline.get();
        ChunkFocus focus = chunk == null
                ? null
                : documents.getChunkFocus(docId, chunk, budget).orElse(null);
        if (focus != null) {
            focusFound = true;
        }
        if (focus == null && requestedLines != null) {
            Optional<int[]> range = parseLines(requestedLines);
            if (range.isPresent()) {
                focus = documents.chunkForLines(docId, range.get()[0], range.get()[1])
                        .flatMap(found -> documents.getChunkFocus(docId, found.id(), budget))
                        .orElse(null);
                if (focus != null) {
                    focusFound = true;
                } else {
                    Optional<Integer> sectionForLines = documents.sectionForLines(docId,
                            range.get()[0], range.get()[1]);
                    if (sectionForLines.isPresent()) {
                        section = sectionForLines.get();
                        focusFound = true;
                    }
                }
            }
        }
        Integer selectedSection = section;
        Long selectedChunkId = null;
        ChunkRecord standalone = null;
        if (focus != null) {
            selectedChunkId = focus.chunk().id();
            if (focus.section() != null) {
                selectedSection = focus.section().section().ordinal();
            } else {
                standalone = focus.chunk();
            }
        }
        List<SectionDetail> bodies;
        if (focus != null && focus.section() != null) {
            bodies = List.of(focus.section());
        } else if (standalone != null) {
            bodies = List.of();
        } else if (selectedSection == null) {
            bodies = outlineDetail.sections();
        } else {
            bodies = documents.get(docId, selectedSection, budget)
                    .map(DocumentDetail::sections).orElseGet(List::of);
        }
        DocumentRecord document = outlineDetail.document();
        return new DocumentView(document, outlineDetail.sections(), bodies, selectedSection,
                budget, selectedChunkId, standalone, assetsFor(docId), pdfInfo(docId, document),
                new SourceInfo(DocumentPageRenderer.hasOriginalText(document), null),
                focusFound, requestedFocus);
    }

    @GetMapping(value = "/api/documents/{docId}/pdf", produces = MediaType.APPLICATION_JSON_VALUE)
    public PdfInfo pdf(@PathVariable("docId") long docId) {
        DocumentRecord document = documentRepository.findById(docId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Unknown document"));
        return pdfInfo(docId, document);
    }

    /**
     * Bookmarks from the source PDF. Parsed lazily and cached, so documents
     * ingested before the named-destination resolver still expose navigation.
     */
    @GetMapping(value = "/api/documents/{docId}/pdf/outline",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public PdfOutlineView pdfOutline(@PathVariable("docId") long docId) {
        DocumentRecord document = documentRepository.findById(docId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Unknown document"));
        io.github.dkruempe.kb.store.DocumentRepository.PageInfo stored =
                documentRepository.findPageInfo(docId);
        // A document ingested with schema v11 carries its page count and
        // outline, including the explicit "PDF without bookmarks" case
        // (pageCount set, entries empty). Prefer it so the reader never opens a
        // large PDF just to show navigation. Only documents from before the
        // migration (both values NULL/empty) fall back to a live parse.
        if (stored.pageCount() != null || !stored.outline().isEmpty()) {
            return storedOutline(stored);
        }
        if (!DocumentPageRenderer.hasOriginalPdf(document) || pdfPages == null) {
            return storedOutline(stored);
        }
        try {
            PdfPageService.Outline outline = pdfPages.outline(docId);
            if (outline == null) {
                return storedOutline(stored);
            }
            return new PdfOutlineView(true, outline.pageCount(), outline.entries());
        } catch (PdfPageService.PdfPageNotFoundException e) {
            return storedOutline(stored);
        }
    }

    /** Persisted bookmarks in the API shape; unavailable when nothing was stored. */
    private static PdfOutlineView storedOutline(
            io.github.dkruempe.kb.store.DocumentRepository.PageInfo stored) {
        if (stored.outline().isEmpty() && stored.pageCount() == null) {
            return new PdfOutlineView(false, null, List.of());
        }
        return new PdfOutlineView(true, stored.pageCount(), stored.outline().stream()
                .map(entry -> new io.github.dkruempe.kb.ingest.parse.PdfOutlineParser
                        .OutlineEntry(entry.level(), entry.title(),
                                entry.page() == null ? 0 : entry.page()))
                .toList());
    }

    @GetMapping(value = "/api/documents/{docId}/source", produces = MediaType.APPLICATION_JSON_VALUE)
    public SourceView source(@PathVariable("docId") long docId,
            @RequestParam(name = "start", required = false) Integer start,
            @RequestParam(name = "end", required = false) Integer end) {
        DocumentRecord document = documentRepository.findById(docId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND,
                        "Unknown document"));
        if (!DocumentPageRenderer.hasOriginalText(document) || document.rawPath() == null
                || document.rawPath().isBlank()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "No text source");
        }
        Optional<BlobResource> blob = blobs.find(document.rawPath());
        if (blob.isEmpty() || blob.get().size() > MAX_SOURCE_BYTES) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Source unavailable");
        }
        byte[] bytes;
        try {
            bytes = Files.readAllBytes(blob.get().path());
        } catch (IOException e) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Source could not be read");
        }
        List<String> all = lines(bytes);
        int from = clamp(start == null ? 1 : start, 1, Math.max(1, all.size()));
        int to = clamp(end == null ? from + DEFAULT_SOURCE_WINDOW - 1 : end, from,
                Math.max(from, all.size()));
        to = Math.min(to, from + MAX_SOURCE_WINDOW - 1);
        List<String> window = all.subList(from - 1, Math.min(to, all.size()));
        return new SourceView(document, all.size(), from, to, window, to < all.size(),
                "/document/" + docId + "/source/raw");
    }

    private PdfInfo pdfInfo(long docId, DocumentRecord document) {
        boolean available = DocumentPageRenderer.hasOriginalPdf(document);
        // Persisted at ingest; no PDF parse for the common case.
        Integer stored = documentRepository.findPageInfo(docId).pageCount();
        if (stored != null && stored > 0) {
            return new PdfInfo(true, stored);
        }
        Integer actual = available && pdfPages != null ? pdfPages.pageCount(docId) : null;
        if (actual != null && actual > 0) {
            return new PdfInfo(true, actual);
        }
        Integer max = chunks == null ? null : chunks.maxPageByDocId(docId);
        return new PdfInfo(available, max == null || max < 1 ? null : max);
    }

    private List<DocumentAsset> assetsFor(long docId) {
        try {
            return assets == null ? List.of() : assets.findByDocId(docId);
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static List<String> lines(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n")
                .replace('\r', '\n');
        if (text.endsWith("\n")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.isEmpty()) {
            return List.of();
        }
        return List.of(text.split("\n", -1));
    }

    private static Optional<int[]> parseLines(String raw) {
        var matcher = java.util.regex.Pattern.compile("L?(\\d+)-L?(\\d+)").matcher(raw.strip());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        try {
            int start = Integer.parseInt(matcher.group(1));
            int end = Integer.parseInt(matcher.group(2));
            return start > 0 && end >= start ? Optional.of(new int[] {start, end})
                    : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * Reader payload. {@code selectedChunkId} is non-null only when a chunk
     * focus was actually resolved. {@code focusFound} is true when a requested
     * chunk or line range resolved to a chunk or section focus, and false when
     * no focus was requested or the requested focus did not resolve;
     * {@code requestedFocus} keeps the requested token ({@code chunk:<id>} or
     * {@code lines:<raw>}) so the UI can explain a miss.
     */
    public record DocumentView(DocumentRecord document, List<SectionDetail> outline,
            List<SectionDetail> sections, Integer selectedSection, int maxTokens,
            Long selectedChunkId, ChunkRecord standaloneChunk, List<DocumentAsset> assets,
            PdfInfo pdf, SourceInfo source, boolean focusFound, String requestedFocus) {
    }

    public record PdfInfo(boolean available, Integer pageCount) {
    }

    /** Outline of the original PDF; empty when the source has no bookmarks. */
    public record PdfOutlineView(boolean available, Integer pageCount,
            List<io.github.dkruempe.kb.ingest.parse.PdfOutlineParser.OutlineEntry> entries) {
    }

    public record SourceInfo(boolean available, Integer lineCount) {
    }

    public record SourceView(DocumentRecord document, int totalLines, int start, int end,
            List<String> lines, boolean truncated, String rawUrl) {
    }
}
