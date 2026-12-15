package io.github.dkruempe.kb.store;

import java.util.List;
import java.util.Optional;

/** Persistence for admin-managed per-product ranking profiles (schema v9). */
public interface RankingProfileRepository {

    Optional<RankingProfileRecord> find(String product);

    List<RankingProfileRecord> findAll();

    /**
     * Creates or replaces one profile with optimistic concurrency. {@code
     * expectedRev} 0 means "no row yet"; a mismatch throws
     * {@link RankingProfileConflictException}.
     */
    RankingProfileRecord upsert(String product, String profileJson, long expectedRev,
            String updatedBy);

    /** Deletes the override; returns true when a row existed. */
    boolean delete(String product);
}
