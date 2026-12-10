package io.github.dkruempe.kb.web;

import java.util.List;

import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.DocumentSummary;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.search.ProductScope;
import io.github.dkruempe.kb.search.SearchFilterOptions;
import io.github.dkruempe.kb.search.SearchFilterService;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Read-only corpus browser. It reuses the same paged repository query as the
 * {@code kb_documents} MCP tool and exposes only ACTIVE documents; disabled,
 * failed and pending rows stay in the admin Documents page.
 */
@Controller
public class DocumentsPageController {

    static final int PAGE_SIZE = 25;
    static final int MAX_PAGE = 400;

    private final DocumentRepository documents;
    private final SourceRepository sources;
    private final SearchFilterService filters;

    public DocumentsPageController(DocumentRepository documents, SourceRepository sources,
            SearchFilterService filters) {
        this.documents = documents;
        this.sources = sources;
        this.filters = filters;
    }


    @GetMapping(value = "/api/documents", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public DocumentsView documentData(
            @RequestParam(name = "product", required = false) String product,
            @RequestParam(name = "lang", required = false) String lang,
            @RequestParam(name = "source", required = false) String source,
            @RequestParam(name = "page", required = false) String page) {
        String selectedProduct = blankToNull(product);
        String selectedLang = blankToNull(lang);
        String selectedSource = blankToNull(source);
        int requestedPage = parsePage(page);
        List<String> productValues = ProductScope.filterValues(selectedProduct);
        long total;
        List<DocumentSummary> rows;
        try {
            total = documents.countSummaries(selectedSource, productValues, selectedLang,
                    DocumentStatus.ACTIVE);
            int offset = (requestedPage - 1) * PAGE_SIZE;
            rows = total > 0 && offset < total
                    ? documents.findSummaries(selectedSource, productValues, selectedLang,
                            DocumentStatus.ACTIVE, PAGE_SIZE, offset)
                    : List.of();
        } catch (RuntimeException e) {
            throw new IllegalStateException("The document list is unavailable.", e);
        }
        return new DocumentsView(rows, total, requestedPage, PAGE_SIZE, options(),
                sourceOptions(), selectedProduct, selectedLang, selectedSource);
    }

    /** JSON shape consumed by the React document list. */
    public record DocumentsView(List<DocumentSummary> documents, long total, int page,
            int pageSize, SearchFilterOptions options, List<SourceSummary> sources,
            String product, String lang, String source) {
    }

    @GetMapping(value = "/documents", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public String documents(
            @RequestParam(name = "product", required = false) String product,
            @RequestParam(name = "lang", required = false) String lang,
            @RequestParam(name = "source", required = false) String source,
            @RequestParam(name = "page", required = false) String page) {
        String selectedProduct = blankToNull(product);
        String selectedLang = blankToNull(lang);
        String selectedSource = blankToNull(source);
        int requestedPage = parsePage(page);

        List<String> productValues = ProductScope.filterValues(selectedProduct);
        long total;
        List<DocumentSummary> rows;
        try {
            total = documents.countSummaries(selectedSource, productValues, selectedLang,
                    DocumentStatus.ACTIVE);
            int offset = (requestedPage - 1) * PAGE_SIZE;
            rows = total > 0 && offset < total
                    ? documents.findSummaries(selectedSource, productValues, selectedLang,
                            DocumentStatus.ACTIVE, PAGE_SIZE, offset)
                    : List.of();
        } catch (RuntimeException e) {
            return DocumentsPageRenderer.render(selectedProduct, selectedLang, selectedSource,
                    requestedPage, options(), List.of(), 0,
                    List.of(), "The document list is unavailable. See KB_HOME/logs/kb.log "
                            + "for details.");
        }
        return DocumentsPageRenderer.render(selectedProduct, selectedLang, selectedSource,
                requestedPage, options(), sourceOptions(), total, rows, null);
    }

    /**
     * Filter values come from the same cached service as the search page. A
     * database hiccup only loses the extra values, not the page.
     */
    private SearchFilterOptions options() {
        try {
            SearchFilterOptions value = filters == null ? null : filters.options();
            return value == null ? SearchFilterOptions.defaults() : value;
        } catch (RuntimeException e) {
            return SearchFilterOptions.defaults();
        }
    }

    private List<SourceSummary> sourceOptions() {
        try {
            List<SourceSummary> value = sources == null ? null : sources.findAllSummaries();
            return value == null ? List.of() : value;
        } catch (RuntimeException e) {
            return List.of();
        }
    }

    private static int parsePage(String page) {
        if (page == null || page.isBlank()) {
            return 1;
        }
        try {
            return Math.max(1, Math.min(MAX_PAGE, Integer.parseInt(page.strip())));
        } catch (NumberFormatException e) {
            return 1;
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
