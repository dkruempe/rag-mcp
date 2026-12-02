package io.github.dkruempe.kb.web;

import java.util.Optional;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Page-wise HTML viewer for stored PDF originals.
 *
 * <p>The browser-native PDF viewer has to parse and lay out the complete file.
 * For very large documents that hangs or crashes the tab, so this page shows
 * exactly one page at a time. The default {@code mode=image} uses the PNG
 * endpoint, {@code mode=pdf} keeps the single extracted page as an iframe, and
 * navigation uses {@code ?page=N}. {@code full=1} drops the surrounding site
 * chrome so the viewer can fill the viewport. The full PDF stays available
 * through {@code /document/{id}/pdf} for printing and zooming.</p>
 *
 * <p>The upper bound comes from {@link ChunkRepository#maxPageByDocId(long)},
 * a single aggregate query; this controller never loads the document's chunks.
 * Documents without page metadata fall back to page 1 and unbounded
 * navigation.</p>
 */
@Controller
public class DocumentPdfViewerController {

    static final int DEFAULT_PAGE = 1;

    private final DocumentRepository documents;
    private final ChunkRepository chunks;

    public DocumentPdfViewerController(DocumentRepository documents, ChunkRepository chunks) {
        this.documents = documents;
        this.chunks = chunks;
    }

    @GetMapping(value = "/document/{docId}/pdf/view", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public ResponseEntity<String> view(
            @PathVariable("docId") String docId,
            @RequestParam(name = "page", required = false) String page,
            @RequestParam(name = "mode", required = false) String mode,
            @RequestParam(name = "full", required = false) String full) {
        Long id = parseId(docId);
        if (id == null) {
            return notFound(docId);
        }
        Optional<DocumentRecord> found = documents.findById(id);
        if (found.isEmpty() || !DocumentPageRenderer.hasOriginalPdf(found.get())) {
            return notFound(docId);
        }
        DocumentRecord document = found.get();

        Integer maxPage = chunks.maxPageByDocId(id);
        Integer pageCount = maxPage == null || maxPage < 1 ? null : maxPage;

        Integer requested = parsePage(page);
        if (requested == null) {
            return notFound(docId);
        }
        int current = requested;
        if (pageCount != null && current > pageCount) {
            current = pageCount;
        }
        return ResponseEntity.ok()
                .contentType(MediaType.TEXT_HTML)
                .body(DocumentPdfViewerRenderer.render(document, current, pageCount,
                        mode, isFull(full)));
    }

    private static ResponseEntity<String> notFound(String docId) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.TEXT_HTML)
                .body(DocumentPageRenderer.renderNotFound(docId));
    }

    private static Long parseId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(raw.strip());
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * Blank or missing means page 1. A negative, zero or non-numeric value is
     * invalid and becomes a 404 instead of silently showing another page.
     */
    private static Integer parsePage(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_PAGE;
        }
        try {
            int page = Integer.parseInt(raw.strip());
            return page > 0 ? page : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** {@code full=1} or {@code full=true} enables viewport-filling mode. */
    private static boolean isFull(String raw) {
        return raw != null && ("1".equals(raw.strip()) || "true".equalsIgnoreCase(raw.strip()));
    }
}
