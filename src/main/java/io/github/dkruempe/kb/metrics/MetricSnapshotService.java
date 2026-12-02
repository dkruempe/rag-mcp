package io.github.dkruempe.kb.metrics;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import io.github.dkruempe.kb.store.MetricSnapshot;
import io.github.dkruempe.kb.store.MetricSnapshotRepository;
import org.springframework.stereotype.Service;

/**
 * Small write/read facade around {@link MetricSnapshotRepository}. Adapters for
 * future sources (junit, homeassistant, ingest, index) only need {@link #write}
 * and {@link #latest}; they never change the schema.
 *
 * <p>All rows of one run must share the same {@code capturedAt}, {@code source}
 * and {@code scope} so that {@link #latest} can return exactly one run.</p>
 */
@Service
public class MetricSnapshotService {

    /** Runtime/stats snapshot written by the overview pages. */
    public static final String SOURCE_KB = "kb";
    /** One local kb instance; a future multi-instance setup can add suffixes. */
    public static final String SCOPE_INSTANCE = "instance";

    /** Bounded history: older rows are removed on every write. */
    public static final int RETENTION_DAYS = 30;

    private final MetricSnapshotRepository repository;

    public MetricSnapshotService(MetricSnapshotRepository repository) {
        this.repository = repository;
    }

    /** Writes one snapshot run and prunes rows outside the retention window. */
    public void write(List<MetricSnapshot> snapshots) {
        repository.saveAll(snapshots);
        pruneOlderThan(Instant.now().minus(RETENTION_DAYS, ChronoUnit.DAYS));
    }

    /** Returns the newest complete run for a source/scope, or an empty list. */
    public List<MetricSnapshot> latest(String source, String scope) {
        return repository.latest(source, scope);
    }

    /** Deletes rows captured before {@code cutoff}; returns the deleted count. */
    public int pruneOlderThan(Instant cutoff) {
        return repository.deleteOlderThan(cutoff);
    }
}
