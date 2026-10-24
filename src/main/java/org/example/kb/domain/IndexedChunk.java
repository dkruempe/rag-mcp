package org.example.kb.domain;

/**
 * A chunk in the shape the index needs. {@code chunkHash} is the dedup key for
 * the embedding cache; {@code vector} is null until the embedding service has
 * attached one.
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
        float[] vector) {

    public IndexedChunk withVector(float[] newVector) {
        return new IndexedChunk(chunkId, chunkHash, docId, uri, title, headingPath, body, product,
                productVersion, sourceKind, licenseTag, lang, ordinal, lineStart, lineEnd, newVector);
    }

    public boolean hasVector() {
        return vector != null && vector.length > 0;
    }
}
