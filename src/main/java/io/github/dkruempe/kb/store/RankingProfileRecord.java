package io.github.dkruempe.kb.store;

import java.time.Instant;

/**
 * One persisted per-product ranking profile. {@code profileJson} is the sparse
 * override payload; a missing field inherits the YAML/global default.
 */
public record RankingProfileRecord(
        String product,
        String profileJson,
        long rev,
        Instant updatedAt,
        String updatedBy) {
}
