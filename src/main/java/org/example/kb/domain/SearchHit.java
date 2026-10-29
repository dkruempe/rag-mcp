package org.example.kb.domain;

public record SearchHit(
        long chunkId,
        long docId,
        String title,
        String uri,
        String product,
        String productVersion,
        String sourceKind,
        String licenseTag,
        String lang,
        String headingPath,
        double score,
        String snippet,
        int lineStart,
        int lineEnd,
        Integer pageFrom,
        Integer pageTo,
        /** 1-based rank in the BM25 branch; null when that branch did not return the hit. */
        Integer keywordRank,
        /** 1-based rank in the KNN branch; null when that branch did not return the hit. */
        Integer vectorRank,
        /** Lower-case chunk shape ({@code prose}, {@code code}, {@code table}, {@code list}). */
        String chunkKind,
        /** 0-based ordinal of the owning section; null when the chunk has no section. */
        Integer sectionOrdinal) {

    /**
     * Compatibility constructor for hits that do not carry fusion provenance
     * (keyword-only/vector-only callers and older code).
     */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo, Integer keywordRank, Integer vectorRank) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, pageFrom, pageTo, keywordRank,
                vectorRank, null, null);
    }

    /**
     * Compatibility constructor for hits that do not carry fusion provenance
     * (keyword-only/vector-only callers and older code).
     */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, pageFrom, pageTo, null, null,
                null, null);
    }

    /** Compatibility constructor for hits without page information. */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, null, null, null, null, null, null);
    }

    /** Stable, verifiable citation token: [docId:Lx-Ly]. */
    public String citation() {
        return "[" + docId + ":L" + lineStart + "-L" + lineEnd + "]";
    }

    /** True when at least one page bound is known. */
    public boolean hasPages() {
        return pageFrom != null || pageTo != null;
    }

    /** Display form such as "412-415", "412-" or "-415"; null when unknown. */
    public String pageRange() {
        if (pageFrom != null && pageTo != null) {
            return pageFrom + "-" + pageTo;
        }
        if (pageFrom != null) {
            return pageFrom + "-";
        }
        if (pageTo != null) {
            return "-" + pageTo;
        }
        return null;
    }
}
