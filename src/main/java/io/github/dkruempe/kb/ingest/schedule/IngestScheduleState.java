package io.github.dkruempe.kb.ingest.schedule;

import java.time.Duration;
import java.time.Instant;

import org.springframework.stereotype.Component;

/**
 * In-memory freshness view of the opt-in ingest scheduler. It records what the
 * scheduler tried, when it started and finished, the last error and the next
 * planned run. There is no schema change and nothing is persisted: the state
 * describes the running {@code serve} JVM, not the history.
 *
 * <p>Timestamps refer to real ingest attempts. A skipped trigger updates
 * {@link Status#SKIPPED} and the error text but deliberately leaves the
 * start/finish timestamps of the previous attempt intact, so a busy lock does
 * not look like a finished ingest.</p>
 */
@Component
public class IngestScheduleState {

    public enum Status {
        NEVER_RUN,
        RUNNING,
        SUCCEEDED,
        FAILED,
        SKIPPED,
        TIMED_OUT,
        CANCELLED
    }

    private boolean enabled;
    private String cron = "";
    private String zone = "UTC";
    private Instant nextRun;
    private Instant lastStartedAt;
    private Instant lastFinishedAt;
    private Status lastStatus = Status.NEVER_RUN;
    private String lastError = "";
    private String lastTrigger = "";
    private Long lastExecutionId;
    private long lastDurationMs;

    /** Called once at startup when the scheduler bean is created. */
    public synchronized void configure(boolean enabled, String cron, String zone, Instant nextRun) {
        this.enabled = enabled;
        this.cron = cron == null ? "" : cron;
        this.zone = zone == null || zone.isBlank() ? "UTC" : zone;
        this.nextRun = nextRun;
    }

    public synchronized void started(String trigger, Instant at) {
        this.lastStartedAt = at;
        this.lastStatus = Status.RUNNING;
        this.lastError = "";
        this.lastTrigger = trigger == null ? "" : trigger;
        this.lastExecutionId = null;
        this.lastDurationMs = 0L;
    }

    /**
     * A trigger that never became an ingest attempt (busy lock, missing admin
     * configuration). The previous attempt timestamps stay untouched.
     */
    public synchronized void skipped(String reason, Instant nextRun) {
        this.lastStatus = Status.SKIPPED;
        this.lastError = reason == null ? "" : reason;
        this.nextRun = nextRun;
    }

    /** Terminal state of an attempt that actually started. */
    public synchronized void finished(Status status, Instant at, String error, Long executionId,
            Instant nextRun) {
        this.lastStatus = status;
        this.lastFinishedAt = at;
        this.lastError = status == Status.SUCCEEDED || error == null ? "" : error;
        this.lastExecutionId = executionId;
        this.nextRun = nextRun;
        this.lastDurationMs = lastStartedAt == null
                ? 0L
                : Math.max(0L, Duration.between(lastStartedAt, at).toMillis());
    }

    public synchronized Snapshot snapshot() {
        return new Snapshot(enabled, cron, zone, nextRun, lastStartedAt, lastFinishedAt,
                lastStatus, lastError, lastTrigger, lastExecutionId, lastDurationMs);
    }

    /** Immutable view for health, status and tests. Null timestamps mean "never". */
    public record Snapshot(boolean enabled, String cron, String zone, Instant nextRun,
            Instant lastStartedAt, Instant lastFinishedAt, Status lastStatus, String lastError,
            String lastTrigger, Long lastExecutionId, long lastDurationMs) {
    }
}
