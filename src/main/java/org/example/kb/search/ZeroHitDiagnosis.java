package org.example.kb.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.example.kb.domain.SearchRequest;

/**
 * Deterministic explanation for a search that returned no hits. The reason is
 * the most likely cause given the corpus size and the active filters; the
 * suggestions are ordered from the cheapest to the most invasive next step.
 */
public record ZeroHitDiagnosis(String reason, List<String> suggestions) {

    public static final String EMPTY_INDEX = "empty_index";
    public static final String FILTER_MISMATCH = "filter_mismatch";
    public static final String QUERY_TOO_SPECIFIC = "query_too_specific";

    public ZeroHitDiagnosis {
        suggestions = List.copyOf(suggestions);
    }

    public static ZeroHitDiagnosis diagnose(long documentCount, SearchRequest request) {
        if (documentCount <= 0) {
            return new ZeroHitDiagnosis(EMPTY_INDEX, List.of(
                    "Ingest documents before searching (run batch mode for a source)."));
        }
        return new ZeroHitDiagnosis(hasFilter(request) ? FILTER_MISMATCH : QUERY_TOO_SPECIFIC,
                suggestionsFor(request));
    }

    /**
     * The corpus-independent next steps, also usable when hits exist but the
     * relevance gate found no reliable match. No statistics call is needed.
     */
    public static List<String> suggestionsFor(SearchRequest request) {
        List<String> suggestions = new ArrayList<>();
        if (hasFilter(request)) {
            suggestions.add("Remove the product, lang or license_tag filter and search again.");
        }
        if (request.mode() != null && !"keyword".equals(request.mode().strip().toLowerCase(Locale.ROOT))) {
            suggestions.add("Retry with mode=keyword to force exact BM25 matching.");
        }
        if (request.product() == null || request.product().isBlank()) {
            suggestions.add("Add a product name such as db2, cics, cobol, zos or spring-boot.");
        }
        suggestions.add("Shorten the query to the essential terms or use one exact identifier "
                + "such as SQLCODE -803.");
        return List.copyOf(suggestions);
    }

    private static boolean hasFilter(SearchRequest request) {
        return (request.product() != null && !request.product().isBlank())
                || (request.lang() != null && !request.lang().isBlank())
                || (request.licenseTag() != null && !request.licenseTag().isBlank());
    }
}
