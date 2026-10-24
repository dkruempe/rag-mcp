package org.example.kb.domain;

/**
 * A chunk in the shape the index needs. {@code chunkHash} is the dedup key for
 * the embedding cache; {@code vector} is null until the embedding service has
 * attached one. {@code headingVector} is the cached embedding of the section
 * heading path and feeds the semantic heading branch of the hybrid search.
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
        float[] headingVector) {

    /** Compatibility constructor for callers that only carry the body vector. */
    public IndexedChunk(long chunkId, String chunkHash, long docId, String uri, String title,
            String headingPath, String body, String product, String productVersion,
            String sourceKind, String licenseTag, String lang, int ordinal, int lineStart,
            int lineEnd, float[] vector) {
        this(chunkId, chunkHash, docId, uri, title, headingPath, body, product, productVersion,
                sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd, vector, null);
    }

    public IndexedChunk withVector(float[] newVector) {
        return new IndexedChunk(chunkId, chunkHash, docId, uri, title, headingPath, body, product,
                productVersion, sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd,
                newVector, headingVector);
    }

    public IndexedChunk withHeadingVector(float[] newHeadingVector) {
        return new IndexedChunk(chunkId, chunkHash, docId, uri, title, headingPath, body, product,
                productVersion, sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd,
                vector, newHeadingVector);
    }

    public boolean hasVector() {
        return vector != null && vector.length > 0;
    }

    public boolean hasHeadingVector() {
        return headingVector != null && headingVector.length > 0;
    }
}
