package org.example.kb.domain;

/**
 * A chunk in the shape the index needs. {@code chunkHash} is the dedup key for
 * the embedding cache; {@code vector} is null until the embedding service has
 * attached one. {@code headingVector} is the cached embedding of the section
 * heading path and feeds the semantic heading branch of the hybrid search.
 * {@code pageFrom}/{@code pageTo} are the PDF page range of the containing
 * section and stay null for non-paginated sources.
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
        Integer pageTo) {

    /** Compatibility constructor for callers that only carry the body vector. */
    public IndexedChunk(long chunkId, String chunkHash, long docId, String uri, String title,
            String headingPath, String body, String product, String productVersion,
            String sourceKind, String licenseTag, String lang, int ordinal, int lineStart,
            int lineEnd, float[] vector) {
        this(chunkId, chunkHash, docId, uri, title, headingPath, body, product, productVersion,
                sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd, vector, null, null, null);
    }

    /** Compatibility constructor for callers with both vectors but no pages. */
    public IndexedChunk(long chunkId, String chunkHash, long docId, String uri, String title,
            String headingPath, String body, String product, String productVersion,
            String sourceKind, String licenseTag, String lang, int ordinal, int lineStart,
            int lineEnd, float[] vector, float[] headingVector) {
        this(chunkId, chunkHash, docId, uri, title, headingPath, body, product, productVersion,
                sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd, vector, headingVector,
                null, null);
    }

    public IndexedChunk withVector(float[] newVector) {
        return new IndexedChunk(chunkId, chunkHash, docId, uri, title, headingPath, body, product,
                productVersion, sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd,
                newVector, headingVector, pageFrom, pageTo);
    }

    public IndexedChunk withHeadingVector(float[] newHeadingVector) {
        return new IndexedChunk(chunkId, chunkHash, docId, uri, title, headingPath, body, product,
                productVersion, sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd,
                vector, newHeadingVector, pageFrom, pageTo);
    }

    public boolean hasVector() {
        return vector != null && vector.length > 0;
    }

    public boolean hasHeadingVector() {
        return headingVector != null && headingVector.length > 0;
    }
}
