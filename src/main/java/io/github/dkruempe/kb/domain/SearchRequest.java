package io.github.dkruempe.kb.domain;

import java.text.Normalizer;
import java.util.Locale;

public record SearchRequest(
        String query,
        int topK,
        String mode,
        String product,
        String lang,
        String licenseTag,
        int maxSnippetTokens,
        int offset,
        String version,
        boolean expand) {

    public static final int MAX_QUERY_LENGTH = 512;
    public static final int MAX_TOP_K = 20;
    /** Deepest offset the API accepts; keeps paging bounded for agent callers. */
    public static final int MAX_OFFSET = 180;
    /** Deepest reachable result window: {@code MAX_OFFSET + MAX_TOP_K}. */
    public static final int MAX_RESULTS = 200;
    public static final int MAX_VERSION_LENGTH = 64;
    /**
     * Fixed ranked head the answerability gate reads independently of the
     * caller's page: feature window and exact-entity window span ten hits.
     */
    public static final int ANSWERABILITY_HEAD = 10;

    /**
     * Compatibility constructor for callers that do not page or filter by
     * product version.
     */
    public SearchRequest(String query, int topK, String mode, String product, String lang,
            String licenseTag, int maxSnippetTokens) {
        this(query, topK, mode, product, lang, licenseTag, maxSnippetTokens, 0, null, true);
    }

    /**
     * Compatibility constructor for callers that predate {@code expand}.
     * Query expansion stays enabled, which is the historical behaviour.
     */
    public SearchRequest(String query, int topK, String mode, String product, String lang,
            String licenseTag, int maxSnippetTokens, int offset, String version) {
        this(query, topK, mode, product, lang, licenseTag, maxSnippetTokens, offset, version, true);
    }

    public SearchRequest {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        query = normalizeQuery(query);
        if (topK < 1) {
            topK = 1;
        }
        if (topK > MAX_TOP_K) {
            topK = MAX_TOP_K;
        }
        if (mode == null || mode.isBlank()) {
            mode = "keyword";
        }
        if (maxSnippetTokens < 40) {
            maxSnippetTokens = 40;
        }
        if (maxSnippetTokens > 2000) {
            maxSnippetTokens = 2000;
        }
        if (licenseTag != null) {
            licenseTag = licenseTag.strip().toUpperCase(Locale.ROOT);
            if (licenseTag.isEmpty()) {
                licenseTag = null;
            }
        }
        offset = Math.max(0, Math.min(offset, MAX_OFFSET));
        if (version != null) {
            version = version.strip();
            if (version.isEmpty()) {
                version = null;
            } else if (version.length() > MAX_VERSION_LENGTH) {
                version = version.substring(0, MAX_VERSION_LENGTH);
            }
        }
    }

    /**
     * Number of ranked candidates the index must produce so that the requested
     * page can be sliced out of them. Never exceeds {@link #MAX_RESULTS}.
     */
    public int retrievalSize() {
        return Math.min(MAX_RESULTS, offset + topK);
    }

    /**
     * Retrieval window for a request that feeds the answerability gate: the
     * requested page plus enough of the ranked head to cover the fixed
     * {@value #ANSWERABILITY_HEAD}-hit gate window. The verdict therefore does
     * not depend on {@code top_k} or a shallow {@code offset}; paging still
     * slices the requested page from this wider outcome.
     */
    public int retrievalHeadSize() {
        return Math.min(MAX_RESULTS, Math.max(retrievalSize(), ANSWERABILITY_HEAD));
    }

    /**
     * Copy of this request whose retrieval window reaches
     * {@link #retrievalHeadSize()} while preserving query, page offset and all
     * filters. Returned unchanged when the page window is already wide enough.
     */
    public SearchRequest withAnswerabilityHead() {
        int head = retrievalHeadSize();
        if (head == retrievalSize()) {
            return this;
        }
        return new SearchRequest(query, head - offset, mode, product, lang, licenseTag,
                maxSnippetTokens, offset, version, expand);
    }

    /**
     * NFKC folds compatibility characters (ligatures, full-width forms) so that
     * the glossary, identifier extraction and Lucene all see the same query.
     */
    private static String normalizeQuery(String query) {
        String normalized = Normalizer.normalize(query, Normalizer.Form.NFKC).strip();
        if (normalized.isEmpty()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        if (normalized.length() > MAX_QUERY_LENGTH) {
            int end = MAX_QUERY_LENGTH;
            if (Character.isHighSurrogate(normalized.charAt(end - 1))) {
                end--;
            }
            normalized = normalized.substring(0, end);
        }
        return normalized;
    }
}
