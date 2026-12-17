package io.github.dkruempe.kb.ingest.schedule;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Map;
import java.util.concurrent.locks.ReentrantLock;

import io.github.dkruempe.kb.admin.AdminJob;
import io.github.dkruempe.kb.admin.AdminJobConflictException;
import io.github.dkruempe.kb.admin.AdminJobService;
import io.github.dkruempe.kb.admin.AdminJobType;
import io.github.dkruempe.kb.admin.AdminJobStatus;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.mcp.AdminIngestService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronExpression;

/**
 * Opt-in, in-process ingest scheduler for {@code serve}. Disabled unless
 * {@code kb.ingest.schedule.cron} is set; the bean only exists when the cron is
 * non-empty, so tests never start a scheduler by accident.
 *
 * <p>The scheduler reuses the guarded admin path: it starts the same
 * {@code INGEST} job through {@link AdminJobService} (single-job lock) and
 * skips when any other admin job or ingest execution is active. It never sets
 * {@code fullRescan=true}, enforces the ONNX-safe embedding settings
 * (2 threads, batch 8) for the duration of the run, and cancels the job when
 * the bounded runtime is exceeded.</p>
 */
public class IngestScheduler {

    private static final Logger log = LoggerFactory.getLogger(IngestScheduler.class);

    /** ONNX safety: threads=4/batch=16 caused a native SIGSEGV in libonnxruntime. */
    static final int SAFE_EMBEDDING_THREADS = 2;
    static final int SAFE_EMBEDDING_BATCH_SIZE = 8;
    static final String CREATED_BY = "scheduler";

    private final AdminJobService jobs;
    private final AdminIngestService ingest;
    private final IngestScheduleState state;
    private final KbProperties properties;
    private final Clock clock;
    private final String cron;
    private final ZoneId zone;
    private final CronExpression cronExpression;
    private final Duration maxRuntime;
    private final Duration pollInterval;
    private final ReentrantLock runLock = new ReentrantLock();

    public IngestScheduler(AdminJobService jobs, AdminIngestService ingest,
            IngestScheduleState state, KbProperties properties, Clock clock, String cron,
            String zone, Duration maxRuntime, Duration pollInterval) {
        this.jobs = jobs;
        this.ingest = ingest;
        this.state = state;
        this.properties = properties;
        this.clock = clock == null ? Clock.systemUTC() : clock;
        this.cron = cron == null ? "" : cron.strip();
        this.zone = ZoneId.of(zone == null || zone.isBlank() ? "UTC" : zone.strip());
        this.cronExpression = this.cron.isEmpty() ? null : CronExpression.parse(this.cron);
        this.maxRuntime = maxRuntime == null || maxRuntime.isZero() || maxRuntime.isNegative()
                ? Duration.ofHours(2)
                : maxRuntime;
        this.pollInterval = pollInterval == null || pollInterval.isNegative()
                ? Duration.ofSeconds(1)
                : pollInterval;

        Instant next = nextRunAfter(this.clock.instant());
        state.configure(!this.cron.isEmpty(), this.cron, this.zone.getId(), next);
        if (this.cron.isEmpty()) {
            log.info("Ingest scheduler disabled (kb.ingest.schedule.cron is empty)");
        } else {
            log.info("Ingest scheduler enabled: cron='{}' zone={} max-runtime={} next-run={}",
                    this.cron, this.zone.getId(), this.maxRuntime, next);
        }
        if (jobs == null || ingest == null) {
            log.warn("Ingest scheduler is configured but runtime ingestion is unavailable; "
                    + "scheduled runs will be skipped. Set kb.admin.enabled=true.");
        }
    }

    /**
     * Cron entry point. Separate from {@link #runNow()} so tests never wait for a
     * clock. The bean only exists when the cron property is set, but the guard
     * keeps a directly constructed instance inert.
     */
    @Scheduled(cron = "${kb.ingest.schedule.cron:-}", zone = "${kb.ingest.schedule.zone:UTC}")
    public void scheduledRun() {
        if (cronExpression == null) {
            log.debug("Ingest scheduler fired without a configured cron; ignoring");
            return;
        }
        run("scheduled");
    }

    /** Manual one-shot trigger used by tests and operations. Runs even when cron is empty. */
    public RunResult runNow() {
        return run("manual");
    }

    private RunResult run(String trigger) {
        if (!runLock.tryLock()) {
            String reason = "another scheduled ingest is already active";
            state.skipped(reason, nextRunAfter(clock.instant()));
            log.warn("Ingest run ({}) skipped: {}", trigger, reason);
            return new RunResult(IngestScheduleState.Status.SKIPPED, reason, null);
        }
        try {
            Instant beforeStart = clock.instant();
            if (jobs == null || ingest == null) {
                String reason = "runtime ingestion is unavailable; set kb.admin.enabled=true";
                state.skipped(reason, nextRunAfter(beforeStart));
                log.warn("Ingest run ({}) skipped: {}", trigger, reason);
                return new RunResult(IngestScheduleState.Status.SKIPPED, reason, null);
            }
            if (jobs.isBusy() || ingest.isRunning()) {
                String reason = "another admin job is active";
                state.skipped(reason, nextRunAfter(beforeStart));
                log.info("Ingest run ({}) skipped: {}", trigger, reason);
                return new RunResult(IngestScheduleState.Status.SKIPPED, reason, null);
            }
            return startAndAwait(trigger, beforeStart);
        } catch (AdminJobConflictException e) {
            String reason = "another admin job is active";
            state.skipped(reason, nextRunAfter(clock.instant()));
            log.info("Ingest run ({}) skipped: {}", trigger, reason);
            return new RunResult(IngestScheduleState.Status.SKIPPED, reason, null);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            String reason = "scheduler interrupted";
            state.finished(IngestScheduleState.Status.CANCELLED, clock.instant(), reason, null,
                    nextRunAfter(clock.instant()));
            log.warn("Ingest run ({}) interrupted", trigger);
            return new RunResult(IngestScheduleState.Status.CANCELLED, reason, null);
        } catch (Exception e) {
            String message = safeMessage(e);
            Instant at = clock.instant();
            state.finished(IngestScheduleState.Status.FAILED, at, message, null,
                    nextRunAfter(at));
            log.warn("Ingest run ({}) failed: {}", trigger, message);
            return new RunResult(IngestScheduleState.Status.FAILED, message, null);
        } finally {
            runLock.unlock();
        }
    }

    private RunResult startAndAwait(String trigger, Instant beforeStart) throws InterruptedException {
        int oldThreads = properties.getEmbedding().getThreads();
        int oldBatchSize = properties.getEmbedding().getBatchSize();
        properties.getEmbedding().setThreads(SAFE_EMBEDDING_THREADS);
        properties.getEmbedding().setBatchSize(SAFE_EMBEDDING_BATCH_SIZE);
        // A cooperative cancel does not guarantee that the batch thread stops
        // before this method returns. Keep the safe values then, so a still
        // running ingest cannot fall back to batch-size 16 after the timeout.
        boolean restoreSettings = true;
        AdminJob startedJob = null;
        try {
            try {
                // The scheduler must never force a full re-parse from a cron tick.
                // The admin job service now holds the shared exclusive slot on start.
                startedJob = jobs.start(AdminJobType.INGEST, Map.of("fullRescan", "false"),
                        CREATED_BY);
            } catch (AdminJobConflictException e) {
                throw e;
            } catch (RuntimeException e) {
                // Preserve the historical state transition when start fails for
                // reasons other than a normal conflict.
                state.started(trigger, beforeStart);
                throw e;
            }
            state.started(trigger, beforeStart);
            log.info("Ingest run ({}) started: job={} embeddingThreads={} embeddingBatchSize={}",
                    trigger, startedJob.id(), SAFE_EMBEDDING_THREADS, SAFE_EMBEDDING_BATCH_SIZE);

            long deadline = System.nanoTime() + maxRuntime.toNanos();
            AdminJob current = startedJob;
            while (current.running()) {
                if (System.nanoTime() >= deadline) {
                    restoreSettings = false;
                    jobs.cancel(current.id(), CREATED_BY);
                    String reason = "runtime limit " + maxRuntime + " exceeded";
                    log.warn("Ingest run ({}) timed out; keeping embedding threads={} batch-size={} "
                                    + "in case the cancelled job is still finishing",
                            trigger, SAFE_EMBEDDING_THREADS, SAFE_EMBEDDING_BATCH_SIZE);
                    return finish(IngestScheduleState.Status.TIMED_OUT, reason,
                            current.executionId());
                }
                Thread.sleep(Math.max(1L, pollInterval.toMillis()));
                AdminJob next = jobs.get(current.id());
                if (next == null) {
                    return finish(IngestScheduleState.Status.FAILED,
                            "admin job " + current.id() + " disappeared", current.executionId());
                }
                current = next;
            }

            AdminJobStatus status = current.status();
            if (status == AdminJobStatus.COMPLETED) {
                return finish(IngestScheduleState.Status.SUCCEEDED, summary(current),
                        current.executionId());
            }
            if (status == AdminJobStatus.FAILED) {
                return finish(IngestScheduleState.Status.FAILED,
                        current.message() == null ? "ingest failed" : current.message(),
                        current.executionId());
            }
            if (status == AdminJobStatus.CANCELLED) {
                return finish(IngestScheduleState.Status.CANCELLED,
                        current.message() == null ? "ingest cancelled" : current.message(),
                        current.executionId());
            }
            return finish(IngestScheduleState.Status.FAILED,
                    "unexpected job status " + status, current.executionId());
        } catch (InterruptedException e) {
            if (startedJob != null) {
                restoreSettings = false;
                jobs.cancel(startedJob.id(), CREATED_BY);
            }
            throw e;
        } finally {
            if (restoreSettings) {
                properties.getEmbedding().setThreads(oldThreads);
                properties.getEmbedding().setBatchSize(oldBatchSize);
            }
        }
    }

    private RunResult finish(IngestScheduleState.Status status, String message, Long executionId) {
        Instant at = clock.instant();
        state.finished(status, at, message, executionId, nextRunAfter(at));
        IngestScheduleState.Snapshot snapshot = state.snapshot();
        if (status == IngestScheduleState.Status.SUCCEEDED) {
            log.info("Ingest run ({}) succeeded: job={} duration={}ms {} next-run={}",
                    snapshot.lastTrigger(), executionId, snapshot.lastDurationMs(), message,
                    snapshot.nextRun());
        } else {
            log.warn("Ingest run ({}) ended with {}: job={} duration={}ms {} next-run={}",
                    snapshot.lastTrigger(), status, executionId, snapshot.lastDurationMs(),
                    message, snapshot.nextRun());
        }
        return new RunResult(status, message, executionId);
    }

    private Instant nextRunAfter(Instant after) {
        if (cronExpression == null) {
            return null;
        }
        ZonedDateTime next = cronExpression.next(after.atZone(zone));
        return next == null ? null : next.toInstant();
    }

    private static String summary(AdminJob job) {
        String base = job.message() == null || job.message().isBlank()
                ? "ingest completed" : job.message();
        if (job.total() <= 0) {
            return base;
        }
        return base + " (" + job.processed() + "/" + job.total() + " " + job.unit() + ")";
    }

    private static String safeMessage(Exception e) {
        String message = e.getMessage();
        String safe = message == null || message.isBlank()
                ? e.getClass().getSimpleName() : message;
        return safe.length() <= 900 ? safe : safe.substring(0, 897) + "...";
    }

    /** Outcome of one manual or scheduled trigger. */
    public record RunResult(IngestScheduleState.Status status, String message, Long executionId) {
    }
}
