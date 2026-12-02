package io.github.dkruempe.kb.domain;

public enum DocumentStatus {
    /** Discovered, waiting for fetch/parse/chunk. */
    PENDING,
    /** Fully ingested, chunks visible to the indexer. */
    ACTIVE,
    /** Removed upstream; the next index run deletes it from Lucene. */
    DELETED,
    /** Switched off in the admin UI; stays in Derby but is absent from Lucene. */
    DISABLED,
    /** Ingestion failed permanently (skipped item). */
    FAILED
}
