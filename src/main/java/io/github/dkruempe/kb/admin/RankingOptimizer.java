package io.github.dkruempe.kb.admin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.config.RankingOptimizationPolicyCodec;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.config.RankingProfilePayload;
import io.github.dkruempe.kb.config.RankingProfilePayloadBuilder;
import io.github.dkruempe.kb.eval.EvalQuestion;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalReport;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import io.github.dkruempe.kb.eval.EvalSplit;
import io.github.dkruempe.kb.eval.PairedBootstrap;
import io.github.dkruempe.kb.search.EffectiveProductProfile;
import io.github.dkruempe.kb.search.ProductScope;
import io.github.dkruempe.kb.search.RankingProfileResolver;
import io.github.dkruempe.kb.store.OptimizerCandidateRecord;
import io.github.dkruempe.kb.store.OptimizerRepository;
import io.github.dkruempe.kb.store.OptimizerRunRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

/**
 * Deterministic, bounded optimizer core. Candidates are evaluated through the
 * explicit profile override; the active {@code ranking_profile} is never
 * written here and the optimizer never applies a recommendation.
 */
@Component
public class RankingOptimizer {

    @FunctionalInterface
    public interface ProgressCallback {
        void update(int completed, int total, String message);
    }

    private static final Logger log = LoggerFactory.getLogger(RankingOptimizer.class);
    private static final String[] RRF_VALUES = {"0", "0.5", "1", "1.5", "2", "3", "5"};
    private static final Integer[] CAP_VALUES = {1, 2, 4, 6, 8, 12};
    private static final String[] TABLE_WEIGHT_VALUES = {"1", "2", "3", "0"};
    private static final String[] TABLE_BOOST_VALUES = {"0.5", "1", "0"};
    private static final String[] HEADING_VALUES = {"0", "7", "14", "21", "30"};
    private static final String[] MMR_VALUES = {"0.5", "0.7", "0.8", "0.9", "1.0"};
    private static final Integer[] TOP_N_VALUES = {3, 5, 8, 10};
    private static final String[] UNIT_VALUES = {"0", "0.2", "0.5", "1.0"};

    private final EvalRunner evals;
    private final EvalFileResolver evalFiles;
    private final EvalSetLoader loader = new EvalSetLoader();
    private final OptimizerRepository runs;
    private final RankingProfileRepository profiles;
    private final RankingProfileResolver resolver;
    private final RankingOptimizationPolicyCodec policyCodec;
    private final RankingProfileCodec profileCodec;
    private final KbProperties properties;
    private final ObjectMapper json = JsonMapper.builder().build();

    public RankingOptimizer(EvalRunner evals, EvalFileResolver evalFiles, OptimizerRepository runs,
            RankingProfileRepository profiles, RankingProfileResolver resolver,
            RankingOptimizationPolicyCodec policyCodec, RankingProfileCodec profileCodec,
            KbProperties properties) {
        this.evals = evals;
        this.evalFiles = evalFiles;
        this.runs = runs;
        this.profiles = profiles;
        this.resolver = resolver;
        this.policyCodec = policyCodec;
        this.profileCodec = profileCodec;
        this.properties = properties;
    }

    public void run(String runId, ProgressCallback progress, BooleanSupplier cancelled)
            throws IOException {
        OptimizerRunRecord loaded = runs.run(runId)
                .orElseThrow(() -> new IllegalArgumentException("Unknown optimizer run: " + runId));
        OptimizerRunRecord run = loaded;
        RankingOptimizationPolicy policy = policyCodec.parse(loaded.policyJson());
        Path file = evalFiles.resolve(loaded.evalFile());
        EvalQuestionSet set = loader.load(file);
        List<EvalQuestion> productQuestions = set.questions().stream()
                .filter(question -> question.product() != null
                        && ProductScope.appliesToScope(question.product(), loaded.product()))
                .toList();
        OptimizerEligibility.Coverage coverage =
                OptimizerEligibility.evaluate(productQuestions, run.product(), policy);
        if (!coverage.eligible()) {
            throw new IllegalArgumentException("Product '" + run.product()
                    + "' is not optimizable with eval set '" + run.evalFile() + "': "
                    + coverage.reason());
        }
        List<EvalQuestion> tune = EvalSplit.filter(productQuestions, EvalSplit.TUNE,
                policy.budget().splitSeed());
        List<EvalQuestion> validate = EvalSplit.filter(productQuestions, EvalSplit.VALIDATE,
                policy.budget().splitSeed());
        EffectiveProductProfile baseline = resolver.resolve(run.product());
        String baselineProfile = profiles.find(run.product())
                .map(row -> row.profileJson()).orElse("{}");
        long baselineRev = profiles.find(run.product()).map(row -> row.rev()).orElse(0L);
        EvalReport baselineTune = evaluate(file, tune, baseline, true);
        EvalReport baselineValidate = evaluate(file, validate, baseline, false);
        EvalRunner.AnswerabilityCounts baselinePositives = evals.lastAnswerability();
        EvalRunner.AnswerabilityCounts baselineStrictPositives =
                evals.lastStrictAnswerability();
        // The tune pass only does the table check; the validate pass adds answerability
        // so the negative probes are not evaluated twice.
        GateResult tuneGates = policyGates(baselineTune, false, baseline, policy,
                run.product(), baselinePositives, baselineStrictPositives);
        GateResult validateGates = policyGates(baselineValidate, true, baseline, policy,
                run.product(), baselinePositives, baselineStrictPositives);
        List<String> baselineFailures = concat(tuneGates.failures(), validateGates.failures());
        List<String> baselineAdvisories = concat(tuneGates.advisories(),
                validateGates.advisories());
        if (!baselineFailures.isEmpty()) {
            throw new IllegalStateException("Baseline fails the policy gates: "
                    + String.join(", ", baselineFailures));
        }
        if (!baselineAdvisories.isEmpty()) {
            log.warn("Optimizer baseline for product {} did not fully measure a policy gate: {}",
                    run.product(), String.join("; ", baselineAdvisories));
        }
        String baselineNote = baselineAdvisories.isEmpty() ? "baseline"
                : "baseline; " + String.join("; ", baselineAdvisories);
        // Table knobs are only meaningful when the eval defines table gold. A
        // successful table hit (sectionCount) is not table gold; the target
        // total is.
        boolean hasTableEvidence = (baselineTune.table() != null
                && baselineTune.table().targetTotal() > 0)
                || (baselineValidate.table() != null
                        && baselineValidate.table().targetTotal() > 0);
        List<String> knobs = effectiveKnobs(policy.scope().allowedKnobs(), hasTableEvidence);
        List<RankingProfilePayload> screenDeltas =
                screenDeltas(baseline.profile(), knobs, policy.budget().screenCandidates());
        if (screenDeltas.isEmpty()) {
            throw new IllegalArgumentException("No screenable knobs for product '"
                    + run.product() + "'; table knobs are skipped when the eval has no table"
                    + " targets.");
        }
        String fingerprint = fingerprint(baselineTune);
        run = update(run, baselineTune, baselineProfile, baselineRev, fingerprint, "RUNNING", null);
        progress.update(0, 1, "Baseline complete");

        List<EvalQuestion> sample = sample(tune, policy, 8);
        EvalReport baselineSample = evaluate(file, sample, baseline, false);
        double baselineLatency = latencyP95(file, sample, baseline, policy);
        double baselineScore = scoreOf(baselineTune, baselineLatency,
                latencyCeiling(baseline, baselineLatency, policy), policy);
        // The chart baseline must be measured on the same latency sample as every
        // candidate; baseline_json remains the tune-split quality report.
        Candidate baselineCandidate = new Candidate(new RankingProfilePayloadBuilder().build(),
                baseline, baselineSample, true, baselineScore, baselineNote);
        persist(runId, baselineCandidate, "BASELINE", 0);
        java.time.Instant deadline = java.time.Instant.now()
                .plusSeconds(policy.budget().maxRuntimeMinutes() * 60L);
        List<Candidate> screen = new ArrayList<>();
        int total = policy.budget().screenCandidates() + policy.budget().fullCandidates()
                + policy.budget().validateCandidates();
        int done = 0;
        for (RankingProfilePayload delta : screenDeltas) {
            if (cancelled.getAsBoolean()) {
                throw new IllegalStateException("Optimizer cancelled");
            }
            checkDeadline(deadline);
            var candidateProfile = apply(baseline, delta);
            EvalReport report = evaluate(file, sample, candidateProfile, false);
            EvalRunner.AnswerabilityCounts positives = evals.lastAnswerability();
            EvalRunner.AnswerabilityCounts strictPositives = evals.lastStrictAnswerability();
            double candidateLatency = latencyP95(file, sample, candidateProfile, policy);
            Candidate candidate = score(delta, candidateProfile, report, baselineSample, policy,
                    false, file, run.product(), candidateLatency, baselineLatency, positives,
                    strictPositives);
            screen.add(candidate);
            persist(runId, candidate, "SCREEN", done + 1);
            progress.update(++done, total, "Screen " + done + "/" + total);
            if (done >= policy.budget().screenCandidates()) {
                break;
            }
        }
        screen.sort(Comparator.comparingDouble(Candidate::score).reversed());
        List<Candidate> full = new ArrayList<>();
        for (Candidate candidate : screen.stream().limit(policy.budget().fullCandidates())
                .toList()) {
            if (cancelled.getAsBoolean()) {
                throw new IllegalStateException("Optimizer cancelled");
            }
            checkDeadline(deadline);
            EvalReport report = evaluate(file, tune, candidate.profile(), false);
            EvalRunner.AnswerabilityCounts positives = evals.lastAnswerability();
            EvalRunner.AnswerabilityCounts strictPositives = evals.lastStrictAnswerability();
            double candidateLatency = latencyP95(file, sample, candidate.profile(), policy);
            Candidate scored = score(candidate.delta(), candidate.profile(), report,
                    baselineTune, policy, false, file, run.product(), candidateLatency,
                    baselineLatency, positives, strictPositives);
            full.add(scored);
            persist(runId, scored, "FULL", ++done);
            progress.update(done, total, "Full " + done + "/" + total);
        }
        full.sort(Comparator.comparing(Candidate::feasible).reversed()
                .thenComparing(Comparator.comparingDouble(Candidate::score).reversed()));
        List<Candidate> finalists = new ArrayList<>();
        for (Candidate candidate : full.stream().limit(policy.budget().validateCandidates())
                .toList()) {
            if (cancelled.getAsBoolean()) {
                throw new IllegalStateException("Optimizer cancelled");
            }
            checkDeadline(deadline);
            EvalReport report = evaluate(file, validate, candidate.profile(), false);
            EvalRunner.AnswerabilityCounts positives = evals.lastAnswerability();
            EvalRunner.AnswerabilityCounts strictPositives = evals.lastStrictAnswerability();
            double candidateLatency = latencyP95(file, sample, candidate.profile(), policy);
            Candidate scored = score(candidate.delta(), candidate.profile(), report,
                    baselineValidate, policy, true, file, run.product(), candidateLatency,
                    baselineLatency, positives, strictPositives);
            // The score stays the full-tune score; the holdout only adds the
            // pass/fail gate and its reasons. A candidate must be feasible on both
            // halves, so a tune-half violation can never be recommended.
            boolean feasible = candidate.feasible() && scored.feasible();
            String note = mergeNotes(candidate, scored);
            Candidate validated = scored.withScore(candidate.score(), feasible, note);
            finalists.add(validated);
            persist(runId, validated, "VALIDATE", ++done);
            progress.update(done, total, "Validate " + done + "/" + total);
        }
        finalists.sort(Comparator.comparingDouble(Candidate::score).reversed());
        Candidate best = finalists.stream().filter(Candidate::feasible)
                .filter(candidate -> candidate.score() >= baselineScore
                        + policy.quality().minScoreGain())
                .findFirst().orElse(null);
        run = update(run, baselineTune, baselineProfile, baselineRev, fingerprint, "COMPLETED",
                best == null ? null : best.candidateId());
        String message;
        if (best != null) {
            message = "Recommendation ready";
        } else if (finalists.stream().anyMatch(Candidate::feasible)) {
            message = "No candidate beat the baseline score by "
                    + policy.quality().minScoreGain();
        } else {
            message = "No feasible recommendation";
        }
        progress.update(total, total, message);
    }

    public void fail(String runId, String message) {
        OptimizerRunRecord run = runs.run(runId).orElse(null);
        if (run == null || "COMPLETED".equals(run.status())) {
            return;
        }
        Instant startedAt = run.startedAt() == null ? Instant.now() : run.startedAt();
        OptimizerRunRecord failed = new OptimizerRunRecord(run.id(), run.product(),
                run.evalFile(), run.policyJson(), run.baselineJson(), run.baselineRankingRev(),
                run.baselineProfileJson(), run.yamlProfileHash(), "FAILED", run.jobId(),
                run.corpusFingerprint(), run.createdBy(), run.createdAt(), startedAt,
                Instant.now(), run.recommendationCandidateId(), run.appliedCandidateId(),
                run.appliedAt(), run.appliedBy(), run.appliedRev(), run.appliedFingerprint(),
                run.discardedAt(), run.rev() + 1);
        runs.updateRun(failed);
    }

    private static void checkDeadline(java.time.Instant deadline) {
        if (java.time.Instant.now().isAfter(deadline)) {
            throw new IllegalStateException("Optimizer time budget exhausted");
        }
    }

    private double latencyP95(Path file, List<EvalQuestion> sample,
            EffectiveProductProfile profile, RankingOptimizationPolicy policy) {
        java.util.List<Double> values = new ArrayList<>();
        for (int i = 0; i < policy.performance().latencyRepeats(); i++) {
            values.add((double) evaluate(file, sample, profile, false).p95LatencyMs());
        }
        values.sort(Double::compareTo);
        return values.get(values.size() / 2);
    }

    private EvalReport evaluate(Path file, List<EvalQuestion> questions,
            EffectiveProductProfile profile, boolean warmup) {
        List<String> ids = questions.stream().map(EvalQuestion::id).toList();
        EvalRunner.EvalRunConfig config = new EvalRunner.EvalRunConfig("hybrid", 10,
                EvalSplit.OFF, 42L, null, ids, profile, false, false, warmup, false);
        return evals.run(file, (completed, total) -> { }, config);
    }

    private OptimizerRunRecord update(OptimizerRunRecord run, EvalReport baseline,
            String baselineProfile, long baselineRev, String fingerprint, String status,
            Long recommendation) throws IOException {
        Instant startedAt = run.startedAt();
        if (startedAt == null && "RUNNING".equals(status)) {
            startedAt = Instant.now();
        }
        Instant finishedAt = run.finishedAt();
        if (finishedAt == null && ("COMPLETED".equals(status) || "FAILED".equals(status))) {
            finishedAt = Instant.now();
        }
        OptimizerRunRecord updated = new OptimizerRunRecord(run.id(), run.product(),
                run.evalFile(), run.policyJson(), json.writeValueAsString(baseline),
                baselineRev, baselineProfile, yamlHash(), status, run.jobId(), fingerprint,
                run.createdBy(), run.createdAt(), startedAt, finishedAt,
                recommendation, run.appliedCandidateId(), run.appliedAt(), run.appliedBy(),
                run.appliedRev(), run.appliedFingerprint(), run.discardedAt(), run.rev() + 1);
        runs.updateRun(updated);
        return updated;
    }

    private void persist(String runId, Candidate candidate, String stage, int seq)
            throws IOException {
        OptimizerCandidateRecord stored = runs.insertCandidate(new OptimizerCandidateRecord(null,
                runId, seq, stage, profileCodec.write(candidate.delta()),
                json.writeValueAsString(candidate.report()), candidate.feasible(),
                candidate.score(), candidate.note(), Instant.now()));
        candidate.setCandidateId(stored.id());
    }

    private Candidate score(RankingProfilePayload delta, EffectiveProductProfile profile,
            EvalReport report, EvalReport baseline, RankingOptimizationPolicy policy,
            boolean validate, Path file, String product, double candidateLatency,
            double baselineLatency, EvalRunner.AnswerabilityCounts positives,
            EvalRunner.AnswerabilityCounts strictPositives) {
        List<String> reasons = new ArrayList<>();
        double recall = report.recallAtK();
        double baselineRecall = baseline.recallAtK();
        double mrr = report.mrrAtK();
        double baselineMrr = baseline.mrrAtK();
        double strict = report.strictMrrAtK();
        double baselineStrict = baseline.strictMrrAtK();
        if (recall < baselineRecall - policy.quality().maxRecallDrop()) {
            reasons.add("recall drop " + fraction(baselineRecall - recall) + " > "
                    + fraction(policy.quality().maxRecallDrop()));
        }
        if (mrr < baselineMrr - policy.quality().maxMrrDrop()) {
            reasons.add("mrr drop " + fraction(baselineMrr - mrr) + " > "
                    + fraction(policy.quality().maxMrrDrop()));
        }
        if (strict < baselineStrict - policy.quality().maxStrictMrrDrop()) {
            reasons.add("strict mrr drop " + fraction(baselineStrict - strict) + " > "
                    + fraction(policy.quality().maxStrictMrrDrop()));
        }
        if (!validate) {
            PairedBootstrap.Interval recallInterval = PairedBootstrap.meanDifference(
                    recallVector(report), recallVector(baseline));
            if (recallInterval.high() < -policy.quality().maxRecallDrop()) {
                reasons.add("recall not stable");
            }
        }
        double p95 = candidateLatency;
        double baselineP95 = baselineLatency;
        boolean rerank = Boolean.TRUE.equals(profile.profile().getCrossEncoderEnabled())
                || Boolean.TRUE.equals(profile.profile().getPassageRerankEnabled());
        double floor = rerank ? policy.performance().rerankP95FloorMs()
                : policy.performance().p95FloorMs();
        double ceiling = Math.max(floor, baselineP95 * (1.0 + policy.performance()
                .maxP95RegressionPct()));
        if (p95 > ceiling) {
            reasons.add("p95 " + millis(p95) + " ms > ceiling " + millis(ceiling) + " ms");
        }
        GateResult gates = policyGates(report, validate, profile, policy, product, positives,
                strictPositives);
        reasons.addAll(gates.failures());
        double score = scoreOf(report, p95, ceiling, policy);
        boolean feasible = reasons.isEmpty();
        String note = feasible
                ? (gates.advisories().isEmpty() ? "feasible"
                        : "feasible; " + String.join("; ", gates.advisories()))
                : String.join(", ", reasons);
        return new Candidate(delta, profile, report, feasible, score, note);
    }

    /**
     * The p95 latency ceiling a candidate must stay under: the configured floor
     * or the baseline plus the allowed regression, whichever is higher. Rerank
     * profiles use the larger rerank floor. Package-visible for tests.
     */
    static double latencyCeiling(EffectiveProductProfile profile, double baselineP95,
            RankingOptimizationPolicy policy) {
        boolean rerank = Boolean.TRUE.equals(profile.profile().getCrossEncoderEnabled())
                || Boolean.TRUE.equals(profile.profile().getPassageRerankEnabled());
        double floor = rerank ? policy.performance().rerankP95FloorMs()
                : policy.performance().p95FloorMs();
        return Math.max(floor, baselineP95 * (1.0 + policy.performance()
                .maxP95RegressionPct()));
    }

    /**
     * Objective score of one measured report: a quality blend of MRR, recall and
     * strict MRR plus a normalized latency term. Package-visible for tests.
     */
    static double scoreOf(EvalReport report, double latency, double ceiling,
            RankingOptimizationPolicy policy) {
        double qualityScore = 0.5 * report.mrrAtK() + 0.3 * report.recallAtK()
                + 0.2 * report.strictMrrAtK();
        double latencyScore = ceiling <= 0 ? 1.0 : Math.max(0.0,
                Math.min(1.0, (ceiling - latency) / ceiling));
        return policy.objective().qualityWeight() * qualityScore
                + policy.objective().latencyWeight() * latencyScore;
    }

    /**
     * Table and answerability policy gates shared by the baseline check and the
     * candidate score. The report supplies the table metrics; answerability is
     * only evaluated on the validate split, where both the negative probes and
     * the captured positive rows describe the same configuration. A gate whose
     * denominator is empty is reported as an advisory, never as a silent pass
     * or a hard failure.
     */
    private GateResult policyGates(EvalReport report, boolean checkAnswerability,
            EffectiveProductProfile profile, RankingOptimizationPolicy policy, String product,
            EvalRunner.AnswerabilityCounts positives,
            EvalRunner.AnswerabilityCounts strictPositives) {
        List<String> failures = new ArrayList<>();
        List<String> advisories = new ArrayList<>();
        if (report.table() != null && report.table().targetTotal() > 0
                && tableGateActive(profile, properties.getSearch())
                && report.table().sectionTermRate() < 0.80) {
            failures.add("table term rate " + fraction(report.table().sectionTermRate())
                    + " < 0.80");
        }
        if (checkAnswerability && policy.answerability().enabled()) {
            try {
                EvalRunner.NegativeCounts negatives = evals.evaluateNegatives(
                        evalFiles.resolve(policy.answerability().probeFile()), profile, product);
                GateResult gate = answerabilityGate(policy.answerability(), negatives, positives,
                        strictPositives);
                failures.addAll(gate.failures());
                advisories.addAll(gate.advisories());
            } catch (RuntimeException e) {
                failures.add("answerability not measurable");
            }
        }
        return new GateResult(failures, advisories);
    }

    /**
     * Answerability FPR/TPR gate. Package-visible and pure so the empty-denominator
     * behaviour is testable without a full optimizer run.
     */
    static GateResult answerabilityGate(RankingOptimizationPolicy.Answerability policy,
            EvalRunner.NegativeCounts negatives, EvalRunner.AnswerabilityCounts positives,
            EvalRunner.AnswerabilityCounts strictPositives) {
        List<String> failures = new ArrayList<>();
        List<String> advisories = new ArrayList<>();
        if (!policy.enabled()) {
            return new GateResult(failures, advisories);
        }
        boolean strictRule = "strict".equalsIgnoreCase(policy.rule());
        if (negatives == null || negatives.total() == 0) {
            advisories.add("answerability FPR not measured (0 probes)");
        } else {
            double fpr = strictRule ? negatives.strictFalsePositiveRate()
                    : negatives.falsePositiveRate();
            if (fpr > policy.maxFpr()) {
                failures.add("answerability FPR " + fraction(fpr) + " > "
                        + fraction(policy.maxFpr()));
            }
        }
        EvalRunner.AnswerabilityCounts chosen = strictRule ? strictPositives : positives;
        if (chosen == null || chosen.withHit() == 0) {
            advisories.add("answerability TPR not measured (0 positive rows)");
        } else {
            double tpr = chosen.truePositiveRate();
            if (tpr < policy.minTpr()) {
                failures.add("answerability TPR " + fraction(tpr) + " < "
                        + fraction(policy.minTpr()));
            }
        }
        return new GateResult(failures, advisories);
    }

    /** Policy-gate outcome split into blocking failures and non-blocking advisories. */
    record GateResult(List<String> failures, List<String> advisories) {
    }

    /**
     * The table policy gate is only enforceable when the table branch is
     * actually active: explicitly enabled and driven by a positive
     * {@code tableBoost} or {@code tableBranchWeight}. The
     * {@code table-branch-weight=-1} default is a derive sentinel, not a
     * positive weight, so a merely globally enabled branch stays neutral.
     * Package-visible for tests.
     */
    static boolean tableGateActive(EffectiveProductProfile profile, KbProperties.Search defaults) {
        Boolean enabled = profile.profile().getTableBranchEnabled();
        if (enabled != null && !enabled) {
            return false;
        }
        if (enabled == null && !defaults.isTableBranchEnabled()) {
            return false;
        }
        Double boost = profile.profile().getTableBoost();
        Double weight = profile.profile().getTableBranchWeight();
        double effectiveBoost = boost != null ? boost : defaults.getTableBoost();
        double effectiveWeight = weight != null ? weight : defaults.getTableBranchWeight();
        return effectiveBoost > 0.0 || effectiveWeight > 0.0;
    }

    private static String fraction(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String millis(double value) {
        return String.format(Locale.ROOT, "%.0f", value);
    }

    private static List<String> concat(List<String> first, List<String> second) {
        List<String> merged = new ArrayList<>(first);
        merged.addAll(second);
        return merged;
    }

    /**
     * Combines the tune-half (FULL) and holdout (VALIDATE) verdicts. The note
     * describes both: when both are feasible the validate advisories win only if
     * they exist, otherwise each infeasible side contributes its reason once.
     */
    private static String mergeNotes(Candidate full, Candidate validate) {
        if (full.feasible() && validate.feasible()) {
            return validate.note().startsWith("feasible;") ? validate.note() : full.note();
        }
        if (!full.feasible() && !validate.feasible()) {
            List<String> notes = new ArrayList<>();
            notes.add(full.note());
            if (!notes.contains(validate.note())) {
                notes.add(validate.note());
            }
            return String.join("; ", notes);
        }
        return full.feasible() ? validate.note() : full.note();
    }

    private static double[] recallVector(EvalReport report) {
        return report.results().stream().filter(result -> result.rank() >= 0)
                .mapToDouble(result -> result.rank() > 0 ? 1.0 : 0.0).toArray();
    }

    private static String fingerprint(EvalReport report) {
        return report.corpus() == null ? "" : report.corpus().toString();
    }

    private String yamlHash() {
        try {
            return sha256(json.writeValueAsString(properties.getProducts()));
        } catch (Exception e) {
            return "";
        }
    }

    private static String sha256(String value) {
        try {
            byte[] hash = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            return "";
        }
    }

    private static List<EvalQuestion> sample(List<EvalQuestion> questions,
            RankingOptimizationPolicy policy, int size) {
        int take = Math.min(Math.max(1, size), Math.max(1, questions.size() / 2));
        return questions.stream()
                .sorted(Comparator.comparing(question -> sampleKey(question.id(),
                        policy.budget().splitSeed())))
                .limit(take).toList();
    }

    private static String sampleKey(String id, long seed) {
        return sha256(seed + ":sample:" + id);
    }

    private static EffectiveProductProfile apply(EffectiveProductProfile baseline,
            RankingProfilePayload delta) {
        KbProperties.ProductProfile profile = baseline.profile().copy();
        delta.mergeInto(profile);
        return new EffectiveProductProfile(baseline.product(), baseline.yamlKey(),
                baseline.dbKey(), profile);
    }

    /**
     * Drops table-related knobs when the eval set defines no table gold. Table
     * tuning without table evidence only wastes candidates and can recommend a
     * branch that never activates. Package-visible for tests.
     */
    static List<String> effectiveKnobs(List<String> knobs, boolean hasTableEvidence) {
        if (hasTableEvidence) {
            return knobs;
        }
        List<String> tableKnobs = List.of("tableBranchEnabled", "tableBranchWeight",
                "tableBoost", "tableBoostQueryTerms");
        return knobs.stream().filter(knob -> !tableKnobs.contains(knob)).toList();
    }

    /** Package-visible for tests: deterministic one-knob deltas. */
    static List<RankingProfilePayload> screenDeltas(KbProperties.ProductProfile baseline,
            List<String> knobs, int limit) {
        List<List<RankingProfilePayload>> perKnob = new ArrayList<>();
        for (String knob : knobs) {
            List<RankingProfilePayload> values = new ArrayList<>();
            switch (knob) {
                case "bm25Operator" -> {
                    for (String value : new String[] {"AND", "OR"}) {
                        if (!value.equals(baseline.getBm25Operator())) {
                            values.add(new RankingProfilePayloadBuilder().bm25Operator(value)
                                    .build());
                        }
                    }
                }
                case "rrfBm25Weight" -> addNumbers(values, RRF_VALUES,
                        value -> new RankingProfilePayloadBuilder().rrfBm25Weight(
                                parseDouble(value)).build());
                case "rrfVectorWeight" -> addNumbers(values, RRF_VALUES,
                        value -> new RankingProfilePayloadBuilder().rrfVectorWeight(
                                parseDouble(value)).build());
                case "maxChunksPerDoc" -> addNumbers(values,
                        java.util.Arrays.stream(CAP_VALUES).map(String::valueOf).toArray(String[]::new),
                        value -> new RankingProfilePayloadBuilder().maxChunksPerDoc(
                                Integer.parseInt(value)).build());
                case "tableBranchEnabled" -> {
                    for (boolean value : new boolean[] {false, true}) {
                        if (!Boolean.valueOf(value).equals(baseline.getTableBranchEnabled())) {
                            values.add(new RankingProfilePayloadBuilder()
                                    .tableBranchEnabled(value).build());
                        }
                    }
                }
                case "tableBranchWeight" -> addNumbers(values, TABLE_WEIGHT_VALUES,
                        value -> new RankingProfilePayloadBuilder().tableBranchWeight(
                                parseDouble(value)).build());
                case "tableBoost" -> addNumbers(values, TABLE_BOOST_VALUES,
                        value -> new RankingProfilePayloadBuilder().tableBoost(
                                parseDouble(value)).build());
                case "headingTokenRerank" -> {
                    for (boolean value : new boolean[] {false, true}) {
                        if (!Boolean.valueOf(value).equals(baseline.getHeadingTokenRerank())) {
                            values.add(new RankingProfilePayloadBuilder()
                                    .headingTokenRerank(value).build());
                        }
                    }
                }
                case "headingVectorBoost" -> addNumbers(values, HEADING_VALUES,
                        value -> new RankingProfilePayloadBuilder().headingVectorBoost(
                                parseDouble(value)).build());
                case "mmrLambda" -> addNumbers(values, MMR_VALUES,
                        value -> new RankingProfilePayloadBuilder().mmrLambda(
                                parseDouble(value)).build());
                case "crossEncoderEnabled" -> {
                    for (boolean value : new boolean[] {false, true}) {
                        if (!Boolean.valueOf(value).equals(baseline.getCrossEncoderEnabled())) {
                            values.add(new RankingProfilePayloadBuilder()
                                    .crossEncoderEnabled(value).build());
                        }
                    }
                }
                case "crossEncoderTopN" -> addNumbers(values,
                        java.util.Arrays.stream(TOP_N_VALUES).map(String::valueOf)
                                .toArray(String[]::new),
                        value -> new RankingProfilePayloadBuilder().crossEncoderTopN(
                                Integer.parseInt(value)).build());
                case "passageRerankEnabled" -> {
                    for (boolean value : new boolean[] {false, true}) {
                        if (!Boolean.valueOf(value).equals(baseline.getPassageRerankEnabled())) {
                            values.add(new RankingProfilePayloadBuilder()
                                    .passageRerankEnabled(value).build());
                        }
                    }
                }
                case "docAuthorityBoost" -> addNumbers(values, UNIT_VALUES,
                        value -> new RankingProfilePayloadBuilder().docAuthorityBoost(
                                parseDouble(value)).build());
                case "navigationPenalty" -> addNumbers(values, UNIT_VALUES,
                        value -> new RankingProfilePayloadBuilder().navigationPenalty(
                                parseDouble(value)).build());
                case "appendixPenalty" -> addNumbers(values, UNIT_VALUES,
                        value -> new RankingProfilePayloadBuilder().appendixPenalty(
                                parseDouble(value)).build());
                default -> {
                    // Unknown knobs are rejected by the policy codec; keep going defensively.
                }
            }
            values.removeIf(delta -> isNoop(delta, baseline));
            perKnob.add(values);
        }
        int bounded = Math.max(1, limit);
        List<RankingProfilePayload> result = new ArrayList<>();
        int round = 0;
        while (result.size() < bounded) {
            boolean added = false;
            for (List<RankingProfilePayload> values : perKnob) {
                if (round < values.size()) {
                    result.add(values.get(round));
                    added = true;
                    if (result.size() >= bounded) {
                        break;
                    }
                }
            }
            if (!added) {
                break;
            }
            round++;
        }
        return result;
    }

    private static boolean isNoop(RankingProfilePayload delta,
            KbProperties.ProductProfile baseline) {
        return equal(delta.bm25Operator(), baseline.getBm25Operator())
                && equal(delta.rrfBm25Weight(), baseline.getRrfBm25Weight())
                && equal(delta.rrfVectorWeight(), baseline.getRrfVectorWeight())
                && equal(delta.maxChunksPerDoc(), baseline.getMaxChunksPerDoc())
                && equal(delta.tableBranchEnabled(), baseline.getTableBranchEnabled())
                && equal(delta.tableBranchWeight(), baseline.getTableBranchWeight())
                && equal(delta.tableBoost(), baseline.getTableBoost())
                && equal(delta.headingTokenRerank(), baseline.getHeadingTokenRerank())
                && equal(delta.headingVectorBoost(), baseline.getHeadingVectorBoost())
                && equal(delta.mmrLambda(), baseline.getMmrLambda())
                && equal(delta.crossEncoderEnabled(), baseline.getCrossEncoderEnabled())
                && equal(delta.crossEncoderTopN(), baseline.getCrossEncoderTopN())
                && equal(delta.passageRerankEnabled(), baseline.getPassageRerankEnabled())
                && equal(delta.docAuthorityBoost(), baseline.getDocAuthorityBoost())
                && equal(delta.navigationPenalty(), baseline.getNavigationPenalty())
                && equal(delta.appendixPenalty(), baseline.getAppendixPenalty());
    }

    private static boolean equal(Object candidate, Object baseline) {
        return candidate == null || candidate.equals(baseline);
    }

    private static void addNumbers(List<RankingProfilePayload> result, String[] values,
            java.util.function.Function<String, RankingProfilePayload> factory) {
        for (String value : values) {
            result.add(factory.apply(value));
        }
    }

    private static Double parseDouble(String value) {
        return Double.valueOf(value);
    }

    private static final class Candidate {
        private final RankingProfilePayload delta;
        private final EffectiveProductProfile profile;
        private final EvalReport report;
        private final boolean feasible;
        private final double score;
        private final String note;
        private Long candidateId;

        private Candidate(RankingProfilePayload delta, EffectiveProductProfile profile,
                EvalReport report, boolean feasible, double score, String note) {
            this.delta = delta;
            this.profile = profile;
            this.report = report;
            this.feasible = feasible;
            this.score = score;
            this.note = note;
        }

        RankingProfilePayload delta() {
            return delta;
        }

        /**
         * Copy with a different score, feasibility and note. Keeps the
         * delta/profile/report so the tune-stage score can survive a
         * holdout-only measurement; the candidate id stays unset until
         * {@code persist}.
         */
        Candidate withScore(double newScore, boolean newFeasible, String newNote) {
            return new Candidate(delta, profile, report, newFeasible, newScore, newNote);
        }

        EffectiveProductProfile profile() {
            return profile;
        }

        EvalReport report() {
            return report;
        }

        boolean feasible() {
            return feasible;
        }

        double score() {
            return score;
        }

        String note() {
            return note;
        }

        Long candidateId() {
            return candidateId;
        }

        void setCandidateId(Long candidateId) {
            this.candidateId = candidateId;
        }
    }
}
