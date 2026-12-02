package io.github.dkruempe.kb.domain;

/**
 * Read-only listing row for corpus browsing: identity and discovery metadata
 * plus the number of stored chunks and the owning source name. Deliberately
 * carries no document text.
 */
public record DocumentSummary(
        long id,
        String title,
        String uri,
        String product,
        String productVersion,
        String lang,
        DocumentStatus status,
        long chunks,
        String source) {
}
