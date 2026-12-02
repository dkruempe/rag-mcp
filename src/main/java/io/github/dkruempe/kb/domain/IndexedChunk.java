package io.github.dkruempe.kb.domain;

/**
 * A chunk in the shape the index needs. {@code chunkHash} is the dedup key for
 * the embedding cache; {@code vector} is null until the embedding service has
 * attached one. {@code headingVector} is the cached embedding of the section
 * heading path and feeds the semantic heading branch of the hybrid search.
 * {@code pageFrom}/{@code pageTo} are the PDF page range of the containing
 * section and stay null for non-paginated sources. {@code kind} is the chunk
 * shape (prose/code/table/list) and {@code sectionOrdinal} the 0-based ordinal
 * of the owning section; both are stored in the index so a hit can describe
 * itself without a second database lookup.
 */
public record IndexedChunk(
        long chunkId,
        String chunkHash,
        long docId,
        String uri,
        String title,
        String headingPath,
        String body,
        String product,
        String productVersion,
        String sourceKind,
        String licenseTag,
        String lang,
        int ordinal,
        int lineStart,
        int lineEnd,
        float[] vector,
        float[] headingVector,
        Integer pageFrom,
        Integer pageTo,
        ChunkKind kind,
        Integer sectionOrdinal,
        Integer sourceLineStart,
        Integer sourceLineEnd) {

    /** Compatibility constructor for callers that only carry the body vector. */
    public IndexedChunk(long chunkId, String chunkHash, long docId, String uri, String title,
            String headingPath, String body, String product, String productVersion,
            String sourceKind, String licenseTag, String lang, int ordinal, int lineStart,
            int lineEnd, float[] vector) {
        this(chunkId, chunkHash, docId, uri, title, headingPath, body, product, productVersion,
                sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd, vector, null, null, null,
                null, null, null, null);
    }

    /** Compatibility constructor for callers with both vectors but no pages. */
    public IndexedChunk(long chunkId, String chunkHash, long docId, String uri, String title,
            String headingPath, String body, String product, String productVersion,
            String sourceKind, String licenseTag, String lang, int ordinal, int lineStart,
            int lineEnd, float[] vector, float[] headingVector) {
        this(chunkId, chunkHash, docId, uri, title, headingPath, body, product, productVersion,
                sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd, vector, headingVector,
                null, null, null, null, null, null);
    }

    /** Compatibility constructor for callers with pages but no provenance fields. */
    public IndexedChunk(long chunkId, String chunkHash, long docId, String uri, String title,
            String headingPath, String body, String product, String productVersion,
            String sourceKind, String licenseTag, String lang, int ordinal, int lineStart,
            int lineEnd, float[] vector, float[] headingVector, Integer pageFrom,
            Integer pageTo) {
        this(chunkId, chunkHash, docId, uri, title, headingPath, body, product, productVersion,
                sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd, vector, headingVector,
                pageFrom, pageTo, null, null, null, null);
    }

    /** Compatibility constructor for callers with kind/section but no source locators. */
    public IndexedChunk(long chunkId, String chunkHash, long docId, String uri, String title,
            String headingPath, String body, String product, String productVersion,
            String sourceKind, String licenseTag, String lang, int ordinal, int lineStart,
            int lineEnd, float[] vector, float[] headingVector, Integer pageFrom,
            Integer pageTo, ChunkKind kind, Integer sectionOrdinal) {
        this(chunkId, chunkHash, docId, uri, title, headingPath, body, product, productVersion,
                sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd, vector, headingVector,
                pageFrom, pageTo, kind, sectionOrdinal, null, null);
    }

    public IndexedChunk withVector(float[] newVector) {
        return new IndexedChunk(chunkId, chunkHash, docId, uri, title, headingPath, body, product,
                productVersion, sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd,
                newVector, headingVector, pageFrom, pageTo, kind, sectionOrdinal,
                sourceLineStart, sourceLineEnd);
    }

    public IndexedChunk withHeadingVector(float[] newHeadingVector) {
        return new IndexedChunk(chunkId, chunkHash, docId, uri, title, headingPath, body, product,
                productVersion, sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd,
                vector, newHeadingVector, pageFrom, pageTo, kind, sectionOrdinal,
                sourceLineStart, sourceLineEnd);
    }

    public boolean hasVector() {
        return vector != null && vector.length > 0;
    }

    public boolean hasHeadingVector() {
        return headingVector != null && headingVector.length > 0;
    }
}
