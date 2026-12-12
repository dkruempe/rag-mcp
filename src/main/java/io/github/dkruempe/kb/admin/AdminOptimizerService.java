package io.github.dkruempe.kb.admin;

import java.io.IOException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.config.RankingOptimizationPolicyCodec;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.config.RankingProfilePayload;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.store.OptimizerCandidateRecord;
import io.github.dkruempe.kb.store.OptimizerConflictException;
import io.github.dkruempe.kb.store.OptimizerPolicyRecord;
import io.github.dkruempe.kb.store.OptimizerRepository;
import io.github.dkruempe.kb.store.OptimizerRunRecord;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;
import tools.jackson.databind.json.JsonMapper;

/** Read/apply/policy facade for the optimizer; the job runs {@link RankingOptimizer}. */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminOptimizerService {

    public record StartRequest(String product, String evalFile, String policy, String mode,
            int topK) {
    }

    public record ApplyRequest(long candidateId, long expectedRev) {
    }

    public record PolicySaveRequest(String name, String policyJson, long expectedRev) {
    }

    public record PolicyView(String name, String policyJson, long rev, Instant updatedAt,
            String updatedBy, boolean builtIn) {
    }

    private final OptimizerRepository runs;
    private final RankingProfileRepository profiles;
    private final RankingOptimizationPolicyCodec policyCodec;
    private final RankingProfileCodec profileCodec;
    private final AdminRankingService ranking;
    private final AdminJobService jobs;
    private final EvalFileResolver evalFiles;
    private final EvalRunner evals;
    private final MaintenanceGuard guard;
    private final AdminAudit audit;
    private final ObjectMapper json = JsonMapper.builder().build();

    public AdminOptimizerService(OptimizerRepository runs, RankingProfileRepository profiles,
            RankingOptimizationPolicyCodec policyCodec, RankingProfileCodec profileCodec,
            AdminRankingService ranking, AdminJobService jobs, EvalFileResolver evalFiles,
            EvalRunner evals, MaintenanceGuard guard, AdminAudit audit) {
        this.runs = runs;
        this.profiles = profiles;
        this.policyCodec = policyCodec;
        this.profileCodec = profileCodec;
        this.ranking = ranking;
        this.jobs = jobs;
        this.evalFiles = evalFiles;
        this.evals = evals;
        this.guard = guard;
        this.audit = audit;
    }

    public List<PolicyView> policies() {
        List<PolicyView> result = new ArrayList<>();
        result.add(new PolicyView("default", policyCodec.write(RankingOptimizationPolicy.defaults()),
                0L, null, null, true));
        for (OptimizerPolicyRecord record : runs.policies()) {
            result.add(new PolicyView(record.name(), record.policyJson(), record.rev(),
                    record.updatedAt(), record.updatedBy(), false));
        }
        return result;
    }

    public OptimizerPolicyRecord savePolicy(PolicySaveRequest request, String user) {
        RankingOptimizationPolicy policy = policyCodec.parse(request.policyJson());
        String name = request.name() == null || request.name().isBlank()
                ? "custom" : request.name().strip().toLowerCase(Locale.ROOT);
        OptimizerPolicyRecord saved = runs.upsertPolicy(name, policyCodec.write(policy),
                request.expectedRev(), user == null ? "admin" : user);
        audit.record(user == null ? "admin" : user, "optimizer.policy.save", name, "SAVED");
        return saved;
    }

    public boolean resetPolicy(String name, String user) {
        boolean deleted = runs.deletePolicy(name);
        audit.record(user == null ? "admin" : user, "optimizer.policy.reset", name, "RESET");
        return deleted;
    }

    public OptimizerRunRecord start(StartRequest request, String user) {
        String product = request.product() == null ? ""
                : request.product().strip().toLowerCase(Locale.ROOT);
        if (product.isEmpty()) {
            throw new IllegalArgumentException("Product is required");
        }
        String evalFile = request.evalFile() == null || request.evalFile().isBlank()
                ? "questions.yaml" : request.evalFile().strip();
        evalFiles.resolve(evalFile);
        RankingOptimizationPolicy policy = loadPolicy(request.policy());
        String id = UUID.randomUUID().toString();
        Instant now = Instant.now();
        OptimizerRunRecord run = new OptimizerRunRecord(id, product, evalFile,
                policyCodec.write(policy), null, 0L, null, null, "QUEUED", null, null,
                user == null ? "admin" : user, now, null, null, null, null, null, null, null,
                null, null, 0L);
        runs.insertRun(run);
        if (!guard.tryStartOptimization()) {
            fail(run, "Another optimization is running");
            throw new OptimizerConflictException("Another optimization is running");
        }
        try {
            AdminJob job = jobs.start(AdminJobType.OPTIMIZE, Map.of("runId", id),
                    user == null ? "admin" : user);
            OptimizerRunRecord withJob = new OptimizerRunRecord(run.id(), run.product(),
                    run.evalFile(), run.policyJson(), run.baselineJson(),
                    run.baselineRankingRev(), run.baselineProfileJson(), run.yamlProfileHash(),
                    "QUEUED", job.id(), run.corpusFingerprint(), run.createdBy(), run.createdAt(),
                    run.startedAt(), run.finishedAt(), run.recommendationCandidateId(),
                    run.appliedCandidateId(), run.appliedAt(), run.appliedBy(), run.appliedRev(),
                    run.appliedFingerprint(), run.discardedAt(), 1L);
            runs.updateRun(withJob);
            return withJob;
        } catch (RuntimeException e) {
            guard.finishOptimization();
            fail(run, "Cannot start optimizer job");
            throw e;
        }
    }

    public List<OptimizerRunRecord> runs() {
        return runs.recentRuns(50);
    }

    public OptimizerRunRecord run(String id) {
        return runs.run(id).orElseThrow(() -> new IllegalArgumentException("Unknown run: " + id));
    }

    public List<OptimizerCandidateRecord> candidates(String id) {
        return runs.candidates(id);
    }

    public OptimizerRunRecord apply(String runId, ApplyRequest request, String user) {
        OptimizerRunRecord run = run(runId);
        if (run.discardedAt() != null || run.appliedAt() != null) {
            throw new OptimizerConflictException("Run is already applied or discarded");
        }
        OptimizerCandidateRecord candidate = runs.candidate(request.candidateId())
                .orElseThrow(() -> new IllegalArgumentException("Unknown candidate"));
        if (!run.id().equals(candidate.runId())) {
            throw new IllegalArgumentException("Candidate does not belong to this run");
        }
        long currentRev = profiles.find(run.product()).map(RankingProfileRecord::rev).orElse(0L);
        if (currentRev != request.expectedRev() || currentRev != run.baselineRankingRev()) {
            throw new OptimizerConflictException(
                    "Ranking profile changed since the optimizer baseline");
        }
        String currentFingerprint = evals.currentCorpusFingerprint();
        if (run.corpusFingerprint() != null && !run.corpusFingerprint().isEmpty()
                && !run.corpusFingerprint().equals(currentFingerprint)) {
            throw new OptimizerConflictException("Corpus changed since the optimizer run");
        }
        String merged = mergeProfiles(run.baselineProfileJson(), candidate.profileJson());
        ranking.save(new AdminRankingService.SaveRequest(run.product(), merged,
                request.expectedRev()), user);
        Instant now = Instant.now();
        OptimizerRunRecord applied = new OptimizerRunRecord(run.id(), run.product(),
                run.evalFile(), run.policyJson(), run.baselineJson(), run.baselineRankingRev(),
                run.baselineProfileJson(), run.yamlProfileHash(), "COMPLETED", run.jobId(),
                run.corpusFingerprint(), run.createdBy(), run.createdAt(), run.startedAt(),
                run.finishedAt(), run.recommendationCandidateId(), request.candidateId(), now,
                user == null ? "admin" : user, request.expectedRev() + 1, currentFingerprint,
                null, run.rev() + 1);
        runs.updateRun(applied);
        audit.record(user == null ? "admin" : user, "optimizer.apply", run.product(), "APPLIED");
        return applied;
    }

    public OptimizerRunRecord discard(String runId, String user) {
        OptimizerRunRecord run = run(runId);
        if (run.appliedAt() != null) {
            throw new OptimizerConflictException("Applied run cannot be discarded");
        }
        OptimizerRunRecord discarded = new OptimizerRunRecord(run.id(), run.product(),
                run.evalFile(), run.policyJson(), run.baselineJson(), run.baselineRankingRev(),
                run.baselineProfileJson(), run.yamlProfileHash(), run.status(), run.jobId(),
                run.corpusFingerprint(), run.createdBy(), run.createdAt(), run.startedAt(),
                run.finishedAt(), run.recommendationCandidateId(), run.appliedCandidateId(),
                run.appliedAt(), run.appliedBy(), run.appliedRev(), run.appliedFingerprint(),
                Instant.now(), run.rev() + 1);
        runs.updateRun(discarded);
        audit.record(user == null ? "admin" : user, "optimizer.discard", run.product(),
                "DISCARDED");
        return discarded;
    }

    private RankingOptimizationPolicy loadPolicy(String name) {
        if (name == null || name.isBlank() || "default".equalsIgnoreCase(name)) {
            return RankingOptimizationPolicy.defaults();
        }
        return runs.policy(name).map(record -> policyCodec.parse(record.policyJson()))
                .orElseThrow(() -> new IllegalArgumentException("Unknown policy: " + name));
    }

    private void fail(OptimizerRunRecord run, String message) {
        OptimizerRunRecord failed = new OptimizerRunRecord(run.id(), run.product(), run.evalFile(),
                run.policyJson(), run.baselineJson(), run.baselineRankingRev(),
                run.baselineProfileJson(), run.yamlProfileHash(), "FAILED", run.jobId(),
                run.corpusFingerprint(), run.createdBy(), run.createdAt(), run.startedAt(),
                Instant.now(), run.recommendationCandidateId(), run.appliedCandidateId(),
                run.appliedAt(), run.appliedBy(), run.appliedRev(), run.appliedFingerprint(),
                run.discardedAt(), run.rev() + 1);
        runs.updateRun(failed);
    }

    private String mergeProfiles(String baseline, String delta) {
        try {
            ObjectNode base = baseline == null || baseline.isBlank()
                    ? json.createObjectNode() : (ObjectNode) json.readTree(baseline);
            ObjectNode over = (ObjectNode) json.readTree(delta);
            base.setAll(over);
            return json.writeValueAsString(base);
        } catch (RuntimeException e) {
            throw new IllegalArgumentException("Cannot merge ranking profile", e);
        }
    }
}
