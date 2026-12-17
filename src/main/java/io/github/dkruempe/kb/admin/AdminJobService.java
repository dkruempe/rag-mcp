package io.github.dkruempe.kb.admin;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.ObjectMapper;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.eval.EvalReport;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.index.IndexMaintenanceService;
import io.github.dkruempe.kb.ingest.preflight.PreflightPrinter;
import io.github.dkruempe.kb.ingest.preflight.PreflightReport;
import io.github.dkruempe.kb.ingest.preflight.PreflightService;
import io.github.dkruempe.kb.mcp.AdminIngestService;
import io.github.dkruempe.kb.ops.BackupService;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.explore.JobExplorer;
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
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Pattern;

/**
 * Single writer for all web-triggered administration tasks. Mutating jobs are
 * serialized; the running Spring Batch administration job and the web UI share
 * the same JVM, database and index.
 *
 * <p>Only the parameters in {@link #PARAMETERS} are accepted for a job type.
 * Everything else (CSRF tokens, accidental password fields, unknown form
 * fields) is dropped before a job is persisted or run. This keeps
 * {@code admin_job.params_json} free of secrets and means {@code retry} can
 * only ever replay parameters that the type explicitly understands.</p>
 *
 * <p>Progress is copied from {@link IngestProgressTracker} for {@code INGEST}
 * (matching Spring Batch execution id) and {@code REBUILD_INDEX} (the tracker
 * run started by this job). Other types report a state message and, where
 * useful, a detail string; they do not have byte/file-level counters.</p>
 *
 * <p>Cancellation is cooperative. Batch ingest is stopped through
 * {@link JobOperator}; the index rebuild checks the thread interrupt flag.
 * Backup, eval, preflight/preview and retry-failed cannot be aborted in the
 * middle of a unit of work: they are marked {@code CANCELLED} immediately, keep
 * the active slot until the operation returns, and their completion is not
 * allowed to overwrite the cancelled status.</p>
 */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminJobService {

    private static final Logger log = LoggerFactory.getLogger(AdminJobService.class);
    private static final int RECENT_LIMIT = 50;
    /** Parameter allowlist per job type; also the retry allowlist. */
    private static final Map<AdminJobType, Set<String>> PARAMETERS = Map.of(
            AdminJobType.INGEST, Set.of("source", "fullRescan"),
            AdminJobType.REBUILD_INDEX, Set.of(),
            AdminJobType.BACKUP, Set.of(),
            AdminJobType.EVAL, Set.of("file", "mode", "topK", "diagnostics"),
            AdminJobType.RETRY_FAILED, Set.of("source"),
            AdminJobType.PREFLIGHT, Set.of("source", "limit"),
            AdminJobType.PREVIEW, Set.of("source", "limit", "previewChunks"),
            AdminJobType.SOURCE_TEST, Set.of("source", "limit", "previewChunks"),
            AdminJobType.DOCUMENT_STATUS, Set.of("document", "enabled"),
            AdminJobType.OPTIMIZE, Set.of("runId"));
    /**
     * Hard cap per value. Four keys at 256 chars stay below params_json's
     * VARCHAR(4000) limit even after JSON escaping; real values (source name,
     * file name, mode, numeric flags) are far shorter.
     */
    private static final int MAX_PARAM_LENGTH = 256;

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
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private org.springframework.beans.factory.ObjectProvider<RankingOptimizer> optimizerProvider;
    private MaintenanceGuard maintenanceGuard = new MaintenanceGuard();
    private final ObjectMapper mapper = new ObjectMapper();

    private final ExecutorService executor;
    private final Map<String, JobState> active = new ConcurrentHashMap<>();
    private final AtomicReference<String> activeId = new AtomicReference<>();

    @org.springframework.beans.factory.annotation.Autowired
    public AdminJobService(AdminJobRepository jobs, AdminAudit audit, ObjectProvider<AdminIngestService> ingest,
            IndexMaintenanceService maintenance, BackupService backups, EvalRunner evals,
            PreflightService preflight, SourceRepository sources, DocumentRepository documents,
            SkippedItemRepository skippedItems, IngestProgressTracker progress,
            JobExplorer jobExplorer, ObjectProvider<JobOperator> jobOperator,
            KbProperties properties) {
        this(jobs, audit, ingest, maintenance, backups, evals, preflight, sources, documents,
                skippedItems, progress, jobExplorer, jobOperator, properties,
                Executors.newVirtualThreadPerTaskExecutor());
    }

    /** Visible for tests that need deterministic worker scheduling. */
    AdminJobService(AdminJobRepository jobs, AdminAudit audit, ObjectProvider<AdminIngestService> ingest,
            IndexMaintenanceService maintenance, BackupService backups, EvalRunner evals,
            PreflightService preflight, SourceRepository sources, DocumentRepository documents,
            SkippedItemRepository skippedItems, IngestProgressTracker progress,
            JobExplorer jobExplorer, ObjectProvider<JobOperator> jobOperator,
            KbProperties properties, ExecutorService executor) {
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
        this.executor = executor;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setMaintenanceGuard(MaintenanceGuard maintenanceGuard) {
        if (maintenanceGuard != null) {
            this.maintenanceGuard = maintenanceGuard;
        }
    }

    @jakarta.annotation.PreDestroy
    public void close() {
        executor.shutdownNow();
    }

    /** True while any admin job holds the single-job slot. */
    public boolean isBusy() {
        return activeId.get() != null;
    }

    public AdminJob start(AdminJobType type, Map<String, String> params, String createdBy) {
        if (type == null) {
            throw new IllegalArgumentException("Job type is required");
        }
        Map<String, String> safeParams = safeParameters(type, params);
        String id = UUID.randomUUID().toString();
        String owner = createdBy == null || createdBy.isBlank() ? "admin" : createdBy;
        if (!activeId.compareAndSet(null, id)) {
            throw new AdminJobConflictException("Another admin job is already running: "
                    + activeId.get());
        }
        AdminIngestService ingestService = ingest.getIfAvailable();
        if (ingestService != null && ingestService.isRunning()) {
            activeId.compareAndSet(id, null);
            throw new AdminJobConflictException("An ingest job is already running; wait for it to finish.");
        }
        String leaseOwner = "admin-job:" + id;
        if (!maintenanceGuard.tryAcquireExclusive(leaseOwner)) {
            activeId.compareAndSet(id, null);
            throw new AdminJobConflictException("Another job is already running: "
                    + maintenanceGuard.exclusiveOwner());
        }
        JobState state = new JobState(id, type, json(safeParams), owner);
        active.put(id, state);
        try {
            jobs.save(state.snapshot());
        } catch (RuntimeException e) {
            active.remove(id);
            activeId.compareAndSet(id, null);
            maintenanceGuard.releaseExclusive(leaseOwner);
            throw e;
        }
        try {
            Future<?> future = executor.submit(() -> execute(state, safeParams));
            state.future(future);
        } catch (RuntimeException e) {
            state.failed("Cannot start job: " + e.getMessage());
            active.remove(id);
            activeId.compareAndSet(id, null);
            maintenanceGuard.releaseExclusive(leaseOwner);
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
            return cancelPersisted(id, user);
        }
        if (!state.requestCancel()) {
            return state.snapshot();
        }
        Future<?> future = state.future();
        if (future != null) {
            future.cancel(true);
        }
        Long executionId = state.executionId();
        JobOperator operator = jobOperator.getIfAvailable();
        if (executionId != null && operator != null) {
            try {
                operator.stop(executionId);
            } catch (Exception e) {
                log.debug("Cannot stop batch execution {}: {}", executionId, e.getMessage());
            }
        }
        state.cancelled(state.type == AdminJobType.BACKUP || state.type == AdminJobType.EVAL
                ? "Cancelled; the current backup/evaluation step may still finish"
                : "Cancelled");
        synchronized (state) {
            if (state.startedAt == null) {
                // The future was cancelled before it started; no finally block
                // will clear the active slot.
                active.remove(id);
                activeId.compareAndSet(id, null);
                maintenanceGuard.releaseExclusive("admin-job:" + id);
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

    /**
     * Cancels a job that is only known from the history table. This happens
     * after an unclean shutdown: the owning process is gone, no active state
     * exists, but the row still says QUEUED/RUNNING. Without this fallback such
     * a job could never leave the running state and would look active forever.
     */
    private AdminJob cancelPersisted(String id, String user) {
        AdminJob persisted = jobs.findById(id).orElse(null);
        if (persisted == null || !persisted.running()) {
            return persisted;
        }
        AdminJob cancelled = new AdminJob(persisted.id(), persisted.type(),
                AdminJobStatus.CANCELLED, persisted.paramsJson(), "Cancelled", persisted.createdBy(),
                persisted.createdAt(), persisted.startedAt(), Instant.now(),
                persisted.executionId(), persisted.processed(), persisted.total(), persisted.unit(),
                persisted.ratePerSecond(), persisted.etaSeconds(), persisted.detail());
        try {
            jobs.save(cancelled);
        } catch (RuntimeException e) {
            log.warn("Cannot persist cancelled admin job {}: {}", id, e.getMessage());
            return persisted;
        }
        audit.record(user, "job.cancel", id, "CANCELLED");
        return cancelled;
    }

    public AdminJob retry(String id, String createdBy) {
        AdminJob previous = get(id);
        if (previous == null) {
            return null;
        }
        // Reparse as strings; start() re-applies the type-specific allowlist, so
        // retry can never replay keys that a newer binary no longer accepts.
        Map<String, String> params = parse(previous.paramsJson());
        return start(previous.type(), params, createdBy);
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
                case DOCUMENT_STATUS -> runDocumentStatus(state, params);
                case OPTIMIZE -> runOptimize(state, params);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            // An interrupt can arrive while the batch id is not yet visible to
            // the cancelling thread, so stop the execution here as well.
            stopBatch(state.executionId());
            state.cancelled();
        } catch (Exception e) {
            if (state.hasCancelRequested()) {
                state.cancelled();
            } else {
                log.warn("Admin job {} ({}) failed: {}", state.id, state.type, e.getMessage());
                state.failed(safeMessage(e));
            }
        } finally {
            state.finished();
            AdminJob snapshot = state.snapshot();
            try {
                jobs.save(snapshot);
            } catch (RuntimeException e) {
                log.warn("Cannot persist admin job {}: {}", state.id, e.getMessage());
            }
            audit.record(state.createdBy, "job.finish",
                    state.type.name() + ":" + state.id, snapshot.status().name());
            active.remove(state.id);
            activeId.compareAndSet(state.id, null);
            maintenanceGuard.releaseExclusive("admin-job:" + state.id);
        }
    }

    private void runIngest(JobState state, Map<String, String> params) throws InterruptedException {
        AdminIngestService service = ingest.getIfAvailable();
        if (service == null) {
            throw new IllegalStateException("Admin ingestion is not available");
        }
        String source = blankToNull(params.get("source"));
        boolean fullRescan = Boolean.parseBoolean(params.getOrDefault("fullRescan", "false"));
        AdminIngestService.IngestLaunch launch;
        maintenanceGuard.enterOwnedScope("admin-job:" + state.id);
        try {
            launch = service.launch(source, fullRescan, "admin:" + state.createdBy);
        } finally {
            maintenanceGuard.exitOwnedScope();
        }
        state.executionId(launch.executionId());
        state.message("Ingest started");
        while (true) {
            if (state.hasCancelRequested()) {
                stopBatch(state.executionId());
                state.cancelled();
                return;
            }
            JobExecution execution = jobExplorer.getJobExecution(launch.executionId());
            if (execution == null) {
                // launch() only returns once the execution row exists; a missing
                // row means the history is unusable. Fail instead of polling
                // forever and holding the single-job slot.
                state.failed("Batch execution " + launch.executionId() + " not found");
                return;
            }
            syncProgress(state);
            if (!execution.getStatus().isRunning()) {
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
        state.message("Rebuilding index");
        long chunks = maintenance.rebuild();
        state.completed("Index rebuilt (" + chunks + " chunks)");
    }

    private void runBackup(JobState state) throws IOException {
        state.message("Creating backup");
        String target = backups.backup(BackupService.backupTarget(properties));
        state.detail(target);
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
        state.message("Running evaluation");
        try {
            EvalReport report = evals.runAndWrite(file,
                    (completed, total) -> state.progress(completed, total, "questions"));
            state.completed(String.format(java.util.Locale.ROOT,
                    "Recall@%d %.3f, MRR %.3f", report.topK(), report.recallAtK(),
                    report.mrrAtK()));
            state.detail(output.toString());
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
        state.message("Resetting failed documents");
        int reset = documents.resetFailed(sourceId);
        int resolved = skippedItems.markResolved(sourceId);
        state.completed(reset + " document(s) reset, " + resolved + " skipped item(s) resolved");
    }

    private void runOptimize(JobState state, Map<String, String> params) throws IOException {
        String runId = params.get("runId");
        if (runId == null || runId.isBlank()) {
            throw new IllegalArgumentException("runId is required");
        }
        RankingOptimizer optimizer = optimizerProvider == null
                ? null : optimizerProvider.getIfAvailable();
        try {
            if (optimizer == null) {
                throw new IllegalStateException("Optimizer is not available");
            }
            optimizer.run(runId, (completed, total, message) -> {
                state.message(message);
                state.progress(completed, total, "candidates");
            }, state::hasCancelRequested);
            state.completed("Optimization finished");
        } catch (RuntimeException | IOException e) {
            optimizer.fail(runId, "Optimizer failed: " + e.getMessage());
            throw e;
        } finally {
            maintenanceGuard.finishOptimization();
        }
    }

    private void runPreflight(JobState state, Map<String, String> params) {
        String source = blankToNull(params.get("source"));
        int limit = parsePositive(params.get("limit"), 5);
        // SOURCE_TEST is the admin UI's "Test" action: it defaults to previews
        // so the job page shows discovered documents and chunk previews.
        int previewChunks = state.type == AdminJobType.PREVIEW
                ? parsePositive(params.get("previewChunks"), 3)
                : state.type == AdminJobType.SOURCE_TEST
                        ? parsePositive(params.get("previewChunks"), 0) : 0;
        state.message("Inspecting sources");
        PreflightReport report = preflight.inspect(source, limit, previewChunks);
        // A preflight inspects at most `limit` candidates per source. The
        // discovered candidates are deliberately not the job's work total:
        // using them would leave a finished sample at e.g. 5/44 = 11 %.
        int inspected = report.candidatesInspected();
        int discovered = report.candidatesDiscovered();
        state.progress(inspected, inspected, "documents");
        String sample = discovered > inspected
                ? " (sample " + inspected + "/" + discovered + ")" : "";
        state.completed(report.documentsOk() + " ok, " + report.documentsErrors()
                + " errors, " + report.chunks() + " chunks" + sample);
        String detail = String.join("\n", PreflightPrinter.lines(report, previewChunks > 0));
        state.detail(detail.isBlank()
                ? "candidates=" + report.candidatesDiscovered()
                        + " inspected=" + report.candidatesInspected()
                        + " chunks=" + report.chunks()
                : truncate(detail, 1900));
    }

    private void runDocumentStatus(JobState state, Map<String, String> params) throws IOException {
        long documentId;
        try {
            documentId = Long.parseLong(params.getOrDefault("document", ""));
        } catch (NumberFormatException e) {
            throw new IllegalArgumentException("Invalid document id");
        }
        boolean enabled = Boolean.parseBoolean(params.getOrDefault("enabled", "false"));
        DocumentRecord document = documents.findById(documentId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown document: " + documentId));
        DocumentStatus expected = enabled ? DocumentStatus.DISABLED : DocumentStatus.ACTIVE;
        if (document.status() != expected) {
            throw new IllegalArgumentException("Document " + documentId + " is "
                    + document.status() + "; only " + expected + " documents can be "
                    + (enabled ? "enabled" : "disabled"));
        }
        Instant now = Instant.now();
        long rev = documents.nextRev();
        if (enabled) {
            documents.markActive(documentId, rev, now);
        } else {
            documents.markDisabled(documentId, rev, now);
        }
        state.message(enabled ? "Enabling document" : "Disabling document");
        int chunks = maintenance.catchUp();
        state.completed("Document " + (enabled ? "enabled" : "disabled")
                + " (" + chunks + " chunk(s) indexed)");
        state.detail(document.title());
    }

    private void syncProgress(JobState state) {
        if (state.type != AdminJobType.INGEST && state.type != AdminJobType.REBUILD_INDEX) {
            return;
        }
        // A late snapshot must never overwrite the terminal message/status: the
        // tracker can still report RUNNING for a moment after the job returned.
        if (!state.isRunning()) {
            return;
        }
        IngestProgressTracker.Snapshot snapshot = progress.snapshot();
        if (snapshot == null || !snapshot.running()) {
            return;
        }
        state.applyProgress(snapshot);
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

    /**
     * Keeps only parameters that the job type understands. Unknown keys are
     * dropped silently rather than rejected: HTML forms always submit at least
     * the CSRF token, and older clients may still send retired fields. Values
     * are stripped and length-capped so a request cannot overflow params_json.
     */
    static Map<String, String> safeParameters(AdminJobType type, Map<String, String> params) {
        if (type == null || params == null || params.isEmpty()) {
            return Map.of();
        }
        Set<String> allowed = PARAMETERS.getOrDefault(type, Set.of());
        if (allowed.isEmpty()) {
            return Map.of();
        }
        Map<String, String> safe = new LinkedHashMap<>();
        for (String key : allowed) {
            String value = params.get(key);
            if (value == null) {
                continue;
            }
            String cleaned = value.strip();
            if (cleaned.length() > MAX_PARAM_LENGTH) {
                cleaned = cleaned.substring(0, MAX_PARAM_LENGTH);
            }
            safe.put(key, cleaned);
        }
        return safe;
    }

    private String json(Map<String, String> params) {
        try {
            return mapper.writeValueAsString(params);
        } catch (JacksonException e) {
            return "{}";
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, String> parse(String json) {
        try {
            return json == null || json.isBlank() ? Map.of()
                    : mapper.readValue(json, Map.class);
        } catch (JacksonException e) {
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

    private static String truncate(String value, int max) {
        return value.length() <= max ? value : value.substring(0, max - 3) + "...";
    }

    private static String safeMessage(Exception e) {
        String message = e.getMessage();
        String safe = message == null || message.isBlank()
                ? e.getClass().getSimpleName() : message;
        return safe.length() <= 900 ? safe : safe.substring(0, 897) + "...";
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

        /** Returns false when the job is already finished. */
        private synchronized boolean requestCancel() {
            if (!status.running()) {
                return false;
            }
            cancelRequested = true;
            message = "Cancellation requested";
            return true;
        }

        private synchronized boolean hasCancelRequested() {
            return cancelRequested;
        }

        /** True while the job may still accept progress updates. */
        private synchronized boolean isRunning() {
            return status.running();
        }

        private synchronized Future<?> future() {
            return future;
        }

        private synchronized void future(Future<?> value) {
            future = value;
        }

        private synchronized Long executionId() {
            return executionId;
        }

        private synchronized void executionId(Long value) {
            executionId = value;
        }

        private synchronized void message(String text) {
            message = text;
        }

        private synchronized void detail(String text) {
            detail = text;
        }

        private synchronized void progress(long done, long size, String progressUnit) {
            processed = done;
            total = size;
            unit = progressUnit;
        }

        /**
         * Copies a progress snapshot only when it belongs to this job: an ingest
         * by execution id, a rebuild by a rebuild-phase tracker run that started
         * after this job. Without the check an unrelated batch run or the
         * startup catch-up would be shown as this job's progress.
         */
        private synchronized void applyProgress(IngestProgressTracker.Snapshot snapshot) {
            if (type == AdminJobType.INGEST) {
                if (executionId == null || snapshot.jobId() == null
                        || !executionId.equals(snapshot.jobId())) {
                    return;
                }
            } else if (type == AdminJobType.REBUILD_INDEX) {
                if (snapshot.jobId() != null || startedAt == null
                        || snapshot.startedAt() == null
                        || snapshot.startedAt().isBefore(startedAt)) {
                    return;
                }
            } else {
                return;
            }
            processed = snapshot.processed();
            total = snapshot.total();
            unit = snapshot.unit();
            ratePerSecond = snapshot.ratePerSecond();
            etaSeconds = snapshot.etaSeconds();
            if (snapshot.message() != null && !snapshot.message().isBlank()) {
                message = snapshot.message();
            }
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
            if (status == AdminJobStatus.CANCELLED && message != null && !message.isBlank()) {
                finishedAt = Instant.now();
                return;
            }
            cancelled("Cancelled");
        }

        private synchronized void cancelled(String text) {
            status = AdminJobStatus.CANCELLED;
            message = text;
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
