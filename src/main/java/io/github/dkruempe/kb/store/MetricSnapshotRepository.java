package io.github.dkruempe.kb.store;

import java.time.Instant;
import java.util.List;

/**
 * Persistence boundary for {@link MetricSnapshot}. Writers either append a
 * complete run ({@link #saveAll}) or read the newest run for a source/scope
 * ({@link #latest}); there is intentionally no update-in-place.
 */
public interface MetricSnapshotRepository {

    /** Inserts every row; callers should treat the list as one snapshot run. */
    void saveAll(List<MetricSnapshot> snapshots);

    /**
     * Returns all metrics of the newest {@code captured_at} for the given
     * {@code source}/{@code scope}, ordered by id. Empty when nothing exists.
     */
    List<MetricSnapshot> latest(String source, String scope);

    /** Deletes rows captured before {@code cutoff}; returns the deleted count. */
    int deleteOlderThan(Instant cutoff);
}
