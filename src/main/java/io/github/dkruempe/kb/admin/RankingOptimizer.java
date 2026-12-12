package io.github.dkruempe.kb.admin;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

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
    private static final String[] TABLE_WEIGHT_VALUES = {"0", "1", "2", "3"};
    private static final String[] TABLE_BOOST_VALUES = {"0", "0.5", "1"};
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
        List<EvalQuestion> tune = EvalSplit.filter(productQuestions, EvalSplit.TUNE,
                policy.budget().splitSeed());
        List<EvalQuestion> validate = EvalSplit.filter(productQuestions, EvalSplit.VALIDATE,
                policy.budget().splitSeed());
        int minimum = policy.quality().minQuestionsPerSplit();
        if (tune.size() < minimum || validate.size() < minimum) {
            throw new IllegalArgumentException("Not enough questions for product "
                    + run.product() + ": tune=" + tune.size() + ", validate=" + validate.size()
                    + ", required=" + minimum);
        }
        EffectiveProductProfile baseline = resolver.resolve(run.product());
        String baselineProfile = profiles.find(run.product())
                .map(row -> row.profileJson()).orElse("{}");
        long baselineRev = profiles.find(run.product()).map(row -> row.rev()).orElse(0L);
        EvalReport baselineTune = evaluate(file, tune, baseline, false);
        EvalReport baselineValidate = evaluate(file, validate, baseline, false);
        String fingerprint = fingerprint(baselineTune);
        run = update(run, baselineTune, baselineProfile, baselineRev, fingerprint, "RUNNING", null);
        progress.update(0, 1, "Baseline complete");

        List<EvalQuestion> sample = sample(tune, policy, 8);
        EvalReport baselineSample = evaluate(file, sample, baseline, false);
        double baselineLatency = latencyP95(file, sample, baseline, policy);
        java.time.Instant deadline = java.time.Instant.now()
                .plusSeconds(policy.budget().maxRuntimeMinutes() * 60L);
        List<Candidate> screen = new ArrayList<>();
        int total = policy.budget().screenCandidates() + policy.budget().fullCandidates()
                + policy.budget().validateCandidates();
        int done = 0;
        for (RankingProfilePayload delta : screenDeltas(baseline.profile(),
                policy.scope().allowedKnobs(), policy.budget().screenCandidates())) {
            if (cancelled.getAsBoolean()) {
                throw new IllegalStateException("Optimizer cancelled");
            }
            checkDeadline(deadline);
            var candidateProfile = apply(baseline, delta);
            EvalReport report = evaluate(file, sample, candidateProfile, false);
            double candidateLatency = latencyP95(file, sample, candidateProfile, policy);
            Candidate candidate = score(delta, candidateProfile, report, baselineSample, policy,
                    false, file, run.product(), candidateLatency, baselineLatency);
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
            double candidateLatency = latencyP95(file, sample, candidate.profile(), policy);
            Candidate scored = score(candidate.delta(), candidate.profile(), report,
                    baselineTune, policy, false, file, run.product(), candidateLatency,
                    baselineLatency);
            full.add(scored);
            persist(runId, scored, "FULL", ++done);
            progress.update(done, total, "Full " + done + "/" + total);
        }
        full.sort(Comparator.comparingDouble(Candidate::score).reversed());
        List<Candidate> finalists = new ArrayList<>();
        for (Candidate candidate : full.stream().limit(policy.budget().validateCandidates())
                .toList()) {
            if (cancelled.getAsBoolean()) {
                throw new IllegalStateException("Optimizer cancelled");
            }
            checkDeadline(deadline);
            EvalReport report = evaluate(file, validate, candidate.profile(), false);
            double candidateLatency = latencyP95(file, sample, candidate.profile(), policy);
            Candidate scored = score(candidate.delta(), candidate.profile(), report,
                    baselineValidate, policy, true, file, run.product(), candidateLatency,
                    baselineLatency);
            finalists.add(scored);
            persist(runId, scored, "VALIDATE", ++done);
            progress.update(done, total, "Validate " + done + "/" + total);
        }
        finalists.sort(Comparator.comparingDouble(Candidate::score).reversed());
        Candidate best = finalists.stream().filter(Candidate::feasible).findFirst().orElse(null);
        run = update(run, baselineTune, baselineProfile, baselineRev, fingerprint, "COMPLETED",
                best == null ? null : best.candidateId());
        progress.update(total, total, best == null ? "No feasible recommendation"
                : "Recommendation ready");
    }

    public void fail(String runId, String message) {
        OptimizerRunRecord run = runs.run(runId).orElse(null);
        if (run == null || "COMPLETED".equals(run.status())) {
            return;
        }
        OptimizerRunRecord failed = new OptimizerRunRecord(run.id(), run.product(),
                run.evalFile(), run.policyJson(), run.baselineJson(), run.baselineRankingRev(),
                run.baselineProfileJson(), run.yamlProfileHash(), "FAILED", run.jobId(),
                run.corpusFingerprint(), run.createdBy(), run.createdAt(), run.startedAt(),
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
        OptimizerRunRecord updated = new OptimizerRunRecord(run.id(), run.product(),
                run.evalFile(), run.policyJson(), json.writeValueAsString(baseline),
                baselineRev, baselineProfile, yamlHash(), status, run.jobId(), fingerprint,
                run.createdBy(), run.createdAt(), run.startedAt(), run.finishedAt(),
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
            double baselineLatency) {
        List<String> reasons = new ArrayList<>();
        double recall = report.recallAtK();
        double baselineRecall = baseline.recallAtK();
        double mrr = report.mrrAtK();
        double baselineMrr = baseline.mrrAtK();
        double strict = report.strictMrrAtK();
        double baselineStrict = baseline.strictMrrAtK();
        if (recall < baselineRecall - policy.quality().maxRecallDrop()) {
            reasons.add("recall drop");
        }
        if (mrr < baselineMrr - policy.quality().maxMrrDrop()) {
            reasons.add("mrr drop");
        }
        if (strict < baselineStrict - policy.quality().maxStrictMrrDrop()) {
            reasons.add("strict mrr drop");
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
            reasons.add("p95 over ceiling");
        }
        boolean tableBranch = profile.profile().getTableBranchEnabled() != null
                ? profile.profile().getTableBranchEnabled()
                : properties.getSearch().isTableBranchEnabled();
        if (report.table().targetTotal() > 0 && tableBranch
                && report.table().sectionTermRate() < 0.80) {
            reasons.add("table term rate below 0.80");
        }
        if (validate && policy.answerability().enabled()) {
            try {
                EvalRunner.NegativeCounts negatives = evals.evaluateNegatives(
                        evalFiles.resolve(policy.answerability().probeFile()), profile, product);
                if (negatives.falsePositiveRate() > policy.answerability().maxFpr()) {
                    reasons.add("answerability FPR over limit");
                }
                if (evals.lastAnswerability().truePositiveRate()
                        < policy.answerability().minTpr()) {
                    reasons.add("answerability TPR below limit");
                }
            } catch (RuntimeException e) {
                reasons.add("answerability not measurable");
            }
        }
        double qualityScore = 0.5 * mrr + 0.3 * recall + 0.2 * strict;
        double latencyScore = ceiling <= 0 ? 1.0 : Math.max(0.0,
                Math.min(1.0, (ceiling - p95) / ceiling));
        double score = policy.objective().qualityWeight() * qualityScore
                + policy.objective().latencyWeight() * latencyScore;
        return new Candidate(delta, profile, report, reasons.isEmpty(), score,
                reasons.isEmpty() ? "feasible" : String.join(", ", reasons));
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

    /** Package-visible for tests: deterministic one-knob deltas. */
    static List<RankingProfilePayload> screenDeltas(KbProperties.ProductProfile baseline,
            List<String> knobs, int limit) {
        List<RankingProfilePayload> result = new ArrayList<>();
        Consumer<RankingProfilePayloadBuilder> ignore = builder -> { };
        for (String knob : knobs) {
            switch (knob) {
                case "bm25Operator" -> {
                    for (String value : new String[] {"AND", "OR"}) {
                        if (!value.equals(baseline.getBm25Operator())) {
                            result.add(new RankingProfilePayloadBuilder().bm25Operator(value)
                                    .build());
                        }
                    }
                }
                case "rrfBm25Weight" -> addNumbers(result, RRF_VALUES,
                        value -> new RankingProfilePayloadBuilder().rrfBm25Weight(
                                parseDouble(value)).build());
                case "rrfVectorWeight" -> addNumbers(result, RRF_VALUES,
                        value -> new RankingProfilePayloadBuilder().rrfVectorWeight(
                                parseDouble(value)).build());
                case "maxChunksPerDoc" -> addNumbers(result,
                        java.util.Arrays.stream(CAP_VALUES).map(String::valueOf).toArray(String[]::new),
                        value -> new RankingProfilePayloadBuilder().maxChunksPerDoc(
                                Integer.parseInt(value)).build());
                case "tableBranchEnabled" -> {
                    for (boolean value : new boolean[] {false, true}) {
                        if (!Boolean.valueOf(value).equals(baseline.getTableBranchEnabled())) {
                            result.add(new RankingProfilePayloadBuilder()
                                    .tableBranchEnabled(value).build());
                        }
                    }
                }
                case "tableBranchWeight" -> addNumbers(result, TABLE_WEIGHT_VALUES,
                        value -> new RankingProfilePayloadBuilder().tableBranchWeight(
                                parseDouble(value)).build());
                case "tableBoost" -> addNumbers(result, TABLE_BOOST_VALUES,
                        value -> new RankingProfilePayloadBuilder().tableBoost(
                                parseDouble(value)).build());
                case "headingTokenRerank" -> {
                    for (boolean value : new boolean[] {false, true}) {
                        if (!Boolean.valueOf(value).equals(baseline.getHeadingTokenRerank())) {
                            result.add(new RankingProfilePayloadBuilder()
                                    .headingTokenRerank(value).build());
                        }
                    }
                }
                case "headingVectorBoost" -> addNumbers(result, HEADING_VALUES,
                        value -> new RankingProfilePayloadBuilder().headingVectorBoost(
                                parseDouble(value)).build());
                case "mmrLambda" -> addNumbers(result, MMR_VALUES,
                        value -> new RankingProfilePayloadBuilder().mmrLambda(
                                parseDouble(value)).build());
                case "crossEncoderEnabled" -> {
                    for (boolean value : new boolean[] {false, true}) {
                        if (!Boolean.valueOf(value).equals(baseline.getCrossEncoderEnabled())) {
                            result.add(new RankingProfilePayloadBuilder()
                                    .crossEncoderEnabled(value).build());
                        }
                    }
                }
                case "crossEncoderTopN" -> addNumbers(result,
                        java.util.Arrays.stream(TOP_N_VALUES).map(String::valueOf)
                                .toArray(String[]::new),
                        value -> new RankingProfilePayloadBuilder().crossEncoderTopN(
                                Integer.parseInt(value)).build());
                case "passageRerankEnabled" -> {
                    for (boolean value : new boolean[] {false, true}) {
                        if (!Boolean.valueOf(value).equals(baseline.getPassageRerankEnabled())) {
                            result.add(new RankingProfilePayloadBuilder()
                                    .passageRerankEnabled(value).build());
                        }
                    }
                }
                case "docAuthorityBoost" -> addNumbers(result, UNIT_VALUES,
                        value -> new RankingProfilePayloadBuilder().docAuthorityBoost(
                                parseDouble(value)).build());
                case "navigationPenalty" -> addNumbers(result, UNIT_VALUES,
                        value -> new RankingProfilePayloadBuilder().navigationPenalty(
                                parseDouble(value)).build());
                case "appendixPenalty" -> addNumbers(result, UNIT_VALUES,
                        value -> new RankingProfilePayloadBuilder().appendixPenalty(
                                parseDouble(value)).build());
                default -> {
                    // Unknown knobs are rejected by the policy codec; keep going defensively.
                }
            }
        }
        result.removeIf(delta -> isNoop(delta, baseline));
        return result.stream().limit(Math.max(1, limit)).toList();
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
