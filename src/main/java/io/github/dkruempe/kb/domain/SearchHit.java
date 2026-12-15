package io.github.dkruempe.kb.domain;

import java.util.List;
import java.util.Map;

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
        Integer sectionOrdinal,
        /**
         * Pre-boost fusion value. In hybrid mode this is the RRF score before the
         * heading reranks; for keyword/vector hits it equals {@link #score}. Null
         * only for hits built by callers that predate the field.
         */
        Double rawScore,
        /**
         * Effective multiplier that produced {@link #score}: {@code score / rawScore},
         * 1.0 when no boost was applied.
         */
        double scoreBoost,
        /**
         * 1-based first line in the original source file. Null for non-text
         * sources and for rows indexed before the source-locator migration.
         */
        Integer sourceLineStart,
        /** 1-based last line in the original source file; null when unknown. */
        Integer sourceLineEnd,
        /** 1-based rank in the table-only branch; null when that branch did not run/return it. */
        Integer tableRank,
        /**
         * Multi-query provenance: which query variants returned this chunk and
         * at what rank. Null for the single-query path and for rows built by
         * callers that predate multi-query retrieval.
         */
        VariantProvenance variantProvenance) {

    /**
     * Which query variants found this chunk.
     *
     * @param variants  variant ids in execution order ({@code original},
     *                  {@code identifier}, {@code normalized}, {@code product:cics})
     * @param ranks     1-based rank per variant id
     * @param agreement true when more than one variant found the chunk
     */
    public record VariantProvenance(List<String> variants, Map<String, Integer> ranks,
            boolean agreement) {

        public VariantProvenance {
            variants = variants == null ? List.of() : List.copyOf(variants);
            ranks = ranks == null ? Map.of() : Map.copyOf(ranks);
        }

        /**
         * The variant that ranked the chunk highest; ties keep execution order
         * so the answer is deterministic. Iterating {@link #ranks()} directly
         * would be wrong: an immutable map has no defined iteration order.
         */
        public String matchedVariant() {
            String best = null;
            int bestRank = Integer.MAX_VALUE;
            for (String variant : variants) {
                Integer rank = ranks.get(variant);
                if (rank != null && rank < bestRank) {
                    bestRank = rank;
                    best = variant;
                }
            }
            return best;
        }
    }

    /** Copy with a fused score and multi-query provenance, keeping every other field. */
    public SearchHit withFusion(double fusedScore, VariantProvenance provenance) {
        return new SearchHit(chunkId, docId, title, uri, product, productVersion, sourceKind,
                licenseTag, lang, headingPath, fusedScore, snippet, lineStart, lineEnd, pageFrom,
                pageTo, keywordRank, vectorRank, chunkKind, sectionOrdinal, fusedScore, 1.0,
                sourceLineStart, sourceLineEnd, tableRank, provenance);
    }

    /**
     * Compatibility constructor for the pre-multi-query canonical shape: no
     * variant provenance.
     */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo, Integer keywordRank, Integer vectorRank,
            String chunkKind, Integer sectionOrdinal, Double rawScore, double scoreBoost,
            Integer sourceLineStart, Integer sourceLineEnd, Integer tableRank) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, pageFrom, pageTo, keywordRank,
                vectorRank, chunkKind, sectionOrdinal, rawScore, scoreBoost, sourceLineStart,
                sourceLineEnd, tableRank, null);
    }

    /**
     * Compatibility constructor for the pre-table-branch canonical shape.
     */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo, Integer keywordRank, Integer vectorRank,
            String chunkKind, Integer sectionOrdinal, Double rawScore, double scoreBoost,
            Integer sourceLineStart, Integer sourceLineEnd) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, pageFrom, pageTo, keywordRank,
                vectorRank, chunkKind, sectionOrdinal, rawScore, scoreBoost, sourceLineStart,
                sourceLineEnd, null);
    }

    /**
     * Compatibility constructor for callers that only carry chunk provenance
     * (no raw score/boost): the score stands for both, unboosted.
     */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo, Integer keywordRank, Integer vectorRank,
            String chunkKind, Integer sectionOrdinal) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, pageFrom, pageTo, keywordRank,
                vectorRank, chunkKind, sectionOrdinal, score, 1.0, null, null, null);
    }

    /**
     * Compatibility constructor for hits that do not carry fusion provenance
     * (keyword-only/vector-only callers and older code). The score is its own
     * raw value and carries no boost.
     */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo, Integer keywordRank, Integer vectorRank) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, pageFrom, pageTo, keywordRank,
                vectorRank, null, null, score, 1.0, null, null, null);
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
                null, null, score, 1.0, null, null, null);
    }

    /** Compatibility constructor for hits without page information. */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, null, null, null, null, null, null,
                score, 1.0, null, null, null);
    }

    /** Compatibility constructor without source-line locators. */
    public SearchHit(long chunkId, long docId, String title, String uri, String product,
            String productVersion, String sourceKind, String licenseTag, String lang,
            String headingPath, double score, String snippet, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo, Integer keywordRank, Integer vectorRank,
            String chunkKind, Integer sectionOrdinal, Double rawScore, double scoreBoost) {
        this(chunkId, docId, title, uri, product, productVersion, sourceKind, licenseTag, lang,
                headingPath, score, snippet, lineStart, lineEnd, pageFrom, pageTo, keywordRank,
                vectorRank, chunkKind, sectionOrdinal, rawScore, scoreBoost, null, null, null);
    }

    /** Raw score for display: the pre-boost value, or the final score when unknown. */
    public double effectiveRawScore() {
        return rawScore == null ? score : rawScore;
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
