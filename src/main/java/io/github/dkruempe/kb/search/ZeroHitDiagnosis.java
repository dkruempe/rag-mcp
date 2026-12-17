package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;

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
     * Same diagnosis with the corrector's suggestion, when one exists. The
     * correction leads because it is the cheapest possible next attempt.
     */
    public static ZeroHitDiagnosis diagnose(long documentCount, SearchRequest request,
            String correction) {
        if (documentCount <= 0 || correction == null || correction.isBlank()) {
            return diagnose(documentCount, request);
        }
        return new ZeroHitDiagnosis(hasFilter(request) ? FILTER_MISMATCH : QUERY_TOO_SPECIFIC,
                suggestionsFor(request, correction));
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
     * Reason-aware suggestions for a page that has hits but was judged
     * unanswerable. Filter removal is only sensible for a real zero-hit filter
     * mismatch; when the hits already match the product filter and the gate
     * rejects them for coverage or a missing entity, the filter is not the
     * problem. A product mismatch names the concrete products instead of
     * suggesting that every filter be removed.
     */
    public static List<String> suggestionsFor(SearchRequest request, String reason,
            List<SearchHit> hits) {
        List<String> suggestions = new ArrayList<>();
        String productMismatch = productMismatchSuggestion(request, reason, hits);
        if (productMismatch != null) {
            suggestions.add(productMismatch);
        }
        if (request.mode() != null
                && !"keyword".equals(request.mode().strip().toLowerCase(Locale.ROOT))) {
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
        // The filter hint is last and only for the real zero-hit filter case:
        // with in-product hits the filter cannot be the cause.
        if (FILTER_MISMATCH.equals(reason) && hasFilter(request)) {
            suggestions.add("Remove the product, lang or license_tag filter and search again.");
        }
        return List.copyOf(suggestions);
    }

    /**
     * The concrete product mismatch, or null when the reason is not a product
     * mismatch or the involved products cannot be named.
     */
    private static String productMismatchSuggestion(SearchRequest request, String reason,
            List<SearchHit> hits) {
        if (!Answerability.REASON_PRODUCT_MISMATCH.equals(reason)
                || hits == null || hits.isEmpty()) {
            return null;
        }
        return mismatchText(mismatchRequestedProduct(request), hits.get(0).product());
    }

    private static String mismatchRequestedProduct(SearchRequest request) {
        String product = ProductScope.normalize(request.product());
        return product != null ? product : suggestedProduct(request.query());
    }

    private static String mismatchText(String requested, String topProduct) {
        String top = ProductScope.normalize(topProduct);
        if (top == null) {
            return null;
        }
        if (requested == null) {
            return "The top hit belongs to product " + top + "; add the product the question "
                    + "names or remove the product filter.";
        }
        return "The top hit belongs to " + top + ", but the question asks for " + requested
                + "; change the product filter to " + requested + " or remove it.";
    }

    /**
     * Corpus-independent suggestions with a concrete spelling correction first.
     * A null or blank correction keeps the historical list unchanged.
     */
    public static List<String> suggestionsFor(SearchRequest request, String correction) {
        if (correction == null || correction.isBlank()) {
            return suggestionsFor(request);
        }
        List<String> suggestions = new ArrayList<>();
        suggestions.add("Did you mean \"" + correction + "\"?");
        suggestions.addAll(suggestionsFor(request));
        return List.copyOf(suggestions);
    }

    /**
     * Product the question itself names, so the suggestion can be concrete.
     * Returns null when the wording names no product or more than one: an
     * ambiguous question gets no single suggestion.
     */
    static String suggestedProduct(String query) {
        List<String> detected = ProductScope.detectProducts(query);
        return detected.size() == 1 ? detected.get(0) : null;
    }

    /**
     * German detection: function words, German-specific letters and a short
     * list of unambiguous German technical nouns.
     *
     * <p>Function words alone miss noun-only questions such as
     * {@code Datenbank Sperre Zeitüberschreitung}: they contain no article or
     * verb, so the query was classified as English, the German answerability
     * threshold did not apply, and the function-word filter stayed off. An
     * umlaut or {@code ß} is a cheap standalone signal (case-insensitive,
     * anywhere in the query); the noun list covers the remaining plain-ASCII
     * German terms.
     */
    public static boolean looksGerman(String query) {
        if (query == null) {
            return false;
        }
        String lowered = query.toLowerCase(Locale.ROOT);
        for (int i = 0; i < lowered.length(); i++) {
            if (GERMAN_LETTERS.indexOf(lowered.charAt(i)) >= 0) {
                return true;
            }
        }
        String q = " " + lowered + " ";
        for (String token : GERMAN_MARKERS) {
            if (q.contains(" " + token + " ")) {
                return true;
            }
        }
        for (Pattern noun : GERMAN_NOUNS) {
            if (noun.matcher(lowered).find()) {
                return true;
            }
        }
        return false;
    }

    private static final List<String> GERMAN_MARKERS = List.of(
            "der", "die", "das", "und", "oder", "mit", "für", "ich", "wie", "was",
            "warum", "zwischen", "einen", "eine", "einer", "nicht", "wird", "sind");

    /** Letters that only German uses; case-insensitive via the lowered query. */
    private static final String GERMAN_LETTERS = "äöüß";

    /**
     * Unambiguous German technical nouns for noun-only questions, matched as
     * whole words. Deliberately excluding German/English homographs such as
     * {@code index}, {@code host}, {@code job} or {@code batch}: they would
     * classify English questions as German.
     */
    private static final List<Pattern> GERMAN_NOUNS = List.of(
            "datenbank", "sperre", "sperren", "tabelle", "speicher",
            "zeitüberschreitung", "verriegelung", "fehler", "spalte", "zeile",
            "datensatz", "berechtigung", "konfiguration", "verarbeitung",
            "protokollierung", "wiederaufnahme", "neustart")
            .stream()
            .map(noun -> Pattern.compile(
                    "(?<![\\p{L}\\p{N}])" + Pattern.quote(noun) + "(?![\\p{L}\\p{N}])"))
            .toList();

    private static boolean hasFilter(SearchRequest request) {
        return (request.product() != null && !request.product().isBlank())
                || (request.lang() != null && !request.lang().isBlank())
                || (request.licenseTag() != null && !request.licenseTag().isBlank());
    }
}
