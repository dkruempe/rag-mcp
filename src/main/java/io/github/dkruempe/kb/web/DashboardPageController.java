package io.github.dkruempe.kb.web;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatus;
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

    private final StatusSnapshotService snapshots;
    private final ObjectProvider<JobExplorer> jobExplorer;
    private final IngestProgressTracker progress;
    private final boolean adminEnabled;

    public DashboardPageController(StatusSnapshotService snapshots,
            ObjectProvider<JobExplorer> jobExplorer, IngestProgressTracker progress,
            KbProperties properties) {
        this.snapshots = snapshots;
        this.jobExplorer = jobExplorer;
        this.progress = progress;
        this.adminEnabled = properties != null && properties.getAdmin() != null
                && properties.getAdmin().isEnabled();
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
                snapshot.stale());
    }

    /** JSON shape consumed by the React dashboard. */
    public record DashboardView(RuntimeStatus status, StatsService.KbStats stats,
            String statsError, List<JobRun> jobs, String jobsError, Snapshot progress,
            boolean adminEnabled, java.time.Instant capturedAt, boolean stale) {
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
