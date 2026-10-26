package org.example.kb.web;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

import org.example.kb.config.KbProperties;
import org.example.kb.config.RuntimeStatus;
import org.example.kb.config.RuntimeStatusService;
import org.example.kb.progress.IngestProgressTracker;
import org.example.kb.progress.IngestProgressTracker.Snapshot;
import org.example.kb.search.StatsService;
import org.example.kb.web.DashboardPageRenderer.JobRun;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.explore.JobExplorer;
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

    static final String JOB_NAME = "ingestJob";
    static final int RECENT_JOBS = 5;

    private final RuntimeStatusService runtimeStatus;
    private final StatsService stats;
    private final ObjectProvider<JobExplorer> jobExplorer;
    private final IngestProgressTracker progress;
    private final boolean adminEnabled;

    public DashboardPageController(RuntimeStatusService runtimeStatus, StatsService stats,
            ObjectProvider<JobExplorer> jobExplorer, IngestProgressTracker progress,
            KbProperties properties) {
        this.runtimeStatus = runtimeStatus;
        this.stats = stats;
        this.jobExplorer = jobExplorer;
        this.progress = progress;
        this.adminEnabled = properties != null && properties.getAdmin() != null
                && properties.getAdmin().isEnabled();
    }

    @GetMapping(value = {"/", "/dashboard"}, produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public String dashboard() {
        RuntimeStatus status;
        try {
            status = runtimeStatus.status();
        } catch (RuntimeException e) {
            status = new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Status check failed: " + message(e)),
                    "Inspect KB_HOME/logs/kb.log and the Derby log, then retry.",
                    Map.of());
        }

        StatsService.KbStats snapshot = null;
        String statsError = null;
        try {
            snapshot = stats.stats();
        } catch (RuntimeException e) {
            statsError = message(e);
        }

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
            jobsError = message(e);
        }
        Snapshot progressSnapshot;
        try {
            progressSnapshot = progress == null ? null : progress.snapshot();
        } catch (RuntimeException e) {
            progressSnapshot = null;
        }
        return DashboardPageRenderer.render(status, snapshot, statsError, jobs, jobsError,
                progressSnapshot, adminEnabled);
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
        return execution.getId() == null ? 0L : execution.getId();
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

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
