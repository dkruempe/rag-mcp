package org.example.kb.web;

import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.store.ChunkRepository;
import org.example.kb.search.SearchFilterOptions;
import org.example.kb.search.SearchFilterService;
import org.example.kb.search.SearchService;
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

    static final int DEFAULT_TOP_K = 8;
    static final int MAX_TOP_K = 20;
    static final int DEFAULT_SNIPPET_TOKENS = 300;
    private static final String DEFAULT_MODE = "hybrid";

    private final SearchService searchService;
    private final SearchFilterService filterService;
    private final ChunkRepository chunks;

    public SearchPageController(SearchService searchService, SearchFilterService filterService) {
        this(searchService, filterService, null);
    }

    @org.springframework.beans.factory.annotation.Autowired
    public SearchPageController(SearchService searchService, SearchFilterService filterService,
            ChunkRepository chunks) {
        this.searchService = searchService;
        this.filterService = filterService;
        this.chunks = chunks;
    }

    @GetMapping(value = "/search", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public String search(
            @RequestParam(name = "q", required = false) String q,
            @RequestParam(name = "mode", required = false) String mode,
            @RequestParam(name = "product", required = false) String product,
            @RequestParam(name = "lang", required = false) String lang,
            @RequestParam(name = "license_tag", required = false) String licenseTag,
            @RequestParam(name = "top_k", required = false) String topK) {
        String requestedMode = normalizeMode(mode);
        String requestedProduct = blankToNull(product);
        String requestedLang = blankToNull(lang);
        String requestedLicense = blankToNull(licenseTag);
        int requestedTopK = parseTopK(topK);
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
                    requestedProduct, requestedLang, requestedLicense, DEFAULT_SNIPPET_TOKENS));
        } catch (RuntimeException e) {
            error = message(e);
        }
        return SearchPageRenderer.render(query, requestedMode, requestedProduct, requestedLang,
                requestedLicense, requestedTopK, options, result, error, presentations(result));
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
            case "keyword", "hybrid", "vector" -> normalized;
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

    private static String blankToNull(String value) {
        if (value == null) {
            return null;
        }
        String stripped = value.strip();
        return stripped.isEmpty() ? null : stripped;
    }

    private static String message(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
