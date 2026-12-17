package io.github.dkruempe.kb.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CountDownLatch;

import io.github.dkruempe.kb.domain.DuplicateTitleGroup;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.eval.EvalReport;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.eval.PassageRerankEvaluator;
import io.github.dkruempe.kb.eval.PiSampleReport;
import io.github.dkruempe.kb.eval.RerankFormatEvaluator;
import io.github.dkruempe.kb.eval.RerankFormatEvaluator.FormatMetrics;
import io.github.dkruempe.kb.eval.RerankFormatEvaluator.RerankFormatReport;
import io.github.dkruempe.kb.index.IndexMaintenanceService;
import io.github.dkruempe.kb.ingest.batch.IngestDigestListener;
import io.github.dkruempe.kb.ingest.preflight.PreflightPrinter;
import io.github.dkruempe.kb.ingest.preflight.PreflightReport;
import io.github.dkruempe.kb.ingest.preflight.PreflightService;
import io.github.dkruempe.kb.ingest.preflight.PreflightSourceException;
import io.github.dkruempe.kb.onboarding.OnboardingCli;
import io.github.dkruempe.kb.ops.BackupService;
import io.github.dkruempe.kb.ops.LoadTestReport;
import io.github.dkruempe.kb.ops.LoadTestRunner;
import io.github.dkruempe.kb.ops.DuplicateReport;
import io.github.dkruempe.kb.ops.SnapshotService;
import io.github.dkruempe.kb.ops.SuspiciousTextLint;
import io.github.dkruempe.kb.progress.BatchProgressServer;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;

/**
 * Dispatch for
 * {@code --kb.mode=batch|rebuild-index|backup|eval|rerank-eval|passage-eval|pi-sample|
 * pi-report|load-test|duplicate-report|stdio|status|doctor|retry-failed|preflight|preview}.
 * Web mode (serve) never enters this class.
 */
@Component
public class ModeRunner {

    private static final Logger log = LoggerFactory.getLogger(ModeRunner.class);

    private final JobLauncher jobLauncher;
    private final Job ingestJob;
    private final KbProperties properties;
    private final IndexMaintenanceService maintenance;
    private final BackupService backupService;
    private final SnapshotService snapshots;
    private final EvalRunner evalRunner;
    private final RerankFormatEvaluator rerankFormatEvaluator;
    private final PassageRerankEvaluator passageRerankEvaluator;
    private final io.github.dkruempe.kb.eval.PiSampler piSampler;
    private final RuntimeStatusService runtimeStatus;
    private final SourceRepository sources;
    private final DocumentRepository documents;
    private final SkippedItemRepository skippedItems;
    private final PreflightService preflight;
    private final BatchProgressServer progressServer;
    private final SuspiciousTextLint textLint;
    private final LoadTestRunner loadTest;
    private io.github.dkruempe.kb.ops.RetentionService retentionService;
    private io.github.dkruempe.kb.answer.AnswerReviewService answerReviewService;
    private final CountDownLatch stopLatch = new CountDownLatch(1);

    public ModeRunner(JobLauncher jobLauncher, @Qualifier("ingestJob") Job ingestJob,
            KbProperties properties, IndexMaintenanceService maintenance, BackupService backupService,
            SnapshotService snapshots, EvalRunner evalRunner,
            RerankFormatEvaluator rerankFormatEvaluator,
            PassageRerankEvaluator passageRerankEvaluator,
            io.github.dkruempe.kb.eval.PiSampler piSampler,
            RuntimeStatusService runtimeStatus,
            SourceRepository sources,
            DocumentRepository documents, SkippedItemRepository skippedItems,
            PreflightService preflight, BatchProgressServer progressServer,
            SuspiciousTextLint textLint, LoadTestRunner loadTest) {
        this.jobLauncher = jobLauncher;
        this.ingestJob = ingestJob;
        this.properties = properties;
        this.maintenance = maintenance;
        this.backupService = backupService;
        this.snapshots = snapshots;
        this.evalRunner = evalRunner;
        this.rerankFormatEvaluator = rerankFormatEvaluator;
        this.passageRerankEvaluator = passageRerankEvaluator;
        this.piSampler = piSampler;
        this.runtimeStatus = runtimeStatus;
        this.sources = sources;
        this.documents = documents;
        this.skippedItems = skippedItems;
        this.preflight = preflight;
        this.progressServer = progressServer;
        this.textLint = textLint;
        this.loadTest = loadTest;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRetentionService(
            io.github.dkruempe.kb.ops.RetentionService retentionService) {
        this.retentionService = retentionService;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setAnswerReviewService(
            io.github.dkruempe.kb.answer.AnswerReviewService answerReviewService) {
        this.answerReviewService = answerReviewService;
    }

    /**
     * Releases the {@code stdio} wait so the process can close the Spring
     * context, release {@code $KB_HOME/.kb.lock} and exit after stdin EOF.
     */
    public void releaseStdio() {
        stopLatch.countDown();
    }

    public int run(String mode) {
        try {
            return switch (mode) {
                case "batch" -> runBatch();
                case "rebuild-index" -> runRebuild();
                case "backup" -> runBackup();
                case "export" -> runExport();
                case "eval" -> runEval();
                case "rerank-eval" -> runRerankEval();
                case "passage-eval" -> runPassageEval();
                case "pi-sample" -> runPiSample();
                case "pi-report" -> runPiReport();
                case "status" -> runStatus(false);
                case "doctor" -> runStatus(true);
                case "retry-failed" -> runRetryFailed();
                case "preflight" -> runPreflight(false);
                case "preview" -> runPreflight(true);
                case "load-test" -> runLoadTest();
                case "duplicate-report" -> runDuplicateReport();
                case "retention" -> runRetention();
                case "answer-eval" -> runAnswerReview();
                // KbApplication dispatches these before Spring so they work while a
                // serve process holds the lock; the cases keep the mode contract in
                // one place and serve direct callers/tests.
                case "init" -> OnboardingCli.init(Path.of(properties.getHome()),
                        properties.getMcp().getHost(), properties.getMcp().getPort(),
                        properties.getMcp().getPath(), System.out);
                case "connect" -> OnboardingCli.connect(properties.getMcp().getHost(),
                        properties.getMcp().getPort(), properties.getMcp().getToken(),
                        Path.of(properties.getHome()), properties.getMcp().getPath(),
                        System.out);
                case "probe" -> OnboardingCli.probe(properties.getMcp().getHost(),
                        properties.getMcp().getPort(), System.out);
                case "stdio" -> {
                    log.info("MCP stdio mode active");
                    stopLatch.await();
                    log.info("MCP stdio input closed; shutting down");
                    yield 0;
                }
                default -> {
                    log.error("Unknown mode '{}', nothing to do", mode);
                    yield 2;
                }
            };
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return 130;
        } catch (Exception e) {
            log.error("Mode '{}' failed: {}", mode, e.getMessage(), e);
            return "status".equals(mode) || "doctor".equals(mode) ? 2 : 1;
        }
    }

    /**
     * Read-only fetch/parse/chunk probe. A per-document failure is part of the
     * report, not an exit-code failure; only a broken source selection (2) or a
     * discovery/config failure that aborts the run (1) changes the exit code.
     */
    private int runPreflight(boolean preview) {
        String mode = preview ? "preview" : "preflight";
        int limit = properties.getPreflight().getLimit();
        int previewChunks = preview ? properties.getPreflight().getPreviewChunks() : 0;
        try {
            PreflightReport report = preflight.inspect(properties.getSource(), limit,
                    previewChunks);
            PreflightPrinter.lines(report, preview).forEach(System.out::println);
            return report.sources().isEmpty() ? 2 : 0;
        } catch (PreflightSourceException e) {
            System.out.println(mode + ": error: " + e.getMessage());
            return 2;
        } catch (Exception e) {
            log.error("Mode '{}' failed: {}", mode, e.getMessage(), e);
            System.out.println(mode + ": error: " + e.getMessage());
            return 1;
        }
    }

    /**
     * Read-only capacity probe. Writes {@code $KB_HOME/eval/load-test.md} and
     * prints one summary line; the exit code reports only whether any call
     * failed, not whether the numbers are good.
     */
    private int runLoadTest() throws Exception {
        LoadTestReport report = loadTest.runAndWrite();
        System.out.println(report.summaryLine());
        return report.errors() > 0 ? 1 : 0;
    }

    /**
     * Read-only duplicate report. Groups ACTIVE documents by normalised title,
     * writes {@code $KB_HOME/eval/duplicate-report.md} and prints the totals.
     * Never deletes, disables or rewrites a document.
     */
    private int runDuplicateReport() throws Exception {
        List<DuplicateTitleGroup> groups = documents.findDuplicateTitleGroups();
        List<io.github.dkruempe.kb.domain.DuplicateContentGroup> contentGroups =
                documents.findDuplicateContentGroups();
        Path target = Path.of(properties.getHome(), "eval", "duplicate-report.md")
                .toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());
        Files.writeString(target, DuplicateReport.render(groups, contentGroups, Instant.now(),
                properties.getHome()));
        DuplicateReport.Summary summary = DuplicateReport.summarize(groups);
        DuplicateReport.ActionSummary contentActions = DuplicateReport.summarizeContentActions(
                DuplicateReport.planContent(contentGroups));
        System.out.println("duplicate-report: " + summary.groups() + " group(s), "
                + summary.documents() + " document(s), "
                + summary.identicalPairs() + " identical-content pair(s), "
                + summary.differentPairs() + " different-content pair(s), "
                + contentGroups.size() + " exact-content group(s)");
        System.out.println("duplicate-report: review plan drops " + contentActions.drop()
                + " exact-duplicate document(s), estimates -"
                + contentActions.removableChunks() + " chunk(s)");
        System.out.println("duplicate-report: written to " + target);
        log.info("Duplicate report: {} group(s), {} document(s), {} identical pair(s), "
                        + "{} different pair(s), {} exact-content group(s), written to {}",
                summary.groups(), summary.documents(), summary.identicalPairs(),
                summary.differentPairs(), contentGroups.size(), target);
        return 0;
    }

    /**
     * Dry run unless {@code kb.retention.apply=true}. Prints the full plan
     * first so an operator sees every candidate, the guard verdict and the
     * backup state before any deletion can happen.
     */
    private int runRetention() {
        if (retentionService == null) {
            log.error("Retention service is not available in this context");
            return 1;
        }
        io.github.dkruempe.kb.ops.RetentionService.Plan plan = retentionService.plan();
        boolean applyRequested = properties.getRetention().isApply();
        System.out.println("retention: mode=" + (applyRequested ? "apply" : "dry-run"));
        System.out.println("retention: query_log checked=" + plan.queryLogRows()
                + " deletable=" + plan.queryLogCandidates()
                + " not_due=" + plan.queryLogNotDue()
                + " cutoff=" + plan.queryLogCutoff());
        System.out.println("retention: raw checked=" + plan.rawFiles()
                + " deletable=" + plan.rawCandidates()
                + " not_due=" + plan.rawNotDue()
                + " protected_files=" + plan.rawProtectedFiles()
                + " referenced_paths=" + plan.rawReferenced()
                + " referenced_missing=" + plan.rawReferencedMissing()
                + " skipped=" + plan.rawSkipped()
                + " deletable_bytes=" + plan.rawCandidateBytes()
                + (plan.rawWalkTruncated() ? " walk_truncated=true" : "")
                + " cutoff=" + plan.rawCutoff());
        System.out.println("retention: backup root=" + plan.backup().root()
                + " available=" + plan.backup().available()
                + " bundles=" + plan.backup().bundles()
                + " unreadable=" + plan.backup().unreadable()
                + " ageDays=" + plan.backup().ageDays()
                + " stale=" + plan.backup().stale()
                + (plan.backup().problem() == null ? "" : " problem=" + plan.backup().problem()));
        plan.rawSample().forEach(path -> System.out.println("retention: candidate raw/" + path));
        System.out.println("retention: guards active_job=" + plan.activeJob()
                + " apply_blocked=" + plan.blocked()
                + (plan.reasons().isEmpty() ? "" : " reasons=" + String.join("; ", plan.reasons())));
        if (plan.blocked() && !plan.backup().available()
                && properties.getRetention().isRequireBackup()) {
            System.out.println("retention: backup hint: point KB_BACKUP_ROOT at the backup "
                    + "directory or create a verified bundle under " + plan.backup().root());
        }
        if (!applyRequested) {
            System.out.println("retention: no changes made (dry run); set kb.retention.apply=true "
                    + "(or KB_RETENTION_APPLY=true) to delete");
            return 0;
        }
        io.github.dkruempe.kb.ops.RetentionService.Result result = retentionService.apply(false);
        System.out.println("retention: applied=" + result.applied() + " blocked="
                + result.blocked() + " deletedQueryLogRows="
                + result.deletedQueryLogRows() + " deletedRawFiles="
                + result.deletedRawFiles() + " freedBytes=" + result.freedBytes());
        if (result.applied()) {
            log.info("Retention applied: {} query_log rows, {} raw files, {} bytes",
                    result.deletedQueryLogRows(), result.deletedRawFiles(), result.freedBytes());
            return 0;
        }
        return 1;
    }

    /**
     * Builds the independent answer-review package. Refuses to run without a
     * reachable local provider: an offline run would produce no evidence about
     * answer quality and must not look like a measurement.
     */
    private int runAnswerReview() throws Exception {
        if (answerReviewService == null) {
            log.error("Answer review is not available in this context");
            return 1;
        }
        try {
            io.github.dkruempe.kb.answer.AnswerReviewService.Package review =
                    answerReviewService.run();
            System.out.println("answer-eval: provider=" + review.provider() + " model="
                    + review.model() + " questions=" + review.questions() + " answerable="
                    + review.answerable() + " abstained=" + review.abstained());
            System.out.println("answer-eval: wrote " + review.jsonl() + " and "
                    + review.markdown());
            return 0;
        } catch (IllegalStateException e) {
            System.err.println("answer-eval: " + e.getMessage());
            System.err.println("answer-eval: start a local Ollama (see "
                    + "docs/ANSWER-SYNTHESIS.md) and set KB_ANSWER_PROVIDER=ollama; "
                    + "kb_answer stays disabled until the review passes the gates.");
            return 2;
        }
    }

    private int runPiSample() throws Exception {
        int samples = properties.getEval().getPiSamples();
        io.github.dkruempe.kb.eval.PiSampler.Report report =
                piSampler.run(samples, properties.getEval().getPiSeed());
        log.info("pi sample: {} queries, {} with hits, mixed answerable {} (pi lower bound {})",
                report.sampled(), report.withHits(), report.answerable(),
                String.format(java.util.Locale.ROOT, "%.3f", report.piLowerBound()));
        report.byMode().forEach((mode, count) -> log.info("  mode {}: {}", mode, count));
        report.byProduct().forEach((product, count) -> log.info("  product {}: {}", product, count));
        return 0;
    }

    /**
     * Reads the annotated {@code pi-sample.csv} and writes
     * {@code $KB_HOME/eval/pi-support.md} plus {@code .json}. No database and no
     * search run; the labels stay human.
     */
    private int runPiReport() throws Exception {
        String labels = properties.getEval().getPiLabels();
        if (labels == null || labels.isBlank()) {
            System.out.println("pi-report: kb.eval.pi-labels is not set; no report written");
            return 2;
        }
        String configured = properties.getEval().getOutputDir();
        Path outputDir = configured == null || configured.isBlank() ? null : Path.of(configured);
        PiSampleReport.Report report = PiSampleReport.runOffline(
                Path.of(properties.getHome()), Path.of(labels), outputDir, System.out);
        String rate = String.format(java.util.Locale.ROOT, "%.3f", report.supportedRate());
        log.info("Pi report: {}/{} labeled rows supported (supported_rate {}), {} unlabeled, "
                        + "written to {}",
                report.supported(), report.labeled(), rate, report.unlabeled(),
                (outputDir != null ? outputDir.toAbsolutePath().normalize()
                        : Path.of(properties.getHome(), "eval").toAbsolutePath().normalize())
                        .resolve("pi-support.md"));
        return 0;
    }

    private int runStatus(boolean doctor) {
        if (doctor) {
            // Doctor is the maintenance entry point: collect garbage in the
            // embedding cache once so the reported orphan count reflects it.
            maintenance.pruneEmbeddingCache();
        }
        RuntimeStatus status = runtimeStatus.status();
        System.out.println("Status: " + status.status().name());
        if (status.reasons().isEmpty()) {
            System.out.println("Reasons: none");
        } else {
            System.out.println("Reasons:");
            status.reasons().forEach(reason -> System.out.println("  - " + reason));
        }
        System.out.println("Next step: " + status.nextStep());
        System.out.println("Details:");
        status.details().forEach((key, value) -> System.out.println("  " + key + ": " + value));
        if (doctor) {
            System.out.println("Doctor hints:");
            doctorHints(status).forEach(hint -> System.out.println("  - " + hint));
            printConfigFindings();
            printTextLint();
        }
        return switch (status.status()) {
            case READY -> 0;
            case DEGRADED -> 1;
            case DOWN -> 2;
        };
    }

    private List<String> doctorHints(RuntimeStatus status) {
        String logs = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("logs").toString();
        return switch (status.status()) {
            case READY -> List.of(
                    "No action required. Health endpoint: curl http://"
                            + properties.getMcp().getHost() + ":" + properties.getMcp().getPort()
                            + "/actuator/health",
                    "MCP clients can call kb_health for the same view.");
            case DEGRADED -> List.of(
                    "Run --kb.mode=rebuild-index to rebuild Lucene from Derby.",
                    "Run --kb.mode=batch first if documents are still pending.",
                    "Inspect " + logs + "/kb.log if the rebuild fails.");
            case DOWN -> List.of(
                    "Verify kb.home (" + properties.getHome() + ") and kb.db.url are readable.",
                    "Ensure no other process is using the Derby directory.",
                    "Inspect " + logs + "/derby.log and " + logs + "/kb.log.",
                    "After Derby is reachable, run --kb.mode=rebuild-index if Lucene is the failing store.");
        };
    }

    /**
     * Read-only configuration findings. They are informational for the exit code:
     * a READY database stays READY, but the operator sees an unsafe or weak
     * setting before it becomes an incident.
     */
    private void printConfigFindings() {
        List<ConfigDiagnostics.Finding> findings = ConfigDiagnostics.inspect(properties);
        System.out.println("Configuration:");
        if (findings.isEmpty()) {
            System.out.println("  findings: none");
            return;
        }
        findings.forEach(finding -> System.out.println("  - " + finding));
    }

    /**
     * Read-only parser-damage lint. Runs only in {@code doctor}, never inside
     * the shared health view, so {@code kb_health} and the actuator stay
     * unchanged.
     */
    private void printTextLint() {
        if (!properties.getDoctor().isTextLintEnabled()) {
            System.out.println("  suspicious_text_chunks: skipped "
                    + "(kb.doctor.text-lint-enabled=false)");
            return;
        }
        SuspiciousTextLint.Report report = textLint.scan(
                properties.getDoctor().getTextLintExamples(),
                properties.getDoctor().getTextLintMaxChunks());
        System.out.println("Text lint (read-only):");
        System.out.println("  suspicious_text: fused=" + report.fusedFunctionWords()
                + " labels=" + report.fusedColumnLabels()
                + " duplicated=" + report.duplicatedFunctionWords()
                + " total=" + report.suspicious()
                + " of " + report.scanned() + " scanned (" + report.elapsedMs() + " ms)");
        for (SuspiciousTextLint.Example example : report.examples()) {
            StringBuilder line = new StringBuilder("  - doc ").append(example.docId())
                    .append(" chunk ").append(example.chunkId());
            if (example.pageFrom() != null) {
                line.append(" page ").append(example.pageFrom());
            }
            line.append(" line ").append(example.lineStart())
                    .append(" [").append(example.pattern()).append("]: ")
                    .append(example.snippet());
            System.out.println(line);
        }
    }

    private int runBatch() throws Exception {
        progressServer.start();
        try {
            JobParametersBuilder parameters = new JobParametersBuilder()
                    .addLong("run.id", System.currentTimeMillis())
                    .addString("fullRescan", Boolean.toString(properties.isFullRescan()));
            if (properties.getSource() != null && !properties.getSource().isBlank()) {
                parameters.addString("source", properties.getSource());
            }
            log.info("Starting job '{}' (source={}, fullRescan={})",
                    ingestJob.getName(), properties.getSource(), properties.isFullRescan());
            JobExecution execution = jobLauncher.run(ingestJob, parameters.toJobParameters());
            log.info("Job '{}' finished with status {} (exit={})",
                    ingestJob.getName(), execution.getStatus(), execution.getExitStatus().getExitCode());
            printDigest(execution);
            if (execution.getStatus().isUnsuccessful()) {
                return 1;
            }
            // Finished ingestion is the other moment the chunk table changed
            // en masse; prune once here instead of per document.
            maintenance.pruneEmbeddingCache();
            return 0;
        } finally {
            progressServer.stop();
        }
    }

    private static void printDigest(JobExecution execution) {
        Object digest = execution.getExecutionContext().get(IngestDigestListener.DIGEST_KEY);
        if (digest instanceof String line && !line.isBlank()) {
            System.out.println(line);
        }
    }

    /**
     * Puts FAILED documents back to PENDING and resolves their skipped items so the
     * next batch run retries only them. No-op is still a successful mode.
     */
    private int runRetryFailed() {
        String sourceName = properties.getSource();
        Long sourceId = null;
        if (sourceName != null && !sourceName.isBlank()) {
            sourceId = sources.findByName(sourceName)
                    .map(SourceRecord::id)
                    .orElseThrow(() -> new IllegalArgumentException("Unknown source: " + sourceName));
        }
        String scope = sourceId == null ? "all sources" : "source '" + sourceName + "'";
        int reset = documents.resetFailed(sourceId);
        int resolved = skippedItems.markResolved(sourceId);
        System.out.println("retry-failed: " + reset + " document(s) reset to PENDING (" + scope + ")"
                + ", " + resolved + " skipped item(s) marked resolved.");
        if (reset == 0) {
            System.out.println("retry-failed: no FAILED documents found (" + scope
                    + "); nothing to retry.");
        }
        log.info("Retry failed: {} document(s) reset, {} skipped item(s) resolved ({})",
                reset, resolved, scope);
        return 0;
    }

    private int runRebuild() throws Exception {
        progressServer.start();
        try {
            long chunks = maintenance.rebuild();
            log.info("Lucene index rebuilt from Derby ({} chunks)", chunks);
            return 0;
        } finally {
            progressServer.stop();
        }
    }

    private int runBackup() throws Exception {
        String target = backupService.backup(BackupService.backupTarget(properties));
        System.out.println("backup: " + target);
        log.info("Full backup (database + raw originals) written to {}", target);
        return 0;
    }

    private int runExport() throws Exception {
        String requested = properties.getExportFile();
        Path target = requested == null || requested.isBlank() ? null : Path.of(requested);
        Path file = snapshots.export(target);
        System.out.println("export: " + file);
        log.info("Portable backup bundle written to {}", file);
        return 0;
    }

    private int runEval() throws Exception {
        Path file = Path.of(properties.getEval().getFile()).toAbsolutePath().normalize();
        EvalReport report = evalRunner.runAndWrite(file);
        log.info("Eval ({}): {} questions ({} valid, {} invalid), Recall@{}={}, MRR@{}={}, p95={} ms",
                report.mode(), report.totalQuestions(), report.validQuestions(),
                report.invalidQuestions(),
                report.topK(), String.format(java.util.Locale.ROOT, "%.3f", report.recallAtK()),
                report.topK(), String.format(java.util.Locale.ROOT, "%.3f", report.mrrAtK()),
                report.p95LatencyMs());
        String negatives = properties.getEval().getNegatives();
        if (negatives != null && !negatives.isBlank()) {
            EvalRunner.NegativeReport audit = evalRunner.runNegatives(
                    Path.of(negatives).toAbsolutePath().normalize());
            log.info("Answerability: negatives {}/{} rejected by the configured gate (FPR={}); "
                            + "positives {}/{} answerable (TPR@hit {}={})",
                    audit.rejected(), audit.total(),
                    String.format(java.util.Locale.ROOT, "%.3f", audit.falsePositiveRate()),
                    audit.positives().answerable(), audit.positives().positives(),
                    report.topK(),
                    String.format(java.util.Locale.ROOT, "%.3f", audit.truePositiveRate()));
            log.info("Answerability audit (paired, calibrated threshold {}):",
                    String.format(java.util.Locale.ROOT, "%.4f",
                            audit.calibratedThreshold()));
            for (var metrics : audit.rules()) {
                log.info(String.format(java.util.Locale.ROOT,
                        "  %-10s TP=%d FP=%d FN=%d TN=%d FPR=%.3f TPR=%.3f "
                                + "precision=%.3f rc-auc=%.4f",
                        metrics.rule(), metrics.tp(), metrics.fp(), metrics.fn(),
                        metrics.tn(), metrics.fpr(), metrics.tpr(), metrics.precision(),
                        metrics.riskCoverageAuc()));
            }
            if (!audit.cvTable().isBlank()) {
                log.info("Answerability calibrated 5-fold CV (out-of-fold):\n{}", audit.cvTable());
            }
            if (audit.calibrationNote() != null) {
                log.info("Answerability calibrated gate unavailable: {}", audit.calibrationNote());
            }
            audit.falsePositives().forEach(line -> log.info("  false positive: {}", line));
            evalRunner.lastFalseNegatives().stream().limit(20)
                    .forEach(line -> log.info("  false negative: {}", line));
        }
        return report.invalidQuestions() > 0 ? 2 : 0;
    }

    /**
     * Offline cross-encoder input-format comparison. Writes
     * {@code rerank-formats.md} next to the eval report and prints one line per
     * format so a CLI run is self-describing.
     */
    private int runRerankEval() throws Exception {
        Path file = Path.of(properties.getEval().getFile()).toAbsolutePath().normalize();
        RerankFormatReport report = rerankFormatEvaluator.runAndWrite(file);
        if (!report.modelAvailable()) {
            log.warn("Rerank format eval: model '{}' unavailable; no comparison run",
                    report.modelId());
            return 0;
        }
        log.info("Rerank format eval: {} questions ({} valid), {} candidates, model {}",
                report.totalQuestions(), report.validQuestions(), report.candidates(),
                report.modelId());
        logFormats("top-" + report.candidates(), report.metricK(), report.overall());
        logFormats("top-" + report.topN() + " (production)", report.metricK(),
                report.overallTopN());
        return report.validQuestions() == 0 ? 2 : 0;
    }

    /**
     * Offline passage-level rerank harness. Splits the hybrid top-N
     * ({@code kb.passage.candidates}) of a fixed query list into sentence
     * windows, keeps the lexically best passages per chunk, scores them with the
     * production cross-encoder and writes the best passage per chunk. No ranking
     * change; a missing model is an exit-2 error, never a silent empty report.
     */
    private int runPassageEval() throws Exception {
        String queries = properties.getEval().getPassageQueries();
        if (queries == null || queries.isBlank()) {
            System.out.println("passage-eval: kb.eval.passage-queries is not set; "
                    + "no report written");
            return 2;
        }
        Path file = Path.of(queries).toAbsolutePath().normalize();
        if (!Files.isRegularFile(file)) {
            System.out.println("passage-eval: query file not found: " + file);
            return 2;
        }
        if (!passageRerankEvaluator.modelAvailable()) {
            System.out.println("passage-eval: cross-encoder model unavailable "
                    + "(kb.rerank.enabled / kb.rerank.model-path); no report written");
            return 2;
        }
        PassageRerankEvaluator.Report report = passageRerankEvaluator.runAndWrite(file);
        System.out.println(String.format(java.util.Locale.ROOT,
                "passage-eval: %d queries, %d triggered, %d passages scored, %d rows, "
                        + "top-1 changed %d/%d (%.3f), p50/p95 total %d/%d ms",
                report.queries(), report.triggeredQueries(), report.passagesScored(),
                report.rows().size(),
                report.top1Changed(), report.top1Comparable(), report.top1ChangeRate(),
                report.totalP50Ms(), report.totalP95Ms()));
        log.info("Passage rerank eval: {} queries from {}, model {}, passages {}, "
                        + "top-1 changed {}/{}",
                report.queries(), report.queryFile(), report.modelId(),
                report.passagesScored(), report.top1Changed(), report.top1Comparable());
        return report.queries() == 0 ? 2 : 0;
    }

    private static void logFormats(String scope, int metricK,
            java.util.List<FormatMetrics> formats) {
        log.info("Rerank format eval, {}:", scope);
        for (var metrics : formats) {
            log.info(String.format(java.util.Locale.ROOT,
                    "  %-40s R@%d=%.3f MRR=%.3f nDCG=%.3f dNDCG=%+.3f [%+.3f, %+.3f] "
                            + "p95@20=%dms p95@5=%dms",
                    metrics.code() + " " + metrics.label(), metricK,
                    metrics.recall(), metrics.mrr(), metrics.ndcg(),
                    metrics.ndcgDelta().mean(), metrics.ndcgDelta().low(),
                    metrics.ndcgDelta().high(), metrics.p95Score20Ms(),
                    metrics.p95Score5Ms()));
        }
    }
}
