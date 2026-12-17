package io.github.dkruempe.kb.ops;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import io.github.dkruempe.kb.admin.AdminJob;
import io.github.dkruempe.kb.admin.AdminJobRepository;
import io.github.dkruempe.kb.admin.AdminJobType;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * One read-only job history over the two stores the application already has:
 * the admin job table (retention, backup, eval, ingest triggers) and the Spring
 * Batch metadata (the {@code ingestJob} executions). Nothing is written; the
 * admin row and its linked batch execution collapse into one item, so a caller
 * does not see the same run twice.
 */
@Service
public class JobHistoryService {

    private static final int SOURCE_LIMIT = 200;
    private static final String BATCH_JOB = "ingestJob";
    private static final JsonMapper JSON = JsonMapper.builder().build();

    /**
     * @param id          stable id: the admin job id or {@code batch-<executionId>}
     * @param source      {@code admin} or {@code batch}
     * @param type        admin job type or {@code ingest}
     * @param status      lower-case unified status ({@code running}, {@code completed}, ...)
     * @param createdAt   ISO instant, nullable
     * @param startedAt   ISO instant, nullable
     * @param finishedAt  ISO instant, nullable
     * @param durationMs  wall-clock runtime, null when not finished
     * @param percent     0..100 progress
     * @param retryOf     admin job id this run retries, null when unknown
     */
    public record JobRunView(String id, String source, String type, String status,
            String createdAt, String startedAt, String finishedAt, Long durationMs,
            long processed, long total, int percent, String unit, String message, String detail,
            Long executionId, String retryOf) {

        public boolean running() {
            return "running".equals(status) || "queued".equals(status)
                    || "started".equals(status);
        }

        public boolean failed() {
            return "failed".equals(status);
        }
    }

    /**
     * @param total   items after filtering, before pagination
     * @param statuses filter values the caller may use
     * @param types    filter values the caller may use
     */
    public record History(List<JobRunView> items, long total, int limit, int offset,
            List<String> statuses, List<String> types) {

        public History {
            items = items == null ? List.of() : List.copyOf(items);
            statuses = statuses == null ? List.of() : List.copyOf(statuses);
            types = types == null ? List.of() : List.copyOf(types);
        }
    }

    private final AdminJobRepository adminJobs;
    private final ObjectProvider<JobExplorer> explorerProvider;

    public JobHistoryService(AdminJobRepository adminJobs,
            ObjectProvider<JobExplorer> explorerProvider) {
        this.adminJobs = adminJobs;
        this.explorerProvider = explorerProvider;
    }

    public History history(int limit, int offset, String status, String type) {
        int pageLimit = Math.max(1, Math.min(200, limit));
        int pageOffset = Math.max(0, offset);
        List<JobRunView> all = new ArrayList<>();
        List<AdminJob> admin = adminJobs.findRecent(SOURCE_LIMIT);
        Set<Long> linkedExecutions = new LinkedHashSet<>();
        for (AdminJob job : admin) {
            if (job.executionId() != null) {
                linkedExecutions.add(job.executionId());
            }
            all.add(fromAdmin(job));
        }
        try {
            JobExplorer explorer = explorerProvider.getIfAvailable();
            if (explorer != null) {
                all.addAll(batchRuns(explorer, linkedExecutions));
            }
        } catch (RuntimeException e) {
            // The admin history stays usable without the batch metadata.
        }
        all.sort(Comparator.comparing(JobHistoryService::sortInstant,
                Comparator.nullsLast(Comparator.reverseOrder())));
        String statusFilter = status == null || status.isBlank() ? null
                : status.strip().toLowerCase(Locale.ROOT);
        String typeFilter = type == null || type.isBlank() ? null
                : type.strip().toLowerCase(Locale.ROOT);
        List<JobRunView> filtered = all.stream()
                .filter(run -> statusFilter == null || run.status().equals(statusFilter))
                .filter(run -> typeFilter == null
                        || run.type().toLowerCase(Locale.ROOT).equals(typeFilter))
                .toList();
        int from = Math.min(pageOffset, filtered.size());
        int to = Math.min(from + pageLimit, filtered.size());
        return new History(filtered.subList(from, to), filtered.size(), pageLimit, pageOffset,
                List.of("running", "queued", "completed", "failed", "cancelled", "started",
                        "stopped", "abandoned", "unknown"),
                jobTypes(all));
    }

    /**
     * Filter values offered by the history API: every {@link AdminJobType} in
     * declaration order plus the batch run type {@code ingest}. Any additional
     * observed type is appended in sorted order so the list stays deterministic
     * and the UI can filter every run it can actually see.
     */
    static List<String> jobTypes(List<JobRunView> runs) {
        Set<String> types = new LinkedHashSet<>();
        for (AdminJobType type : AdminJobType.values()) {
            types.add(type.name().toLowerCase(Locale.ROOT));
        }
        types.add("ingest");
        Set<String> observed = new TreeSet<>();
        for (JobRunView run : runs) {
            String type = run.type() == null ? "" : run.type().toLowerCase(Locale.ROOT);
            if (!type.isBlank() && !types.contains(type)) {
                observed.add(type);
            }
        }
        types.addAll(observed);
        return List.copyOf(types);
    }

    private static List<JobRunView> batchRuns(JobExplorer explorer, Set<Long> linked) {
        List<JobInstance> instances = explorer.getJobInstances(BATCH_JOB, 0, 50);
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
        List<JobRunView> runs = new ArrayList<>();
        for (JobExecution execution : executions) {
            if (linked.contains(execution.getId())) {
                continue;
            }
            Instant started = toInstant(execution.getStartTime());
            Instant ended = toInstant(execution.getEndTime());
            Long duration = started == null || ended == null ? null
                    : Math.max(0, Duration.between(started, ended).toMillis());
            String status = execution.getStatus() == null ? "unknown"
                    : execution.getStatus().name().toLowerCase(Locale.ROOT);
            String exit = execution.getExitStatus() == null ? null
                    : execution.getExitStatus().getExitCode();
            runs.add(new JobRunView("batch-" + execution.getId(), "batch", "ingest", status,
                    iso(toInstant(execution.getCreateTime())), iso(started), iso(ended),
                    duration, 0, 0, status.equals("completed") ? 100 : 0, "documents",
                    exit, exit, execution.getId(), null));
        }
        return runs;
    }

    private static JobRunView fromAdmin(AdminJob job) {
        int percent = job.total() <= 0 ? (job.status().name().equals("COMPLETED") ? 100 : 0)
                : (int) Math.min(100, Math.round(job.processed() * 100.0 / job.total()));
        return new JobRunView(job.id(), "admin", job.type().name().toLowerCase(Locale.ROOT),
                job.status().name().toLowerCase(Locale.ROOT), iso(job.createdAt()),
                iso(job.startedAt()), iso(job.finishedAt()), durationMs(job),
                job.processed(), job.total(), percent,
                job.unit() == null || job.unit().isBlank() ? "items" : job.unit(),
                job.message(), job.detail(), job.executionId(), retryOf(job));
    }

    private static Long durationMs(AdminJob job) {
        if (job.startedAt() == null || job.finishedAt() == null) {
            return null;
        }
        return Math.max(0, Duration.between(job.startedAt(), job.finishedAt()).toMillis());
    }

    /** The admin job records a retry in its params JSON; parse it safely and ignore junk. */
    private static String retryOf(AdminJob job) {
        String params = job.paramsJson();
        if (params == null || params.isBlank()) {
            return null;
        }
        try {
            JsonNode value = JSON.readTree(params).path("retry_of");
            return value.isString() && !value.asString().isBlank() ? value.asString() : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Instant sortInstant(JobRunView run) {
        return parse(run.startedAt()) != null ? parse(run.startedAt()) : parse(run.createdAt());
    }

    private static Instant parse(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String iso(Instant instant) {
        return instant == null ? null : instant.toString();
    }

    private static Instant toInstant(LocalDateTime time) {
        return time == null ? null : time.toInstant(ZoneOffset.UTC);
    }
}
