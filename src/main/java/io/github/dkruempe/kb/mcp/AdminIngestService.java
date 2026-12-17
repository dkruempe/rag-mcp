package io.github.dkruempe.kb.mcp;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicLong;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.step.StepExecution;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;

/**
 * Guarded admin entry point for {@code kb_ingest}. The bean only exists when
 * {@code kb.admin.enabled=true} in a servlet (serve) context; this class checks the
 * property again before every launch. Launches use an asynchronous launcher, so
 * {@link JobLauncher#run} returns as soon as the execution row exists and the job
 * continues on a virtual thread.
 *
 * <p>Only one ingest run may be active at a time: every call creates a fresh
 * {@code run.id}, so Spring Batch would otherwise accept parallel executions. The
 * check against {@link JobExplorer} plus the {@code synchronized} entry point keep
 * callers from stacking runs.</p>
 */
// Two loggers on purpose: the audit trail must stay separate from the application log.
@SuppressWarnings("PMD.MoreThanOneLogger")
public class AdminIngestService {

    /** Transport-context key populated by the HTTP transport. */
    public static final String TRANSPORT_REMOTE_ADDRESS = "remoteAddress";

    static final String AUDIT_LOGGER = "kb.admin.audit";

    private static final Logger audit = LoggerFactory.getLogger(AUDIT_LOGGER);
    private static final Logger log = LoggerFactory.getLogger(AdminIngestService.class);
    private static final int MAX_AUDIT_VALUE = 128;
    private static final int MAX_SOURCE_LENGTH = 200;

    private final JobLauncher jobLauncher;
    private final Job ingestJob;
    private final JobExplorer jobExplorer;
    private final JobRepository jobRepository;
    private final SourceRepository sources;
    private final KbProperties properties;
    private final io.github.dkruempe.kb.admin.MaintenanceGuard fallbackGuard =
            new io.github.dkruempe.kb.admin.MaintenanceGuard();
    private final AtomicLong runIds = new AtomicLong();
    private static final long LEASE_POLL_MS = 200L;
    /**
     * Anything that started before this bean existed belongs to a previous JVM.
     * One process per {@code KB_HOME} is enforced by the instance lock, so such an
     * execution can no longer make progress.
     */
    private final LocalDateTime processStartedAt = LocalDateTime.now();

    public AdminIngestService(JobLauncher jobLauncher, Job ingestJob, JobExplorer jobExplorer,
            JobRepository jobRepository, SourceRepository sources, KbProperties properties) {
        this.jobLauncher = jobLauncher;
        this.ingestJob = ingestJob;
        this.jobExplorer = jobExplorer;
        this.jobRepository = jobRepository;
        this.sources = sources;
        this.properties = properties;
    }

    private volatile io.github.dkruempe.kb.admin.MaintenanceGuard maintenanceGuard;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMaintenanceGuard(
            io.github.dkruempe.kb.admin.MaintenanceGuard maintenanceGuard) {
        if (maintenanceGuard != null) {
            this.maintenanceGuard = maintenanceGuard;
        }
    }

    private io.github.dkruempe.kb.admin.MaintenanceGuard guard() {
        return maintenanceGuard != null ? maintenanceGuard : fallbackGuard;
    }

    public boolean isEnabled() {
        return properties.getAdmin().isEnabled();
    }

    /**
     * Starts the ingest job asynchronously and returns its execution id.
     *
     * @param source source name, blank/null for all enabled sources
     * @param fullRescan force refetching even when hashes match
     * @param remoteAddress client address for the audit log, may be null
     */
    public synchronized IngestLaunch launch(String source, boolean fullRescan, String remoteAddress) {
        if (!isEnabled()) {
            throw new AdminIngestException("admin disabled: kb_ingest is not available");
        }
        io.github.dkruempe.kb.admin.MaintenanceGuard coordinator = guard();
        if (coordinator.isOptimizationRunning()) {
            throw new AdminIngestException(
                    "A ranking optimization is running; kb_ingest is temporarily unavailable.");
        }
        String leaseOwner = null;
        if (!coordinator.isOwnedByCurrentThread()) {
            leaseOwner = "ingest:" + UUID.randomUUID();
            if (!coordinator.tryAcquireExclusive(leaseOwner)) {
                throw new AdminIngestException(
                        "Another admin job or ingest is already running; wait for it to finish.");
            }
        }
        boolean leaseRetained = false;
        String normalizedSource = source;
        try {
            normalizedSource = normalizeSource(source);
            recoverStaleExecutions();
            if (!jobExplorer.findRunningJobExecutions(ingestJob.getName()).isEmpty()) {
                throw new AdminIngestException(
                        "An ingest job is already running; wait for it to finish.");
            }
            if (normalizedSource != null && sources.findByName(normalizedSource).isEmpty()) {
                throw new AdminIngestException("Unknown source: " + normalizedSource);
            }
            JobParameters parameters = new JobParametersBuilder()
                    .addLong("run.id", nextRunId())
                    .addString("source", normalizedSource == null ? "" : normalizedSource)
                    .addString("fullRescan", Boolean.toString(fullRescan))
                    .toJobParameters();
            JobExecution execution = jobLauncher.run(ingestJob, parameters);
            if (execution == null) {
                throw new AdminIngestException("Ingest job could not be started; see server logs.");
            }
            long executionId = execution.getId();
            audit.info("action=kb_ingest result=STARTED source=\"{}\" full_rescan={} "
                    + "execution_id={} remote=\"{}\"", auditValue(normalizedSource), fullRescan,
                    executionId, auditValue(remoteAddress));
            if (leaseOwner != null) {
                leaseRetained = retainLeaseUntilFinished(executionId, leaseOwner, coordinator);
            }
            return new IngestLaunch(executionId, "STARTED", normalizedSource);
        } catch (AdminIngestException e) {
            audit.warn("action=kb_ingest result=FAILED source=\"{}\" full_rescan={} error={} remote=\"{}\"",
                    auditValue(normalizedSource), fullRescan, e.getClass().getSimpleName(),
                    auditValue(remoteAddress));
            throw e;
        } catch (Exception e) {
            audit.warn("action=kb_ingest result=FAILED source=\"{}\" full_rescan={} error={} remote=\"{}\"",
                    auditValue(normalizedSource), fullRescan, e.getClass().getSimpleName(),
                    auditValue(remoteAddress));
            // Deliberately no exception message: it can contain paths or credentials.
            log.debug("kb_ingest launch failed (type={})", e.getClass().getName(), e);
            throw new AdminIngestException("Ingest job could not be started; see server logs.", e);
        } finally {
            if (leaseOwner != null && !leaseRetained) {
                coordinator.releaseExclusive(leaseOwner);
            }
        }
    }

    /**
     * Keeps the exclusive slot while a directly launched batch execution runs.
     * Returns true when a watcher now owns the release; otherwise the caller
     * releases the slot immediately.
     */
    private boolean retainLeaseUntilFinished(long executionId, String leaseOwner,
            io.github.dkruempe.kb.admin.MaintenanceGuard coordinator) {
        if (!executionRunning(executionId)) {
            return false;
        }
        try {
            Thread.ofVirtual().name("kb-ingest-lease-" + executionId).start(() -> {
                try {
                    while (executionRunning(executionId)) {
                        try {
                            Thread.sleep(LEASE_POLL_MS);
                        } catch (InterruptedException e) {
                            Thread.currentThread().interrupt();
                            return;
                        }
                    }
                } finally {
                    coordinator.releaseExclusive(leaseOwner);
                }
            });
            return true;
        } catch (RuntimeException e) {
            log.debug("Cannot start ingest lease watcher for execution {}: {}",
                    executionId, e.getMessage());
            return false;
        }
    }

    private boolean executionRunning(long executionId) {
        try {
            JobExecution current = jobExplorer.getJobExecution(executionId);
            if (current != null) {
                return current.getStatus() != null && current.getStatus().isRunning();
            }
            // Some launchers/mocks expose only the running-set view.
            return !jobExplorer.findRunningJobExecutions(ingestJob.getName()).isEmpty();
        } catch (RuntimeException e) {
            log.debug("Cannot read ingest execution {}: {}", executionId, e.getMessage());
            return false;
        }
    }

    /**
     * Status of one ingest execution, or of the most recent ingest execution when
     * {@code executionId} is null.
     *
     * @param executionId execution id, or null for the latest execution
     */
    public IngestStatus status(Long executionId) {
        if (!isEnabled()) {
            throw new AdminIngestException("admin disabled: kb_ingest is not available");
        }
        JobExecution execution = executionId == null
                ? latestExecution()
                : jobExplorer.getJobExecution(executionId);
        if (execution == null) {
            throw new AdminIngestException("Unknown execution id: " + executionId);
        }
        JobParameters parameters = execution.getJobParameters();
        String source = parameters.getString("source", "");
        boolean fullRescan = Boolean.parseBoolean(parameters.getString("fullRescan", "false"));
        long readCount = 0L;
        long writeCount = 0L;
        long commitCount = 0L;
        long readSkipCount = 0L;
        long writeSkipCount = 0L;
        long filterCount = 0L;
        long failedCount = 0L;
        for (StepExecution step : execution.getStepExecutions()) {
            readCount += step.getReadCount();
            writeCount += step.getWriteCount();
            commitCount += step.getCommitCount();
            readSkipCount += step.getReadSkipCount();
            writeSkipCount += step.getWriteSkipCount();
            filterCount += step.getFilterCount();
            failedCount += step.getFailureExceptions().size();
        }
        Instant startTime = toInstant(execution.getStartTime());
        Instant endTime = toInstant(execution.getEndTime());
        long durationMs = startTime == null || endTime == null
                ? 0L
                : Duration.between(startTime, endTime).toMillis();
        return new IngestStatus(execution.getId(), execution.getStatus().name(),
                source == null || source.isBlank() ? null : source, fullRescan, startTime, endTime,
                execution.getExitStatus().getExitCode(), readCount, writeCount, durationMs,
                commitCount, readSkipCount, writeSkipCount, filterCount, failedCount);
    }

    /**
     * Marks ingest executions that started in a previous JVM as {@code FAILED}.
     *
     * <p>Spring Batch does not reconcile its history on startup. A run killed by
     * a container restart, an OOM kill or a native crash therefore stays
     * {@code STARTED} forever and {@code findRunningJobExecutions} rejects every
     * later {@code kb_ingest} call with "An ingest job is already running". The
     * instance lock guarantees that only this JVM can own an execution now, so a
     * row whose start time predates this bean is genuinely orphaned.</p>
     *
     * @return number of executions that were marked failed
     */
    public synchronized int recoverStaleExecutions() {
        if (!isEnabled()) {
            return 0;
        }
        int recovered = 0;
        for (JobExecution execution : jobExplorer.findRunningJobExecutions(ingestJob.getName())) {
            LocalDateTime startedAt = execution.getStartTime();
            // A null start time is ambiguous (and can belong to a launch that is
            // still starting), so never clear it automatically.
            if (startedAt == null || !startedAt.isBefore(processStartedAt)) {
                continue;
            }
            markFailed(execution);
            recovered++;
            log.warn("Marked stale ingest execution {} (started {}) as FAILED; "
                    + "no process owns it anymore", execution.getId(), startedAt);
        }
        return recovered;
    }

    private void markFailed(JobExecution execution) {
        LocalDateTime now = LocalDateTime.now();
        String reason = "Aborted by a previous process; no process owns this execution";
        execution.setStatus(BatchStatus.FAILED);
        execution.setExitStatus(ExitStatus.FAILED.addExitDescription(reason));
        execution.setEndTime(now);
        for (StepExecution step : execution.getStepExecutions()) {
            if (!step.getStatus().isRunning()) {
                continue;
            }
            step.setStatus(BatchStatus.FAILED);
            step.setExitStatus(ExitStatus.FAILED.addExitDescription(reason));
            step.setEndTime(now);
            jobRepository.update(step);
        }
        jobRepository.update(execution);
    }

    /**
     * True when an ingest execution is currently running. This also covers
     * launches that did not come through {@code AdminJobService}, for example a
     * direct MCP {@code kb_ingest} call, so the scheduler can skip instead of
     * colliding with them.
     */
    public boolean isRunning() {
        if (!isEnabled()) {
            return false;
        }
        recoverStaleExecutions();
        return !jobExplorer.findRunningJobExecutions(ingestJob.getName()).isEmpty();
    }

    /** Newest execution of the newest ingest job instance. */
    private JobExecution latestExecution() {
        List<JobInstance> instances = jobExplorer.getJobInstances(ingestJob.getName(), 0, 1);
        JobExecution newest = null;
        for (JobInstance instance : instances) {
            for (JobExecution execution : jobExplorer.getJobExecutions(instance)) {
                if (newest == null || isNewer(execution, newest)) {
                    newest = execution;
                }
            }
        }
        if (newest == null) {
            throw new AdminIngestException("No ingest execution found");
        }
        return newest;
    }

    private static boolean isNewer(JobExecution candidate, JobExecution current) {
        var candidateTime = candidate.getCreateTime();
        var currentTime = current.getCreateTime();
        if (candidateTime != null && currentTime != null && !candidateTime.equals(currentTime)) {
            return candidateTime.isAfter(currentTime);
        }
        return candidate.getId() > current.getId();
    }

    private static Instant toInstant(java.time.LocalDateTime dateTime) {
        return dateTime == null ? null : dateTime.atZone(java.time.ZoneId.systemDefault()).toInstant();
    }

    private static String normalizeSource(String source) {
        if (source == null) {
            return null;
        }
        String trimmed = source.strip();
        if (trimmed.isEmpty()) {
            return null;
        }
        if (trimmed.length() > MAX_SOURCE_LENGTH) {
            throw new AdminIngestException("source must be at most " + MAX_SOURCE_LENGTH + " characters");
        }
        if (trimmed.chars().anyMatch(Character::isISOControl)) {
            throw new AdminIngestException("source must not contain control characters");
        }
        return trimmed;
    }

    /** Monotonic, unique batch run id; also safe for two launches in the same millisecond. */
    private long nextRunId() {
        return runIds.updateAndGet(previous -> Math.max(previous + 1, System.currentTimeMillis()));
    }

    private static String auditValue(String value) {
        if (value == null || value.isBlank()) {
            return "-";
        }
        String cleaned = value.replaceAll("[\\p{Cntrl}\\p{Zl}\\p{Zp}]", "_");
        if (cleaned.length() > MAX_AUDIT_VALUE) {
            cleaned = cleaned.substring(0, MAX_AUDIT_VALUE);
        }
        return cleaned.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public record IngestLaunch(long executionId, String status, String source) {
    }

    /**
     * Snapshot of one ingest execution. The detail counters are what Spring Batch
     * stores per {@link StepExecution}; empty steps contribute zero.
     */
    public record IngestStatus(long executionId, String status, String source,
            boolean fullRescan, Instant startTime, Instant endTime, String exitCode,
            long readCount, long writeCount, long durationMs,
            long commitCount, long readSkipCount, long writeSkipCount, long filterCount,
            long failedCount) {

        /** Compatibility constructor without the step detail counters. */
        public IngestStatus(long executionId, String status, String source, boolean fullRescan,
                Instant startTime, Instant endTime, String exitCode, long readCount,
                long writeCount, long durationMs) {
            this(executionId, status, source, fullRescan, startTime, endTime, exitCode,
                    readCount, writeCount, durationMs, 0L, 0L, 0L, 0L, 0L);
        }
    }
}
