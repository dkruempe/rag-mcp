package org.example.kb.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.example.kb.config.KbProperties;
import org.example.kb.eval.EvalReport;
import org.example.kb.eval.EvalRunner;
import org.example.kb.index.IndexMaintenanceService;
import org.example.kb.ingest.preflight.PreflightReport;
import org.example.kb.ingest.preflight.PreflightService;
import org.example.kb.mcp.AdminIngestService;
import org.example.kb.ops.BackupService;
import org.example.kb.progress.IngestProgressTracker;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SkippedItemRepository;
import org.example.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Single writer for all web-triggered administration tasks. Mutating jobs are
 * serialized; the running Spring Batch administration job and the web UI share
 * the same JVM, database and index.
 */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminJobService {

    private static final Logger log = LoggerFactory.getLogger(AdminJobService.class);
    private static final int RECENT_LIMIT = 50;

    private final AdminJobRepository jobs;
    private final AdminAudit audit;
    private final ObjectProvider<AdminIngestService> ingest;
    private final IndexMaintenanceService maintenance;
    private final BackupService backups;
    private final EvalRunner evals;
    private final PreflightService preflight;
    private final SourceRepository sources;
    private final DocumentRepository documents;
    private final SkippedItemRepository skippedItems;
    private final IngestProgressTracker progress;
    private final JobExplorer jobExplorer;
    private final ObjectProvider<JobOperator> jobOperator;
    private final KbProperties properties;
    private final ObjectMapper mapper = new ObjectMapper();

    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, JobState> active = new ConcurrentHashMap<>();
    private final AtomicReference<String> activeId = new AtomicReference<>();

    public AdminJobService(AdminJobRepository jobs, AdminAudit audit, ObjectProvider<AdminIngestService> ingest,
            IndexMaintenanceService maintenance, BackupService backups, EvalRunner evals,
            PreflightService preflight, SourceRepository sources, DocumentRepository documents,
            SkippedItemRepository skippedItems, IngestProgressTracker progress,
            JobExplorer jobExplorer, ObjectProvider<JobOperator> jobOperator,
            KbProperties properties) {
        this.jobs = jobs;
        this.audit = audit;
        this.ingest = ingest;
        this.maintenance = maintenance;
        this.backups = backups;
        this.evals = evals;
        this.preflight = preflight;
        this.sources = sources;
        this.documents = documents;
        this.skippedItems = skippedItems;
        this.progress = progress;
        this.jobExplorer = jobExplorer;
        this.jobOperator = jobOperator;
        this.properties = properties;
    }

    @jakarta.annotation.PreDestroy
    public void close() {
        executor.shutdownNow();
    }

    public AdminJob start(AdminJobType type, Map<String, String> params, String createdBy) {
        Map<String, String> safeParams = params == null ? Map.of() : Map.copyOf(params);
        String id = UUID.randomUUID().toString();
        String owner = createdBy == null || createdBy.isBlank() ? "admin" : createdBy;
        if (!activeId.compareAndSet(null, id)) {
            throw new AdminJobConflictException("Another admin job is already running: "
                    + activeId.get());
        }
        JobState state = new JobState(id, type, json(safeParams), owner);
        active.put(id, state);
        try {
            jobs.save(state.snapshot());
        } catch (RuntimeException e) {
            active.remove(id);
            activeId.compareAndSet(id, null);
            throw e;
        }
        try {
            Future<?> future = executor.submit(() -> execute(state, safeParams));
            state.future = future;
        } catch (RuntimeException e) {
            state.failed("Cannot start job: " + e.getMessage());
            active.remove(id);
            activeId.compareAndSet(id, null);
            jobs.save(state.snapshot());
            throw e;
        }
        audit.record(owner, "job.start", type.name(), "STARTED");
        return state.snapshot();
    }

    public List<AdminJob> recent() {
        List<AdminJob> result = new ArrayList<>();
        for (JobState state : active.values()) {
            syncProgress(state);
            result.add(state.snapshot());
        }
        for (AdminJob job : jobs.findRecent(RECENT_LIMIT)) {
            if (result.stream().noneMatch(activeJob -> activeJob.id().equals(job.id()))) {
                result.add(job);
            }
        }
        result.sort(Comparator.comparing(AdminJob::createdAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return result.size() > RECENT_LIMIT ? result.subList(0, RECENT_LIMIT) : result;
    }

    public AdminJob get(String id) {
        JobState state = active.get(id);
        if (state != null) {
            syncProgress(state);
            return state.snapshot();
        }
        return jobs.findById(id).orElse(null);
    }

    public AdminJob cancel(String id, String user) {
        JobState state = active.get(id);
        if (state == null) {
            return null;
        }
        synchronized (state) {
            if (!state.status.running()) {
                return state.snapshot();
            }
            state.cancelRequested = true;
            state.message = "Cancellation requested";
        }
        Future<?> future = state.future;
        if (future != null) {
            future.cancel(true);
        }
        Long executionId = state.executionId;
        JobOperator operator = jobOperator.getIfAvailable();
        if (executionId != null && operator != null) {
            try {
                operator.stop(executionId);
            } catch (Exception e) {
                log.debug("Cannot stop batch execution {}: {}", executionId, e.getMessage());
            }
        }
        state.cancelled();
        synchronized (state) {
            if (state.startedAt == null) {
                // The future was cancelled before it started; no finally block
                // will clear the active slot.
                active.remove(id);
                activeId.compareAndSet(id, null);
                try {
                    jobs.save(state.snapshot());
                } catch (RuntimeException e) {
                    log.warn("Cannot persist cancelled admin job {}: {}", id, e.getMessage());
                }
            }
        }
        audit.record(user, "job.cancel", id, "CANCELLED");
        return state.snapshot();
    }

    public AdminJob retry(String id, String createdBy) {
        AdminJob previous = get(id);
        if (previous == null) {
            return null;
        }
        Map<String, String> params = parse(previous.paramsJson());
        AdminJobType type = previous.type();
        if (type == AdminJobType.SOURCE_TEST) {
            type = AdminJobType.PREFLIGHT;
        }
        return start(type, params, createdBy);
    }

    private void execute(JobState state, Map<String, String> params) {
        try {
            if (!state.started()) {
                return;
            }
            switch (state.type) {
                case INGEST -> runIngest(state, params);
                case REBUILD_INDEX -> runRebuild(state);
                case BACKUP -> runBackup(state);
                case EVAL -> runEval(state, params);
                case RETRY_FAILED -> runRetryFailed(state, params);
                case PREFLIGHT, PREVIEW, SOURCE_TEST -> runPreflight(state, params);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            state.cancelled();
        } catch (Exception e) {
            if (state.cancelRequested) {
                state.cancelled();
            } else {
                log.warn("Admin job {} ({}) failed: {}", state.id, state.type, e.getMessage());
                state.failed(safeMessage(e));
            }
        } finally {
            state.finished();
            try {
                jobs.save(state.snapshot());
            } catch (RuntimeException e) {
                log.warn("Cannot persist admin job {}: {}", state.id, e.getMessage());
            }
            active.remove(state.id);
            activeId.compareAndSet(state.id, null);
        }
    }

    private void runIngest(JobState state, Map<String, String> params) throws InterruptedException {
        AdminIngestService service = ingest.getIfAvailable();
        if (service == null) {
            throw new IllegalStateException("Admin ingestion is not available");
        }
        String source = blankToNull(params.get("source"));
        boolean fullRescan = Boolean.parseBoolean(params.getOrDefault("fullRescan", "false"));
        AdminIngestService.IngestLaunch launch = service.launch(
                source, fullRescan, "admin:" + state.createdBy);
        state.executionId = launch.executionId();
        state.message = "Ingest started";
        while (true) {
            if (state.cancelRequested) {
                stopBatch(state.executionId);
                state.cancelled();
                return;
            }
            JobExecution execution = jobExplorer.getJobExecution(launch.executionId());
            syncProgress(state);
            if (execution != null && !execution.getStatus().isRunning()) {
                if (execution.getStatus() == BatchStatus.COMPLETED) {
                    state.completed("Ingest completed");
                } else {
                    state.failed("Ingest ended with status " + execution.getStatus());
                }
                return;
            }
            Thread.sleep(1000);
        }
    }

    private void stopBatch(Long executionId) {
        JobOperator operator = jobOperator.getIfAvailable();
        if (executionId != null && operator != null) {
            try {
                operator.stop(executionId);
            } catch (Exception e) {
                log.debug("Cannot stop batch execution {}: {}", executionId, e.getMessage());
            }
        }
    }

    private void runRebuild(JobState state) throws IOException {
        state.message = "Rebuilding index";
        long chunks = maintenance.rebuild();
        state.completed("Index rebuilt (" + chunks + " chunks)");
    }

    private void runBackup(JobState state) throws IOException {
        state.message = "Creating backup";
        String target = backups.backup(null);
        state.detail = target;
        state.completed("Backup written to " + target);
    }

    private void runEval(JobState state, Map<String, String> params) throws IOException {
        Path file = evalFile(params.get("file"));
        String mode = params.getOrDefault("mode", "hybrid");
        int topK = parsePositive(params.get("topK"), 10);
        boolean diagnostics = Boolean.parseBoolean(params.getOrDefault("diagnostics", "false"));

        KbProperties.Eval eval = properties.getEval();
        String oldMode = eval.getMode();
        int oldTopK = eval.getTopK();
        boolean oldDiagnostics = eval.isDiagnostics();
        String oldOutput = eval.getOutputDir();
        Path output = Path.of(properties.getHome(), "eval", "admin-" + state.id);
        eval.setMode(mode);
        eval.setTopK(topK);
        eval.setDiagnostics(diagnostics);
        eval.setOutputDir(output.toString());
        state.message = "Running evaluation";
        try {
            EvalReport report = evals.runAndWrite(file);
            state.completed(String.format(java.util.Locale.ROOT,
                    "Recall@%d %.3f, MRR %.3f", report.topK(), report.recallAtK(),
                    report.mrrAtK()));
            state.detail = output.toString();
        } finally {
            eval.setMode(oldMode);
            eval.setTopK(oldTopK);
            eval.setDiagnostics(oldDiagnostics);
            eval.setOutputDir(oldOutput);
        }
    }

    private void runRetryFailed(JobState state, Map<String, String> params) {
        String source = blankToNull(params.get("source"));
        Long sourceId = null;
        if (source != null) {
            sourceId = sources.findByName(source)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + source))
                    .id();
        }
        state.message = "Resetting failed documents";
        int reset = documents.resetFailed(sourceId);
        int resolved = skippedItems.markResolved(sourceId);
        state.completed(reset + " document(s) reset, " + resolved + " skipped item(s) resolved");
    }

    private void runPreflight(JobState state, Map<String, String> params) {
        String source = blankToNull(params.get("source"));
        int limit = parsePositive(params.get("limit"), 5);
        int previewChunks = state.type == AdminJobType.PREVIEW
                ? parsePositive(params.get("previewChunks"), 3) : 0;
        state.message = "Inspecting sources";
        PreflightReport report = preflight.inspect(source, limit, previewChunks);
        state.processed = report.candidatesInspected();
        state.total = report.candidatesDiscovered();
        state.unit = "documents";
        state.completed(report.documentsOk() + " ok, " + report.documentsErrors()
                + " errors, " + report.chunks() + " chunks");
        state.detail = "candidates=" + report.candidatesDiscovered()
                + " inspected=" + report.candidatesInspected()
                + " chunks=" + report.chunks();
    }

    private void syncProgress(JobState state) {
        if (state.type != AdminJobType.INGEST && state.type != AdminJobType.REBUILD_INDEX) {
            return;
        }
        IngestProgressTracker.Snapshot snapshot = progress.snapshot();
        if (snapshot != null && snapshot.running()) {
            state.processed = snapshot.processed();
            state.total = snapshot.total();
            state.unit = snapshot.unit();
            state.ratePerSecond = snapshot.ratePerSecond();
            state.etaSeconds = snapshot.etaSeconds();
            if (snapshot.message() != null && !snapshot.message().isBlank()) {
                state.message = snapshot.message();
            }
        }
    }

    private Path evalFile(String file) {
        String name = file == null || file.isBlank() ? "questions.yaml" : file.strip();
        if (name.contains("/") || name.contains("\\") || name.contains("..")) {
            throw new IllegalArgumentException("Invalid eval name");
        }
        Path home = Path.of(properties.getHome()).toAbsolutePath().normalize()
                .resolve("eval").resolve(name);
        if (Files.isRegularFile(home)) {
            return home;
        }
        Path dev = Path.of("src/test/resources/eval").resolve(name).toAbsolutePath().normalize();
        if (Files.isRegularFile(dev)) {
            return dev;
        }
        ClassPathResource bundled = new ClassPathResource("eval/" + name);
        if (bundled.exists()) {
            try (var input = bundled.getInputStream()) {
                Files.createDirectories(home.getParent());
                Files.copy(input, home, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                return home;
            } catch (IOException e) {
                throw new IllegalArgumentException("Cannot prepare eval set: " + name, e);
            }
        }
        throw new IllegalArgumentException("Unknown eval set: " + name);
    }

    private String json(Map<String, String> params) {
        try {
            return mapper.writeValueAsString(params);
        } catch (JsonProcessingException e) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> parse(String json) {
        try {
            return json == null || json.isBlank() ? Map.of()
                    : mapper.readValue(json, Map.class);
        } catch (JsonProcessingException e) {
            return Map.of();
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static int parsePositive(String value, int fallback) {
        try {
            int parsed = Integer.parseInt(value);
            return parsed > 0 ? parsed : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String safeMessage(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank()
                ? e.getClass().getSimpleName() : message;
    }

    private static final class JobState {

        private final String id;
        private final AdminJobType type;
        private final String paramsJson;
        private final String createdBy;
        private final Instant createdAt = Instant.now();
        private AdminJobStatus status = AdminJobStatus.QUEUED;
        private Instant startedAt;
        private Instant finishedAt;
        private Long executionId;
        private long processed;
        private long total;
        private String unit = "items";
        private double ratePerSecond;
        private Long etaSeconds;
        private String message = "Queued";
        private String detail;
        private boolean cancelRequested;
        private Future<?> future;

        private JobState(String id, AdminJobType type, String paramsJson, String createdBy) {
            this.id = id;
            this.type = type;
            this.paramsJson = paramsJson;
            this.createdBy = createdBy;
        }

        private synchronized boolean started() {
            if (cancelRequested) {
                status = AdminJobStatus.CANCELLED;
                finishedAt = Instant.now();
                return false;
            }
            status = AdminJobStatus.RUNNING;
            startedAt = Instant.now();
            message = "Running";
            return true;
        }

        private synchronized void completed(String text) {
            if (!cancelRequested) {
                status = AdminJobStatus.COMPLETED;
                message = text;
            }
            finishedAt = Instant.now();
        }

        private synchronized void failed(String text) {
            if (!cancelRequested) {
                status = AdminJobStatus.FAILED;
                message = text;
            }
            finishedAt = Instant.now();
        }

        private synchronized void cancelled() {
            status = AdminJobStatus.CANCELLED;
            message = "Cancelled";
            finishedAt = Instant.now();
        }

        private synchronized void finished() {
            if (finishedAt == null) {
                finishedAt = Instant.now();
            }
        }

        private synchronized AdminJob snapshot() {
            return new AdminJob(id, type, status, paramsJson, message, createdBy,
                    createdAt, startedAt, finishedAt, executionId, processed, total,
                    unit, ratePerSecond, etaSeconds, detail);
        }
    }
}
