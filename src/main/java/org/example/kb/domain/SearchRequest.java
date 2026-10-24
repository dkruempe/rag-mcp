package org.example.kb.domain;

import java.text.Normalizer;
import java.util.Locale;

public record SearchRequest(
        String query,
        int topK,
        String mode,
        String product,
        String lang,
        String licenseTag,
        int maxSnippetTokens) {

    public static final int MAX_QUERY_LENGTH = 512;
    public static final int MAX_TOP_K = 20;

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
