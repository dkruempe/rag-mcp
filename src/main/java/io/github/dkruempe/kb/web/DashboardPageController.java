package io.github.dkruempe.kb.web;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.ops.BackupStatus;
import io.github.dkruempe.kb.ops.RetentionService;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.progress.IngestProgressTracker.Snapshot;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.web.DashboardPageRenderer.JobRun;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Read-only dashboard over the same services that back the status page, plus the
 * Spring Batch metadata for recent {@code ingestJob} runs. No forms and no mutating
 * endpoints; job history degrades to a note when the explorer is unavailable.
 */
@Controller
public class DashboardPageController {

    private static final Logger log = LoggerFactory.getLogger(DashboardPageController.class);

    static final String JOB_NAME = "ingestJob";
    static final int RECENT_JOBS = 5;
    /**
     * Backup and retention views are expensive scans (raw tree walk, manifest
     * parsing) polled by the dashboard; jobs, progress and status stay live.
     */
    static final long DASHBOARD_CACHE_TTL_MS = 30_000L;

    private final StatusSnapshotService snapshots;
    private final ObjectProvider<JobExplorer> jobExplorer;
    private final IngestProgressTracker progress;
    private final boolean adminEnabled;
    private final KbProperties properties;
    private final Object backupCacheLock = new Object();
    private final Object retentionCacheLock = new Object();
    private volatile Clock clock = Clock.systemUTC();
    private volatile BackupInspector backupInspector = BackupStatus::inspect;
    private volatile CacheEntry<BackupView> cachedBackup;
    private volatile CacheEntry<RetentionView> cachedRetention;
    private io.github.dkruempe.kb.ops.JobHistoryService jobHistory;
    private io.github.dkruempe.kb.ops.RetentionService retention;

    public DashboardPageController(StatusSnapshotService snapshots,
            ObjectProvider<JobExplorer> jobExplorer, IngestProgressTracker progress,
            KbProperties properties) {
        this.snapshots = snapshots;
        this.jobExplorer = jobExplorer;
        this.progress = progress;
        this.properties = properties;
        this.adminEnabled = properties != null && properties.getAdmin() != null
                && properties.getAdmin().isEnabled();
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setJobHistoryService(io.github.dkruempe.kb.ops.JobHistoryService jobHistory) {
        this.jobHistory = jobHistory;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRetentionService(io.github.dkruempe.kb.ops.RetentionService retention) {
        this.retention = retention;
    }

    /** Test seam: substitute the filesystem backup scan. */
    void useBackupInspector(BackupInspector backupInspector) {
        this.backupInspector = backupInspector;
    }

    /** Test hook: deterministic cache expiry without sleeping. */
    void useClock(Clock clock) {
        this.clock = clock;
    }

    @FunctionalInterface
    interface BackupInspector {
        BackupStatus.Status inspect(String home, String configuredRoot, Clock clock);
    }

    private record CacheEntry<T>(Instant expiresAt, T value) {
    }

    @GetMapping(value = {"/", "/dashboard"}, produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public String dashboard() {
        StatusSnapshotService.Snapshot snapshot = snapshots.snapshot();
        List<JobRun> jobs = List.of();
        String jobsError = null;
        try {
            JobExplorer explorer = jobExplorer.getIfAvailable();
            if (explorer == null) {
                jobsError = "JobExplorer is not available in this context";
            } else {
                jobs = recentJobs(explorer);
            }
        } catch (RuntimeException e) {
            // Do not echo internal exception text into the public read-only page.
            log.warn("Reading job history for the dashboard failed", e);
            jobsError = "see KB_HOME/logs/kb.log for details";
        }
        Snapshot progressSnapshot;
        try {
            progressSnapshot = progress == null ? null : progress.snapshot();
        } catch (RuntimeException e) {
            progressSnapshot = null;
        }
        // Render boundary: pages only ever see the constant hint, never stored
        // exception text from a snapshot row.
        String statsError = snapshot.stats() == null
                ? StatusSnapshotService.STATS_ERROR_HINT
                : null;
        return DashboardPageRenderer.render(snapshot.status(), snapshot.stats(),
                statsError, jobs, jobsError, progressSnapshot, adminEnabled,
                snapshot.capturedAt(), snapshot.stale());
    }


    @GetMapping(value = "/api/dashboard", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public DashboardView dashboardData() {
        StatusSnapshotService.Snapshot snapshot = snapshots.snapshot();
        List<JobRun> jobs = List.of();
        String jobsError = null;
        try {
            JobExplorer explorer = jobExplorer.getIfAvailable();
            if (explorer == null) {
                jobsError = "JobExplorer is not available in this context";
            } else {
                jobs = recentJobs(explorer);
            }
        } catch (RuntimeException e) {
            log.warn("Reading job history for the dashboard failed", e);
            jobsError = "see KB_HOME/logs/kb.log for details";
        }
        Snapshot progressSnapshot;
        try {
            progressSnapshot = progress == null ? null : progress.snapshot();
        } catch (RuntimeException e) {
            progressSnapshot = null;
        }
        String statsError = snapshot.stats() == null
                ? StatusSnapshotService.STATS_ERROR_HINT
                : null;
        return new DashboardView(snapshot.status(), snapshot.stats(), statsError, jobs,
                jobsError, progressSnapshot, adminEnabled, snapshot.capturedAt(),
                snapshot.stale(), backupView(), healthView(snapshot.status()),
                retentionView(), failedJobs(), runningJobs());
    }

    /** JSON shape consumed by the React dashboard. */
    public record DashboardView(RuntimeStatus status, StatsService.KbStats stats,
            String statsError, List<JobRun> jobs, String jobsError, Snapshot progress,
            boolean adminEnabled, java.time.Instant capturedAt, boolean stale,
            BackupView backup, HealthView health, RetentionView retention,
            List<io.github.dkruempe.kb.ops.JobHistoryService.JobRunView> failedJobs,
            List<io.github.dkruempe.kb.ops.JobHistoryService.JobRunView> runningJobs) {
    }

    /** Backup state: age and staleness are first-class operational signals. */
    public record BackupView(boolean available, String newest, Long ageDays, boolean stale,
            int bundles, String problem) {
    }

    /** Liveness is process-level; readiness mirrors the runtime status verdict. */
    public record HealthView(boolean live, boolean ready, String status, String nextStep) {
    }

    /** Retention is dry-run unless explicitly enabled; never hidden. */
    public record RetentionView(boolean configured, boolean dryRun, long queryLogRows,
            long queryLogCandidates, long queryLogNotDue, long rawFiles, long rawCandidates,
            long rawNotDue, long rawProtectedFiles, long rawReferencedPaths,
            long rawReferencedMissing, boolean blocked, List<String> reasons) {
    }

    private BackupView backupView() {
        Instant now = clock.instant();
        CacheEntry<BackupView> cached = cachedBackup;
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.value();
        }
        synchronized (backupCacheLock) {
            now = clock.instant();
            cached = cachedBackup;
            if (cached != null && now.isBefore(cached.expiresAt())) {
                return cached.value();
            }
            BackupStatus.Status status = backupInspector.inspect(
                    properties == null ? null : properties.getHome(),
                    properties == null ? null : properties.getBackupRoot(), clock);
            BackupView view = new BackupView(status.available(), status.newest(),
                    status.ageDays(), status.stale(), status.bundles(), status.problem());
            cachedBackup = new CacheEntry<>(now.plusMillis(DASHBOARD_CACHE_TTL_MS), view);
            return view;
        }
    }

    private HealthView healthView(RuntimeStatus status) {
        return new HealthView(true, status.status() == RuntimeStatus.Status.READY,
                status.status().name(), status.nextStep());
    }

    private RetentionView retentionView() {
        if (retention == null) {
            return new RetentionView(false, true, 0, 0, 0, 0, 0, 0, 0, 0, 0, false,
                    List.of());
        }
        Instant now = clock.instant();
        CacheEntry<RetentionView> cached = cachedRetention;
        if (cached != null && now.isBefore(cached.expiresAt())) {
            return cached.value();
        }
        synchronized (retentionCacheLock) {
            now = clock.instant();
            cached = cachedRetention;
            if (cached != null && now.isBefore(cached.expiresAt())) {
                return cached.value();
            }
            RetentionView view;
            try {
                RetentionService.Plan plan = retention.plan();
                view = new RetentionView(true, !properties.getRetention().isApply(),
                        plan.queryLogRows(), plan.queryLogCandidates(), plan.queryLogNotDue(),
                        plan.rawFiles(), plan.rawCandidates(), plan.rawNotDue(),
                        plan.rawProtectedFiles(), plan.rawReferenced(),
                        plan.rawReferencedMissing(), plan.blocked(), plan.reasons());
            } catch (RuntimeException e) {
                log.warn("Retention plan for the dashboard failed", e);
                view = new RetentionView(true, true, 0, 0, 0, 0, 0, 0, 0, 0, 0, true,
                        List.of("retention plan failed; see logs"));
            }
            cachedRetention = new CacheEntry<>(now.plusMillis(DASHBOARD_CACHE_TTL_MS), view);
            return view;
        }
    }

    private List<io.github.dkruempe.kb.ops.JobHistoryService.JobRunView> failedJobs() {
        return jobHistoryItems().stream().filter(
                io.github.dkruempe.kb.ops.JobHistoryService.JobRunView::failed)
                .limit(5).toList();
    }

    private List<io.github.dkruempe.kb.ops.JobHistoryService.JobRunView> runningJobs() {
        return jobHistoryItems().stream().filter(
                io.github.dkruempe.kb.ops.JobHistoryService.JobRunView::running)
                .limit(5).toList();
    }

    private List<io.github.dkruempe.kb.ops.JobHistoryService.JobRunView> jobHistoryItems() {
        if (jobHistory == null) {
            return List.of();
        }
        try {
            return jobHistory.history(50, 0, null, null).items();
        } catch (RuntimeException e) {
            log.warn("Unified job history for the dashboard failed", e);
            return List.of();
        }
    }

    @GetMapping(value = "/api/dashboard/progress", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public Snapshot progress() {
        return progress == null ? null : progress.snapshot();
    }

    private static List<JobRun> recentJobs(JobExplorer explorer) {
        List<JobInstance> instances = explorer.getJobInstances(JOB_NAME, 0, RECENT_JOBS);
        if (instances == null || instances.isEmpty()) {
            return List.of();
        }
        List<JobExecution> executions = new ArrayList<>();
        for (JobInstance instance : instances) {
            List<JobExecution> found = explorer.getJobExecutions(instance);
            if (found != null) {
                executions.addAll(found);
            }
        }
        executions.sort(Comparator
                .comparingLong(DashboardPageController::executionId).reversed()
                .thenComparing(JobExecution::getCreateTime,
                        Comparator.nullsLast(Comparator.<LocalDateTime>reverseOrder())));
        return executions.stream()
                .limit(RECENT_JOBS)
                .map(DashboardPageController::toJobRun)
                .toList();
    }

    private static long executionId(JobExecution execution) {
        return execution.getId();
    }

    private static JobRun toJobRun(JobExecution execution) {
        String status = execution.getStatus() == null ? null : execution.getStatus().name();
        String startedAt = execution.getStartTime() == null ? null
                : execution.getStartTime().toString();
        String endedAt = execution.getEndTime() == null ? null
                : execution.getEndTime().toString();
        String duration = null;
        if (execution.getStartTime() != null && execution.getEndTime() != null) {
            duration = IngestProgressTracker.formatDuration(
                    java.time.Duration.between(execution.getStartTime(), execution.getEndTime())
                            .toSeconds());
        }
        String exitCode = execution.getExitStatus() == null ? null
                : execution.getExitStatus().getExitCode();
        return new JobRun(execution.getId(), status, startedAt, endedAt, duration, exitCode);
    }

}
