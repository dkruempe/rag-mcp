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
        String firstChunkHash) {
}
