package org.example.kb.domain;

public enum DocumentStatus {
    /** Discovered, waiting for fetch/parse/chunk. */
    PENDING,
    /** Fully ingested, chunks visible to the indexer. */
    ACTIVE,
    /** Removed upstream; the next index run deletes it from Lucene. */
    DELETED,
    /** Ingestion failed permanently (skipped item). */
    FAILED
}
