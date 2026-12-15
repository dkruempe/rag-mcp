package io.github.dkruempe.kb.domain;

/**
 * One ACTIVE document inside a duplicate-title group. Carries just enough
 * metadata to decide whether the duplicate is a cross-source copy: the owning
 * source name, the pinned version, the URI and the hash of the first chunk.
 */
public record DuplicateDocument(
        long id,
        String title,
        String source,
        String productVersion,
        String uri,
        long chunkCount,
        String firstChunkHash,
        /** Product value, null when the document has no product metadata. */
        String product,
        /**
         * Hash of the raw document content. Two documents with the same value
         * are byte-identical, which is the only evidence strong enough to
         * recommend a drop.
         */
        String contentHash) {

    /**
     * Compatibility constructor for callers that predate the product and
     * content hash columns; the review plan then can only investigate.
     */
    public DuplicateDocument(long id, String title, String source, String productVersion,
            String uri, long chunkCount, String firstChunkHash) {
        this(id, title, source, productVersion, uri, chunkCount, firstChunkHash, null, null);
    }

    /** Compatibility constructor for callers that predate the content hash. */
    public DuplicateDocument(long id, String title, String source, String productVersion,
            String uri, long chunkCount, String firstChunkHash, String product) {
        this(id, title, source, productVersion, uri, chunkCount, firstChunkHash, product, null);
    }
}
