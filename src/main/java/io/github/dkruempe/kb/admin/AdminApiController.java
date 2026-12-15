package io.github.dkruempe.kb.admin;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import io.github.dkruempe.kb.store.SourceRepository;
import io.github.dkruempe.kb.web.StatusSnapshotService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.server.ResponseStatusException;

/** JSON admin API used by the React admin console. */
@RestController
@RequestMapping("/api/admin")
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminApiController {

    private final AdminJobService jobs;
    private final RuntimeStatusService runtimeStatus;
    private final AdminBackupService backups;
    private final AdminEvalService evals;
    private final AdminEvalSetService evalSets;
    private final AdminSourceService sources;
    private final AdminDocumentService documents;
    private final AdminImportService imports;
    private final StatusSnapshotService snapshots;
    private final SourceRepository sourceRepository;
    private final KbProperties properties;
    private final AdminAudit audit;
    private final AdminRankingService ranking;
    private final AdminOptimizerService optimizer;
    private io.github.dkruempe.kb.ops.JobHistoryService jobHistory;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setJobHistoryService(
            io.github.dkruempe.kb.ops.JobHistoryService jobHistory) {
        this.jobHistory = jobHistory;
    }

    public AdminApiController(AdminJobService jobs, RuntimeStatusService runtimeStatus,
            AdminBackupService backups, AdminEvalService evals,
            AdminEvalSetService evalSets, AdminSourceService sources,
            AdminDocumentService documents, AdminImportService imports,
            StatusSnapshotService snapshots, SourceRepository sourceRepository,
            KbProperties properties, AdminAudit audit, AdminRankingService ranking,
            AdminOptimizerService optimizer) {
        this.jobs = jobs;
        this.runtimeStatus = runtimeStatus;
        this.backups = backups;
        this.evals = evals;
        this.evalSets = evalSets;
        this.sources = sources;
        this.documents = documents;
        this.imports = imports;
        this.snapshots = snapshots;
        this.sourceRepository = sourceRepository;
        this.properties = properties;
        this.audit = audit;
        this.ranking = ranking;
        this.optimizer = optimizer;
    }

    @GetMapping("/overview")
    public Overview overview() {
        StatusSnapshotService.Snapshot snapshot = snapshots.snapshot();
        List<SourceSummary> sourceList = snapshot.stats() != null
                && snapshot.stats().sources() != null && !snapshot.stats().sources().isEmpty()
                        ? snapshot.stats().sources()
                        : sourceRepository.findAllSummaries();
        return new Overview(snapshot.status(), snapshot.stats(), jobs.recent(), sourceList,
                snapshot.capturedAt(), snapshot.stale());
    }

    @GetMapping("/status")
    public Map<String, Object> status() {
        RuntimeStatus status = runtimeStatus.status();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.status().name());
        body.put("reasons", status.reasons());
        body.put("nextStep", status.nextStep());
        body.put("jobs", jobs.recent());
        return body;
    }

    @GetMapping("/jobs")
    public List<AdminJob> jobs() {
        return jobs.recent();
    }

    /**
     * Unified read-only history: admin jobs plus their linked Spring Batch
     * executions, paged, sorted newest first, filterable by status and type.
     */
    @GetMapping("/jobs/history")
    public io.github.dkruempe.kb.ops.JobHistoryService.History jobHistory(
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String type) {
        if (jobHistory == null) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "job history is not available in this context");
        }
        return jobHistory.history(limit, offset, status, type);
    }

    @GetMapping("/jobs/{id}")
    public AdminJob job(@PathVariable String id) {
        return requireJob(id);
    }

    @GetMapping("/jobs/{id}/progress")
    @ResponseBody
    public AdminJob progress(@PathVariable String id) {
        return requireJob(id);
    }

    @PostMapping("/jobs")
    public AdminJob start(@RequestBody Map<String, String> body, Authentication authentication) {
        String type = body.get("type");
        AdminJobType jobType;
        try {
            jobType = AdminJobType.valueOf(type);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Unknown job type");
        }
        Map<String, String> params = new LinkedHashMap<>(body);
        params.remove("type");
        return jobs.start(jobType, params, user(authentication));
    }

    @PostMapping("/jobs/{id}/cancel")
    public AdminJob cancel(@PathVariable String id, Authentication authentication) {
        return jobs.cancel(id, user(authentication));
    }

    @PostMapping("/jobs/{id}/retry")
    public AdminJob retry(@PathVariable String id, Authentication authentication) {
        return jobs.retry(id, user(authentication));
    }

    @GetMapping("/sources")
    public List<SourceSummary> sources() {
        return sourceRepository.findAllSummaries();
    }

    @GetMapping("/sources/{id}")
    public SourceView source(@PathVariable long id) {
        SourceRecord source = requireSource(id);
        return new SourceView(source, sources.config(source));
    }

    @PostMapping("/sources")
    public SourceRecord saveSource(@RequestBody SourceSaveRequest request,
            Authentication authentication) {
        AdminSourceService.Form form = new AdminSourceService.Form(request.kind(),
                request.name(), request.baseUri(), request.licenseTag(), request.product(),
                request.version(), request.lang(), request.recursive(), request.configJson(),
                request.enabled());
        SourceRecord saved = sources.save(request.id(), form);
        audit.record(user(authentication), "source.save", request.name(), "SAVED");
        return saved;
    }

    @PostMapping("/sources/{id}/enable")
    public SourceRecord enableSource(@PathVariable long id, Authentication authentication) {
        SourceRecord source = sources.setEnabled(id, true);
        audit.record(user(authentication), "source.enable", source.name(), "SAVED");
        return source;
    }

    @PostMapping("/sources/{id}/disable")
    public SourceRecord disableSource(@PathVariable long id, Authentication authentication) {
        SourceRecord source = sources.setEnabled(id, false);
        audit.record(user(authentication), "source.disable", source.name(), "SAVED");
        return source;
    }

    @PostMapping("/sources/{id}/test")
    public AdminJob testSource(@PathVariable long id,
            @RequestBody(required = false) Map<String, Object> body,
            Authentication authentication) {
        Map<String, Object> values = body == null ? Map.of() : body;
        return sources.test(id, intValue(values.get("limit"), 5),
                intValue(values.get("previewChunks"), 2), user(authentication));
    }

    @PostMapping("/sources/{id}/ingest")
    public AdminJob ingestSource(@PathVariable long id,
            @RequestBody(required = false) Map<String, Object> body,
            Authentication authentication) {
        Map<String, Object> values = body == null ? Map.of() : body;
        return sources.ingest(id, Boolean.parseBoolean(String.valueOf(values.get("fullRescan"))),
                user(authentication));
    }

    @GetMapping("/documents")
    public DocumentView documents(@RequestParam(defaultValue = "") String q,
            @RequestParam(defaultValue = "") String status) {
        DocumentStatus filter = AdminDocumentService.parseStatus(status);
        return new DocumentView(documents.list(q, filter), documents.sourceNames());
    }

    @PostMapping("/documents/{id}/enable")
    public AdminJob enableDocument(@PathVariable long id, Authentication authentication) {
        return documents.setEnabled(id, true, user(authentication));
    }

    @PostMapping("/documents/{id}/disable")
    public AdminJob disableDocument(@PathVariable long id, Authentication authentication) {
        return documents.setEnabled(id, false, user(authentication));
    }

    @GetMapping("/ranking")
    public AdminRankingService.RankingView ranking() {
        return ranking.view();
    }

    @PostMapping("/ranking/profiles")
    public AdminRankingService.RankingView saveRanking(
            @RequestBody AdminRankingService.SaveRequest request,
            Authentication authentication) {
        return ranking.save(request, user(authentication));
    }

    @PostMapping("/ranking/profiles/reset")
    public AdminRankingService.RankingView resetRanking(
            @RequestBody ResetRankingRequest request, Authentication authentication) {
        return ranking.reset(request.product(), user(authentication));
    }

    public record ResetRankingRequest(String product) {
    }

    @GetMapping("/optimizer/policies")
    public java.util.List<AdminOptimizerService.PolicyView> policies() {
        return optimizer.policies();
    }

    @PostMapping("/optimizer/policies")
    public io.github.dkruempe.kb.store.OptimizerPolicyRecord savePolicy(
            @RequestBody AdminOptimizerService.PolicySaveRequest request,
            Authentication authentication) {
        return optimizer.savePolicy(request, user(authentication));
    }

    @PostMapping("/optimizer/policies/reset")
    public Map<String, Boolean> resetPolicy(@RequestBody ResetPolicyRequest request,
            Authentication authentication) {
        return Map.of("deleted", optimizer.resetPolicy(request.name(), user(authentication)));
    }

    public record ResetPolicyRequest(String name) {
    }

    @PostMapping("/ranking/optimize")
    public io.github.dkruempe.kb.store.OptimizerRunRecord startOptimizer(
            @RequestBody AdminOptimizerService.StartRequest request,
            Authentication authentication) {
        return optimizer.start(request, user(authentication));
    }

    @GetMapping("/optimizer/runs")
    public java.util.List<io.github.dkruempe.kb.store.OptimizerRunRecord> optimizerRuns() {
        return optimizer.runs();
    }

    @GetMapping("/optimizer/coverage")
    public java.util.List<OptimizerEligibility.Coverage> optimizerCoverage(
            @RequestParam(defaultValue = "questions.yaml") String evalFile,
            @RequestParam(defaultValue = "default") String policy) {
        return optimizer.coverage(evalFile, policy);
    }

    @GetMapping("/optimizer/runs/{id}")
    public AdminOptimizerService.OptimizerRunView optimizerRun(@PathVariable String id) {
        return optimizer.view(id);
    }

    @PostMapping("/optimizer/runs/{id}/apply")
    public io.github.dkruempe.kb.store.OptimizerRunRecord applyOptimizer(
            @PathVariable String id, @RequestBody AdminOptimizerService.ApplyRequest request,
            Authentication authentication) {
        return optimizer.apply(id, request, user(authentication));
    }

    @PostMapping("/optimizer/runs/{id}/discard")
    public io.github.dkruempe.kb.store.OptimizerRunRecord discardOptimizer(
            @PathVariable String id, Authentication authentication) {
        return optimizer.discard(id, user(authentication));
    }

    @GetMapping("/settings")
    public SettingsView settings() {
        KbProperties.Mcp mcp = properties.getMcp();
        return new SettingsView(
                properties.getDb() == null ? "-" : properties.getDb().getUrl(),
                properties.getIndex() == null ? "-" : properties.getIndex().getPath(),
                properties.getEmbedding() == null ? "-" : properties.getEmbedding().getModel(),
                properties.getAdmin().isEnabled(),
                mcp == null ? "/mcp" : mcp.getPath(),
                mcp == null ? "streamable-http" : mcp.getTransport(),
                BuildInfo.version(),
                properties.getRerank().isEnabled(),
                properties.getRerank().getProducts(),
                properties.getSearch().getRrfBm25Weight(),
                properties.getSearch().getRrfVectorWeight(),
                properties.getSearch().getTableBoost(),
                properties.getSearch().getTableBoostProducts(),
                properties.getSearch().isTableBranchEnabled());
    }

    @GetMapping("/backups")
    public Object backups() throws IOException {
        return backups.list();
    }

    @PostMapping("/backups")
    public AdminJob createBackup(Authentication authentication) {
        return jobs.start(AdminJobType.BACKUP, Map.of(), user(authentication));
    }

    @PostMapping("/backups/{name}/verify")
    public Map<String, String> verifyBackup(@PathVariable String name) {
        return Map.of("message", backups.verify(name));
    }

    @GetMapping("/import")
    public ImportView imports() throws IOException {
        return new ImportView(imports.list(), imports.lastResult(), imports.pendingId(),
                imports.maxBytes(), imports.targetDatabaseLabel(),
                imports.targetSupportsDerbyImport());
    }

    @PostMapping(value = "/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public AdminImportService.Bundle uploadImport(@RequestPart("file") MultipartFile file,
            Authentication authentication) throws IOException {
        return imports.store(file, user(authentication));
    }

    @PostMapping("/import/{id}/pending")
    public AdminImportService.Bundle markImportPending(@PathVariable String id,
            Authentication authentication) throws IOException {
        return imports.markPending(id, user(authentication));
    }

    @PostMapping("/import/{id}/delete")
    public Map<String, Boolean> deleteImport(@PathVariable String id,
            Authentication authentication) throws IOException {
        imports.delete(id, user(authentication));
        return Map.of("deleted", true);
    }

    @GetMapping("/evals")
    public EvalView evals() throws IOException {
        return new EvalView(evals.files(), evals.runs(), evals.productCoverage());
    }

    @GetMapping("/evals/sets")
    public List<AdminEvalSetService.EvalSet> evalSets() throws IOException {
        return evalSets.list();
    }

    @PostMapping("/evals/sets")
    public AdminEvalSetService.EvalSet saveEvalSet(
            @RequestBody AdminEvalSetService.EvalSet request) throws IOException {
        return evalSets.save(request.name(), request.content());
    }

    @PostMapping("/evals/sets/{name}/delete")
    public Map<String, Boolean> deleteEvalSet(@PathVariable String name) throws IOException {
        evalSets.delete(name);
        return Map.of("deleted", true);
    }

    @PostMapping("/evals")
    public AdminJob startEval(@RequestBody EvalStartRequest request,
            Authentication authentication) {
        return evals.start(request.file(), request.mode(), request.topK(), request.diagnostics(),
                user(authentication));
    }

    @GetMapping(value = "/evals/{name}/report", produces = "text/plain;charset=UTF-8")
    @ResponseBody
    public String evalReport(@PathVariable String name) throws IOException {
        return evals.report(name);
    }

    @GetMapping("/evals/{name}/report.json")
    public Object evalReportJson(@PathVariable String name) throws IOException {
        return evals.reportJson(name);
    }

    private AdminJob requireJob(String id) {
        AdminJob job = jobs.get(id);
        if (job == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown admin job");
        }
        return job;
    }

    private SourceRecord requireSource(long id) {
        SourceRecord source = sources.find(id);
        if (source == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown source");
        }
        return source;
    }

    private static int intValue(Object value, int fallback) {
        if (value == null) {
            return fallback;
        }
        try {
            return Integer.parseInt(String.valueOf(value));
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static String user(Authentication authentication) {
        return authentication == null || authentication.getName() == null
                ? "admin" : authentication.getName();
    }

    public record Overview(RuntimeStatus status, KbStats stats, List<AdminJob> jobs,
            List<SourceSummary> sources, java.time.Instant capturedAt, boolean stale) {
    }

    public record SourceView(SourceRecord source, SourceConfig config) {
    }

    public record SourceSaveRequest(Long id, String kind, String name, String baseUri,
            String licenseTag, String product, String version, String lang, boolean recursive,
            String configJson, boolean enabled) {
    }

    public record DocumentView(List<DocumentRecord> documents, Map<Long, String> sources) {
    }

    public record SettingsView(String dbUrl, String indexPath, String embeddingModel,
            boolean adminEnabled, String mcpPath, String mcpTransport, String version,
            boolean rerankEnabled, List<String> rerankProducts,
            double rrfBm25Weight, double rrfVectorWeight,
            double tableBoost, List<String> tableBoostProducts, boolean tableBranchEnabled) {
    }

    public record ImportView(List<AdminImportService.Bundle> bundles,
            AdminImportService.Result lastResult, String pendingId, long maxBytes,
            String targetDatabaseLabel, boolean targetSupportsDerbyImport) {
    }

    public record EvalView(List<AdminEvalService.EvalFile> files,
            List<AdminEvalService.EvalRun> runs,
            List<AdminEvalService.ProductCoverage> products) {
    }

    public record EvalStartRequest(String file, String mode, int topK, boolean diagnostics) {
    }
}
