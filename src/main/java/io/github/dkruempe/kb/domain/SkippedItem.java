package io.github.dkruempe.kb.domain;

import java.time.Instant;

/** A document that was skipped during ingestion, with the reason kept for review. */
public record SkippedItem(
        long id,
        Long docId,
        Long sourceId,
        String externalId,
        String reason,
        Instant failedAt,
        int retryCount,
        boolean resolved) {
}
