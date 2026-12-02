package io.github.dkruempe.kb.web;

import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.DocumentService.ChunkFocus;
import io.github.dkruempe.kb.search.DocumentService.DocumentDetail;
import io.github.dkruempe.kb.search.DocumentService.SectionDetail;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Read-only HTML document view. It reuses {@link DocumentService} and returns a
 * plain 404 page when no document exists; no endpoint writes to Derby or Lucene.
 */
@Controller
public class DocumentPageController {

    static final int DEFAULT_MAX_TOKENS = 2000;
    static final int MIN_MAX_TOKENS = 100;
    static final int MAX_MAX_TOKENS = 20000;

    private final DocumentService documentService;
    private final DocumentAssetRepository assets;

    public DocumentPageController(DocumentService documentService) {
        this(documentService, null);
    }

    @Autowired
    public DocumentPageController(DocumentService documentService,
            DocumentAssetRepository assets) {
        this.documentService = documentService;
        this.assets = assets;
    }

    @GetMapping(value = "/document/{docId}", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public ResponseEntity<String> document(
            @PathVariable("docId") String docId,
            @RequestParam(name = "section", required = false) String section,
            @RequestParam(name = "lines", required = false) String lines,
            @RequestParam(name = "chunk", required = false) String chunk,
            @RequestParam(name = "max_tokens", required = false) String maxTokens) {
        Long id = parseId(docId);
        if (id == null) {
            return notFound(docId);
        }
        int budget = parseMaxTokens(maxTokens);

        Optional<DocumentDetail> full = documentService.get(id, null, budget);
        if (full.isEmpty()) {
            return notFound(docId);
        }
        DocumentDetail outline = full.get();

        Long requestedChunk = parseId(chunk);
        ChunkFocus focus = requestedChunk == null
                ? null
                : documentService.getChunkFocus(id, requestedChunk, budget).orElse(null);
        Long selectedChunkId = null;
        Integer selectedSection = null;
        ChunkRecord standaloneChunk = null;

        if (focus != null) {
            selectedChunkId = focus.chunk().id();
            if (focus.section() != null) {
                selectedSection = focus.section().section().ordinal();
            } else {
                standaloneChunk = focus.chunk();
            }
        } else {
            selectedSection = parseSection(section);
            if (selectedSection == null) {
                Optional<int[]> range = parseLines(lines);
                if (range.isPresent()) {
                    int lineStart = range.get()[0];
                    int lineEnd = range.get()[1];
                    focus = documentService.chunkForLines(id, lineStart, lineEnd)
                            .flatMap(legacyChunk -> documentService.getChunkFocus(id,
                                    legacyChunk.id(), budget))
                            .orElse(null);
                    if (focus != null) {
                        selectedChunkId = focus.chunk().id();
                        if (focus.section() != null) {
                            selectedSection = focus.section().section().ordinal();
                        } else {
                            standaloneChunk = focus.chunk();
                        }
                    } else {
                        selectedSection = documentService
                                .sectionForLines(id, lineStart, lineEnd)
                                .orElse(null);
                    }
                }
            }
        }

        List<SectionDetail> bodies;
        if (focus != null && focus.section() != null) {
            bodies = List.of(focus.section());
        } else if (standaloneChunk != null) {
            bodies = List.of();
        } else if (selectedSection == null) {
            bodies = outline.sections();
        } else {
            bodies = documentService.get(id, selectedSection, budget)
                    .map(DocumentDetail::sections)
                    .orElseGet(List::of);
        }
        String html = DocumentPageRenderer.render(outline.document(), outline.sections(), bodies,
                selectedSection, budget, selectedChunkId, standaloneChunk, assets(id));
        return ResponseEntity.ok().contentType(MediaType.TEXT_HTML).body(html);
    }

    /** Figures are optional; a lookup failure must not break the reader page. */
    private List<DocumentAsset> assets(long docId) {
        if (assets == null) {
            return List.of();
        }
        try {
            return assets.findByDocId(docId);
        } catch (RuntimeException e) {
            return List.of();
        }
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

    private static Integer parseSection(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(raw.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Parses {@code L12-L34} / {@code 12-34}; both bounds are inclusive. */
    private static Optional<int[]> parseLines(String raw) {
        if (raw == null || raw.isBlank()) {
            return Optional.empty();
        }
        java.util.regex.Matcher matcher = java.util.regex.Pattern
                .compile("L?(\\d+)-L?(\\d+)")
                .matcher(raw.strip());
        if (!matcher.matches()) {
            return Optional.empty();
        }
        try {
            int start = Integer.parseInt(matcher.group(1));
            int end = Integer.parseInt(matcher.group(2));
            return start > 0 && end >= start ? Optional.of(new int[] {start, end}) : Optional.empty();
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }

    private static int parseMaxTokens(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_MAX_TOKENS;
        }
        try {
            return Math.max(MIN_MAX_TOKENS, Math.min(MAX_MAX_TOKENS, Integer.parseInt(raw.strip())));
        } catch (NumberFormatException e) {
            return DEFAULT_MAX_TOKENS;
        }
    }
}
