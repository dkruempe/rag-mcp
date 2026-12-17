package io.github.dkruempe.kb.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import io.github.dkruempe.kb.search.SearchFilterOptions;
import io.github.dkruempe.kb.search.SearchFilterService;
import io.github.dkruempe.kb.search.SearchService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Read-only HTML search form. It uses the same {@link SearchService} and the same
 * defaults as the MCP {@code kb_search} tool; no endpoint mutates the index.
 */
@Controller
public class SearchPageController {

    private static final Logger log = LoggerFactory.getLogger(SearchPageController.class);

    static final int DEFAULT_TOP_K = 8;
    static final int MAX_TOP_K = 20;
    static final int DEFAULT_SNIPPET_TOKENS = 300;
    private static final String DEFAULT_MODE = "auto";

    private final SearchService searchService;
    private final SearchFilterService filterService;
    private final ChunkRepository chunks;
    private final DocumentAssetRepository assets;

    public SearchPageController(SearchService searchService, SearchFilterService filterService) {
        this(searchService, filterService, null, null);
    }

    public SearchPageController(SearchService searchService, SearchFilterService filterService,
            ChunkRepository chunks) {
        this(searchService, filterService, chunks, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SearchPageController(SearchService searchService, SearchFilterService filterService,
            ChunkRepository chunks, DocumentAssetRepository assets) {
        this.searchService = searchService;
        this.filterService = filterService;
        this.chunks = chunks;
        this.assets = assets;
    }


    @GetMapping(value = "/api/search", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public SearchApiView searchData(
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "mode", required = false) String mode,
            @RequestParam(name = "product", required = false) String product,
            @RequestParam(name = "lang", required = false) String lang,
            @RequestParam(name = "license_tag", required = false) String licenseTag,
            @RequestParam(name = "top_k", required = false) String topK,
            @RequestParam(name = "offset", required = false) String offset) {
        String requestedMode = normalizeMode(mode);
        String requestedProduct = blankToNull(product);
        String requestedLang = blankToNull(lang);
        String requestedLicense = blankToNull(licenseTag);
        int requestedTopK = parseTopK(topK);
        int requestedOffset = parseOffset(offset);
        String query = q == null ? "" : q;
        SearchFilterOptions options = filterOptions();
        if (query.isBlank()) {
            return new SearchApiView(null, options, Map.of(), Map.of());
        }
        SearchResult result = searchService.search(new SearchRequest(query, requestedTopK,
                requestedMode, requestedProduct, requestedLang, requestedLicense,
                DEFAULT_SNIPPET_TOKENS, requestedOffset, null));
        return new SearchApiView(result, options, presentations(result), diagrams(result));
    }

    /** JSON shape consumed by the React search page. */
    public record SearchApiView(SearchResult result, SearchFilterOptions options,
            Map<Long, String> presentations, Map<Long, List<DocumentAsset>> diagrams) {
    }

    @GetMapping(value = "/search", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public String search(
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "mode", required = false) String mode,
            @RequestParam(name = "product", required = false) String product,
            @RequestParam(name = "lang", required = false) String lang,
            @RequestParam(name = "license_tag", required = false) String licenseTag,
            @RequestParam(name = "top_k", required = false) String topK,
            @RequestParam(name = "offset", required = false) String offset) {
        String requestedMode = normalizeMode(mode);
        String requestedProduct = blankToNull(product);
        String requestedLang = blankToNull(lang);
        String requestedLicense = blankToNull(licenseTag);
        int requestedTopK = parseTopK(topK);
        int requestedOffset = parseOffset(offset);
        String query = q == null ? "" : q;
        SearchFilterOptions options = filterOptions();

        if (query.isBlank()) {
            return SearchPageRenderer.render(query, requestedMode, requestedProduct, requestedLang,
                    requestedLicense, requestedTopK, options, null, null);
        }

        SearchResult result = null;
        String error = null;
        try {
            result = searchService.search(new SearchRequest(query, requestedTopK, requestedMode,
                    requestedProduct, requestedLang, requestedLicense, DEFAULT_SNIPPET_TOKENS,
                    requestedOffset, null));
        } catch (RuntimeException e) {
            // Do not echo internal exception text into the public read-only page.
            log.warn("Search page request failed", e);
            error = "Search failed. See KB_HOME/logs/kb.log for details.";
        }
        return SearchPageRenderer.render(query, requestedMode, requestedProduct, requestedLang,
                requestedLicense, requestedTopK, options, result, error, presentations(result),
                diagrams(result));
    }

    /**
     * Presentation HTML is optional. A missing database, old rows or a legacy
     * index simply fall back to the plain snippet.
     */
    private Map<Long, String> presentations(SearchResult result) {
        if (chunks == null || result == null || result.hits() == null || result.hits().isEmpty()) {
            return Map.of();
        }
        try {
            List<Long> ids = result.hits().stream().map(SearchHit::chunkId).toList();
            Map<Long, String> presentations = chunks.findPresentationsByIds(ids);
            return presentations == null ? Map.of() : presentations;
        } catch (RuntimeException e) {
            return Map.of();
        }
    }

    /** Diagram assets grouped by document; old or broken rows simply yield none. */
    private Map<Long, List<DocumentAsset>> diagrams(SearchResult result) {
        if (assets == null || result == null || result.hits() == null || result.hits().isEmpty()) {
            return Map.of();
        }
        Map<Long, List<DocumentAsset>> byDoc = new LinkedHashMap<>();
        for (SearchHit hit : result.hits()) {
            byDoc.computeIfAbsent(hit.docId(), docId -> {
                try {
                    List<DocumentAsset> found = assets.findByDocId(docId);
                    if (found == null || found.isEmpty()) {
                        return List.of();
                    }
                    List<DocumentAsset> diagrams = new ArrayList<>();
                    for (DocumentAsset asset : found) {
                        if (DiagramPresentation.isDiagram(asset.logicalPath())) {
                            diagrams.add(asset);
                        }
                    }
                    return List.copyOf(diagrams);
                } catch (RuntimeException e) {
                    return List.of();
                }
            });
        }
        return byDoc;
    }

    /**
     * Filter options are cosmetic: an unavailable database must not turn the
     * search page into an error page, so the defaults are the fallback.
     */
    private SearchFilterOptions filterOptions() {
        if (filterService == null) {
            return SearchFilterOptions.defaults();
        }
        try {
            SearchFilterOptions options = filterService.options();
            return options == null ? SearchFilterOptions.defaults() : options;
        } catch (RuntimeException e) {
            return SearchFilterOptions.defaults();
        }
    }

    private static String normalizeMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return DEFAULT_MODE;
        }
        String normalized = mode.strip().toLowerCase(Locale.ROOT);
        return switch (normalized) {
            case "auto", "keyword", "hybrid", "vector", "deep" -> normalized;
            default -> DEFAULT_MODE;
        };
    }

    private static int parseTopK(String raw) {
        if (raw == null || raw.isBlank()) {
            return DEFAULT_TOP_K;
        }
        try {
            return Math.max(1, Math.min(MAX_TOP_K, Integer.parseInt(raw.strip())));
        } catch (NumberFormatException e) {
            return DEFAULT_TOP_K;
        }
    }

    /** Paging offset; clamped to the same bounded window as the MCP tool. */
    private static int parseOffset(String raw) {
        if (raw == null || raw.isBlank()) {
            return 0;
        }
        try {
            return Math.max(0, Math.min(SearchRequest.MAX_OFFSET, Integer.parseInt(raw.strip())));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

}
