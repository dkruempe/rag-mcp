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
    /** The product filter is not one the corpus knows; every other filter will also be empty. */
    public static final String UNKNOWN_PRODUCT = "unknown_product";
    /**
     * The version filter names a version the corpus does not carry for the
     * requested product; no query text can match, so the indexed versions are
     * the actionable next step.
     */
    public static final String UNKNOWN_VERSION = "unknown_version";
    /** The page is empty because the offset is past the last reachable hit. */
    public static final String OFFSET_EXHAUSTED = "offset_exhausted";

    /**
     * Documents are indexed by their own language, so a German question does not
     * need {@code lang=de}; filtering by the query language hides English hits.
     */
    public static final String LANG_FILTER_HINT = "Documents are indexed in en; lang filters "
            + "the document language, not the query language.";
    public static final String OFFSET_EXHAUSTED_HINT = "Offset is past the last hit; start at "
            + "offset 0 or lower the offset.";

    public ZeroHitDiagnosis {
        suggestions = List.copyOf(suggestions);
    }

    /** Diagnosis for a product filter value the corpus does not define. */
    public static ZeroHitDiagnosis unknownProduct(String product, List<String> knownProducts) {
        return new ZeroHitDiagnosis(UNKNOWN_PRODUCT, List.of(
                "Unknown product \"" + product + "\". Known products: "
                        + String.join(", ", knownProducts) + "."));
    }

    /** The only next step for an offset past the last hit. */
    public static List<String> offsetExhaustedSuggestions() {
        return List.of(OFFSET_EXHAUSTED_HINT);
    }

    /**
     * A version filter the corpus does not carry for this product. Listing the
     * versions that exist per product turns the dead end into one retry; the
     * caller decides whether to drop the version, we never retry silently.
     */
    public static ZeroHitDiagnosis unknownVersion(String version, String product,
            List<String> availableVersions) {
        String indexed = availableVersions == null || availableVersions.isEmpty()
                ? "no versions are indexed for this product"
                : "available versions: " + String.join(", ", availableVersions);
        return new ZeroHitDiagnosis(UNKNOWN_VERSION, List.of(
                "Version \"" + version + "\" is not indexed for " + product + "; " + indexed
                        + ". Try without version."));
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
            String detected = suggestedProduct(request.query());
            suggestions.add(detected == null
                    ? "Add a product name such as db2, cics, cobol, zos or spring-boot."
                    : "Add product=" + detected + " to scope the search to the product the "
                            + "question names.");
        }
        if (looksGerman(request.query())) {
            suggestions.add("The indexed manuals are English; query with the English technical "
                    + "term (for example \"placeholder\" instead of \"Platzhalter\").");
        }
        suggestions.add("Shorten the query to the essential terms or use one exact identifier "
                + "such as SQLCODE -803.");
        return List.copyOf(suggestions);
    }

    /**
     * Product the question itself names, so the suggestion can be concrete.
     * Returns null when the wording does not identify one.
     */
    static String suggestedProduct(String query) {
        if (query == null || query.isBlank()) {
            return null;
        }
        String q = query.toLowerCase(Locale.ROOT);
        if (q.contains("spring batch") || q.contains("spring-batch")) {
            return "spring-batch";
        }
        if (q.contains("spring boot") || q.contains("spring-boot") || q.contains("spring.main")) {
            return "spring-boot";
        }
        if (q.contains("cics") || q.contains("commarea") || q.contains("dfh")) {
            return "cics";
        }
        if (q.contains("cobol")) {
            return "cobol";
        }
        if (q.contains("db2")) {
            return "db2";
        }
        if (q.contains("z/os") || q.contains("zos") || q.contains("jcl") || q.contains("racf")) {
            return "zos";
        }
        return null;
    }

    /**
     * German function words. The corpus is English, so a German question can
     * have low lexical overlap with a perfectly correct passage; the hint tells
     * the caller to use the English term instead of doubting the hit.
     */
    static boolean looksGerman(String query) {
        if (query == null) {
            return false;
        }
        String q = " " + query.toLowerCase(Locale.ROOT) + " ";
        for (String token : GERMAN_MARKERS) {
            if (q.contains(" " + token + " ")) {
                return true;
            }
        }
        return false;
    }

    private static final List<String> GERMAN_MARKERS = List.of(
            "der", "die", "das", "und", "oder", "mit", "für", "ich", "wie", "was",
            "warum", "zwischen", "einen", "eine", "einer", "nicht", "wird", "sind");

    private static boolean hasFilter(SearchRequest request) {
        return (request.product() != null && !request.product().isBlank())
                || (request.lang() != null && !request.lang().isBlank())
                || (request.licenseTag() != null && !request.licenseTag().isBlank());
    }
}
