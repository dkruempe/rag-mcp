package org.example.kb.web;

import java.util.List;
import java.util.Map;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.config.RuntimeStatusService;
import org.example.kb.search.StatsService;
import org.example.kb.search.StatsService.KbStats;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Short-lived snapshot for the two read-only overview pages. A status/dashboard
 * request used to compute the same Derby counts twice (once in
 * {@link RuntimeStatusService} and once in {@link StatsService}) and repeated
 * every page load. The snapshot computes both views once, reuses the runtime
 * counts for the stats, and serves the result for a few seconds.
 *
 * <p>Health and CLI callers keep their direct, uncached services. Only the GUI
 * accepts a slightly stale snapshot; the rendered page still shows the
 * {@code checked_at} value from the runtime status.</p>
 */
@Service
public class StatusSnapshotService {

    /** Short enough that a page refresh still reflects a running ingest soon. */
    static final long DEFAULT_TTL_MILLIS = 10_000L;

    private final RuntimeStatusService runtimeStatus;
    private final StatsService stats;
    private final long ttlMillis;
    private volatile Snapshot cached;

    @Autowired
    public StatusSnapshotService(RuntimeStatusService runtimeStatus, StatsService stats) {
        this(runtimeStatus, stats, DEFAULT_TTL_MILLIS);
    }

    StatusSnapshotService(RuntimeStatusService runtimeStatus, StatsService stats, long ttlMillis) {
        this.runtimeStatus = runtimeStatus;
        this.stats = stats;
        this.ttlMillis = Math.max(0, ttlMillis);
    }

    /** Returns a cached snapshot or recomputes it when the TTL has expired. */
    public Snapshot snapshot() {
        Snapshot current = cached;
        long now = System.currentTimeMillis();
        if (fresh(current, now)) {
            return current;
        }
        synchronized (this) {
            current = cached;
            now = System.currentTimeMillis();
            if (fresh(current, now)) {
                return current;
            }
            Snapshot fresh = load();
            cached = fresh;
            return fresh;
        }
    }

    private boolean fresh(Snapshot snapshot, long now) {
        return snapshot != null && now - snapshot.createdAtMillis() < ttlMillis;
    }

    private Snapshot load() {
        RuntimeStatus status = safeStatus();
        KbStats snapshot = null;
        String statsError = null;
        try {
            snapshot = stats.stats(status);
        } catch (RuntimeException e) {
            statsError = message(e);
        }
        return new Snapshot(status, snapshot, statsError, System.currentTimeMillis());
    }

    private RuntimeStatus safeStatus() {
        try {
            return runtimeStatus.status(false);
        } catch (RuntimeException e) {
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Status check failed: " + message(e)),
                    "Inspect KB_HOME/logs/kb.log and the Derby log, then retry.",
                    Map.of());
        }
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    /** A status/stats pair rendered by both overview pages. */
    public record Snapshot(RuntimeStatus status, KbStats stats, String statsError,
            long createdAtMillis) {
    }
}
