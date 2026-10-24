package org.example.kb.domain;

public record SearchRequest(
        String query,
        int topK,
        String mode,
        String product,
        String lang,
        int maxSnippetTokens) {

    public static final int MAX_QUERY_LENGTH = 512;
    public static final int MAX_TOP_K = 20;

    public SearchRequest {
        if (query == null || query.isBlank()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        query = query.strip();
        if (query.length() > MAX_QUERY_LENGTH) {
            query = query.substring(0, MAX_QUERY_LENGTH);
        }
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
    }
}
