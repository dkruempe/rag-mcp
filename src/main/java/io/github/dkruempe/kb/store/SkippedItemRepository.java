package io.github.dkruempe.kb.store;

import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.domain.SkippedItem;

public interface SkippedItemRepository {

    void insert(long docId, Long sourceId, String externalId, String reason, Instant failedAt);

    /**
     * Marks unresolved skipped items as resolved and counts one retry attempt.
     * {@code sourceId == null} means all sources.
     */
    int markResolved(Long sourceId);

    /** Unresolved items, newest first; {@code sourceId == null} means all sources. */
    List<SkippedItem> findUnresolved(Long sourceId);

    long countUnresolved();
}
