package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicLong;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.config.RankingOptimizationPolicyCodec;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.eval.EvalReport;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.eval.EvalSplit;
import io.github.dkruempe.kb.search.EffectiveProductProfile;
import io.github.dkruempe.kb.search.RankingProfileResolver;
import io.github.dkruempe.kb.store.OptimizerCandidateRecord;
import io.github.dkruempe.kb.store.OptimizerRepository;
import io.github.dkruempe.kb.store.OptimizerRunRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Exercises the full {@link RankingOptimizer#run} pipeline with mocked eval
 * reports: baseline, screen, full and holdout stages, plus the score-gain
 * recommendation gate. No real index or search is involved.
 */
class RankingOptimizerRunTest {

    private static final long SEED = 42L;

    @TempDir
    Path tempDir;

    private final EvalRunner evals = mock(EvalRunner.class);
    private final EvalFileResolver evalFiles = mock(EvalFileResolver.class);
    private final OptimizerRepository runs = mock(OptimizerRepository.class);
    private final RankingProfileRepository profiles = mock(RankingProfileRepository.class);
    private final RankingProfileResolver resolver = mock(RankingProfileResolver.class);
    private final RankingOptimizationPolicyCodec policyCodec = new RankingOptimizationPolicyCodec();
    private final RankingProfileCodec profileCodec = new RankingProfileCodec();
    private final KbProperties properties = new KbProperties();
    private final List<OptimizerCandidateRecord> persisted = new ArrayList<>();
    private final List<String> progress = new ArrayList<>();
    private final AtomicLong ids = new AtomicLong();
    private final JsonMapper json = JsonMapper.builder().build();

    private Set<String> tuneIds;
    private Set<String> validateIds;
    private RankingOptimizer optimizer;
    private EvalReport.TableMetrics table = EvalReport.TableMetrics.EMPTY;
    private EvalReport tuneOverride;
    private EvalReport badTuneOverride;

    @BeforeEach
    void setUp() throws IOException {
        Path file = writeEvalSet();
        when(evalFiles.resolve("test.yaml")).thenReturn(file);

        KbProperties.ProductProfile baselineProfile = new KbProperties.ProductProfile();
        baselineProfile.setMmrLambda(0.9);
        when(resolver.resolve("test")).thenReturn(new EffectiveProductProfile("test", null, null,
                baselineProfile));
        when(profiles.find("test")).thenReturn(Optional.empty());

        when(evals.lastAnswerability())
                .thenReturn(new EvalRunner.AnswerabilityCounts(0, 0, 0, 0));
        when(evals.lastStrictAnswerability())
                .thenReturn(new EvalRunner.AnswerabilityCounts(0, 0, 0, 0));
        when(evals.run(any(), any(), any())).thenAnswer(invocation -> {
            EvalRunner.EvalRunConfig config = invocation.getArgument(2);
            Double mmr = config.override().profile().getMmrLambda();
            boolean validate = !config.questionIds().isEmpty()
                    && validateIds.containsAll(config.questionIds());
            return answer(mmr, validate, table);
        });
        when(runs.insertCandidate(any())).thenAnswer(invocation -> {
            OptimizerCandidateRecord candidate = invocation.getArgument(0);
            OptimizerCandidateRecord stored = new OptimizerCandidateRecord(ids.incrementAndGet(),
                    candidate.runId(), candidate.seq(), candidate.stage(),
                    candidate.profileJson(), candidate.metricsJson(), candidate.feasible(),
                    candidate.score(), candidate.note(), candidate.capturedAt());
            persisted.add(stored);
            return stored;
        });

        optimizer = new RankingOptimizer(evals, evalFiles, runs, profiles, resolver, policyCodec,
                profileCodec, properties);
    }

    @Test
    void runsEveryStageAndRecommendsTheHoldoutCandidate() throws Exception {
        execute(policy(0.005));

        assertThat(persisted).extracting(OptimizerCandidateRecord::stage)
                .containsExactly("BASELINE", "SCREEN", "SCREEN", "FULL", "VALIDATE");
        assertThat(persisted).extracting(OptimizerCandidateRecord::seq)
                .containsExactly(0, 1, 2, 3, 4);

        OptimizerCandidateRecord baseline = persisted.get(0);
        assertThat(baseline.profileJson()).isEqualTo("{\"version\":1}");
        assertThat(baseline.feasible()).isTrue();
        assertThat(baseline.score()).isGreaterThan(0.0);
        JsonNode baselineMetrics = json.readTree(baseline.metricsJson());
        assertThat(baselineMetrics.get("recallAtK").asDouble()).isEqualTo(0.90);
        assertThat(baselineMetrics.get("mrrAtK").asDouble()).isEqualTo(0.70);
        assertThat(baselineMetrics.get("p95LatencyMs").asLong()).isEqualTo(50L);

        OptimizerCandidateRecord full = persisted.get(3);
        OptimizerCandidateRecord validate = persisted.get(4);
        assertThat(full.profileJson()).contains("\"mmrLambda\":0.7");
        assertThat(validate.profileJson()).isEqualTo(full.profileJson());
        // The holdout report (0.85 MRR) only adds the gate; the tune score survives.
        assertThat(validate.score()).isEqualTo(full.score());

        OptimizerRunRecord finalUpdate = lastUpdate();
        assertThat(finalUpdate.status()).isEqualTo("COMPLETED");
        assertThat(finalUpdate.recommendationCandidateId()).isEqualTo(validate.id());
        assertThat(finalUpdate.startedAt()).isNotNull();
        assertThat(finalUpdate.finishedAt()).isNotNull();
        assertThat(progress).last().isEqualTo("Recommendation ready");
    }

    @Test
    void noRecommendationWhenTheMinimumScoreGainIsNotMet() throws Exception {
        execute(policy(1.0));

        OptimizerRunRecord finalUpdate = lastUpdate();
        assertThat(finalUpdate.status()).isEqualTo("COMPLETED");
        assertThat(finalUpdate.recommendationCandidateId()).isNull();
        assertThat(progress).last()
                .isEqualTo("No candidate beat the baseline score by 1.0");
    }

    @Test
    void doesNotRecommendACandidateThatFailsTheTuneGate() throws Exception {
        // Higher score than the baseline but a 0.05 recall drop on the tune half.
        tuneOverride = report(0.85, 0.90, 0.90, 50, table);
        try {
            execute(policy(0.0));
        } finally {
            tuneOverride = null;
        }

        OptimizerCandidateRecord full = persisted.get(3);
        OptimizerCandidateRecord validate = persisted.get(4);
        assertThat(full.feasible()).isFalse();
        assertThat(full.note()).contains("recall drop");
        assertThat(validate.feasible()).isFalse();
        assertThat(validate.note()).contains("recall drop");

        OptimizerRunRecord finalUpdate = lastUpdate();
        assertThat(finalUpdate.status()).isEqualTo("COMPLETED");
        assertThat(finalUpdate.recommendationCandidateId()).isNull();
    }

    @Test
    void validatesTheFeasibleFinalistBeforeTheInfeasibleHigherScore() throws Exception {
        // Higher tune score than the 0.7 candidate but a 0.05 recall drop, so it is
        // infeasible and must not consume the single validate slot.
        badTuneOverride = report(0.85, 0.90, 0.90, 50, table);
        try {
            execute(finalistPolicy());
        } finally {
            badTuneOverride = null;
        }

        List<OptimizerCandidateRecord> fullRows = persisted.stream()
                .filter(candidate -> "FULL".equals(candidate.stage())).toList();
        assertThat(fullRows).anySatisfy(candidate -> {
            assertThat(candidate.profileJson()).contains("\"mmrLambda\":0.5");
            assertThat(candidate.feasible()).isFalse();
            assertThat(candidate.note()).contains("recall drop");
        });
        assertThat(fullRows).anySatisfy(candidate -> {
            assertThat(candidate.profileJson()).contains("\"mmrLambda\":0.7");
            assertThat(candidate.feasible()).isTrue();
        });

        OptimizerCandidateRecord validate = persisted.stream()
                .filter(candidate -> "VALIDATE".equals(candidate.stage()))
                .findFirst().orElseThrow();
        assertThat(validate.profileJson()).contains("\"mmrLambda\":0.7");
        assertThat(validate.feasible()).isTrue();

        OptimizerRunRecord finalUpdate = lastUpdate();
        assertThat(finalUpdate.recommendationCandidateId()).isEqualTo(validate.id());
    }

    @Test
    void keepsTableKnobsWhenTheEvalHasTableGoldWithoutHits() throws Exception {
        table = tableMetrics(4);

        execute(policy(0.005, List.of("tableBoost")));

        assertThat(persisted).extracting(OptimizerCandidateRecord::stage)
                .containsExactly("BASELINE", "SCREEN", "SCREEN", "FULL", "VALIDATE");
        assertThat(persisted).extracting(OptimizerCandidateRecord::profileJson)
                .anyMatch(profile -> profile.contains("tableBoost"));
        assertThat(lastUpdate().status()).isEqualTo("COMPLETED");
    }

    @Test
    void throwsBeforeRunningWhenOnlyTableKnobsAreAllowedAndTheEvalHasNoTableGold() {
        assertThatThrownBy(() -> execute(policy(0.005, List.of("tableBoost"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("No screenable knobs")
                .hasMessageContaining("table targets");

        verify(runs, never()).updateRun(any());
    }

    @Test
    void failBeforeRunningStampsStartedAt() throws Exception {
        OptimizerRunRecord queued = new OptimizerRunRecord("run-1", "test", "test.yaml",
                policyCodec.write(policy(0.005)), null, 0L, null, null, "QUEUED", null, null,
                "admin", Instant.now(), null, null, null, null, null, null, null, null, null,
                0L);
        when(runs.run("run-1")).thenReturn(Optional.of(queued));

        optimizer.fail("run-1", "boom");

        OptimizerRunRecord failed = lastUpdate();
        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.startedAt()).isNotNull();
        assertThat(failed.finishedAt()).isNotNull();
    }

    private void execute(RankingOptimizationPolicy policy) throws Exception {
        OptimizerRunRecord run = new OptimizerRunRecord("run-1", "test", "test.yaml",
                policyCodec.write(policy), null, 0L, null, null, "QUEUED", null, null, "admin",
                Instant.now(), null, null, null, null, null, null, null, null, null, 0L);
        when(runs.run("run-1")).thenReturn(Optional.of(run));

        optimizer.run("run-1", (completed, total, message) -> progress.add(message),
                () -> false);
    }

    private OptimizerRunRecord lastUpdate() {
        ArgumentCaptor<OptimizerRunRecord> updates =
                ArgumentCaptor.forClass(OptimizerRunRecord.class);
        verify(runs, atLeastOnce()).updateRun(updates.capture());
        return updates.getValue();
    }

    private static RankingOptimizationPolicy policy(double minScoreGain) {
        return policy(minScoreGain, List.of("mmrLambda"));
    }

    private static RankingOptimizationPolicy policy(double minScoreGain, List<String> knobs) {
        RankingOptimizationPolicy defaults = RankingOptimizationPolicy.defaults();
        return new RankingOptimizationPolicy(defaults.version(),
                new RankingOptimizationPolicy.Quality(0.02, 0.02, 0.02, 10, 20, false,
                        minScoreGain),
                new RankingOptimizationPolicy.Answerability(false, 0.10, 0.90, "strict",
                        "answerability-negatives.yaml"),
                new RankingOptimizationPolicy.Performance(0.10, 150.0, 400.0, 1),
                defaults.objective(),
                new RankingOptimizationPolicy.Budget(2, 1, 1, 5, SEED),
                new RankingOptimizationPolicy.Scope(knobs),
                defaults.safety());
    }

    private static RankingOptimizationPolicy finalistPolicy() {
        RankingOptimizationPolicy defaults = RankingOptimizationPolicy.defaults();
        return new RankingOptimizationPolicy(defaults.version(),
                new RankingOptimizationPolicy.Quality(0.02, 0.02, 0.02, 10, 20, false, 0.0),
                new RankingOptimizationPolicy.Answerability(false, 0.10, 0.90, "strict",
                        "answerability-negatives.yaml"),
                new RankingOptimizationPolicy.Performance(0.10, 150.0, 400.0, 1),
                defaults.objective(),
                new RankingOptimizationPolicy.Budget(2, 2, 1, 5, SEED),
                new RankingOptimizationPolicy.Scope(List.of("mmrLambda")),
                defaults.safety());
    }

    private EvalReport answer(Double mmr, boolean validate,
            EvalReport.TableMetrics table) {
        if (validate) {
            if (Double.valueOf(0.5).equals(mmr)) {
                return report(0.90, 0.70, 0.70, 50, table);
            }
            return report(0.98, 0.85, 0.85, 50, table);
        }
        if (mmr == null || Double.valueOf(0.9).equals(mmr)) {
            return report(0.90, 0.70, 0.70, 50, table);
        }
        if (Double.valueOf(0.5).equals(mmr)) {
            if (badTuneOverride != null) {
                return badTuneOverride;
            }
            return report(0.88, 0.68, 0.68, 50, table);
        }
        if (Double.valueOf(0.7).equals(mmr)) {
            if (tuneOverride != null) {
                return tuneOverride;
            }
            return report(0.95, 0.80, 0.80, 50, table);
        }
        return report(0.90, 0.70, 0.70, 50, table);
    }

    private static EvalReport report(double recall, double mrr, double strictMrr, long p95,
            EvalReport.TableMetrics table) {
        return new EvalReport(Instant.now().toString(), "test.yaml", 10, "hybrid", false,
                10, 10, 0, recall, mrr, recall, strictMrr, p95, p95, 0, 0, 0, 0, 0,
                List.of(), List.of(), table, null);
    }

    private static EvalReport.TableMetrics tableMetrics(long targetTotal) {
        return new EvalReport.TableMetrics(0, 0, 0, 0, 0, 1.0, 0, targetTotal,
                List.of(), List.of(), List.of(), 0, 0, 0, 0, null, null, null, false, 0, 0, 0,
                0, 0, 0, 0, 0, false, null, null, false);
    }

    private Path writeEvalSet() throws IOException {
        StringBuilder yaml = new StringBuilder("version: 1\nquestions:\n");
        tuneIds = new LinkedHashSet<>();
        validateIds = new LinkedHashSet<>();
        int index = 0;
        while (tuneIds.size() < 10 || validateIds.size() < 10) {
            String id = "q-test-" + index++;
            if (EvalSplit.isTune(id, SEED)) {
                if (tuneIds.size() >= 10) {
                    continue;
                }
                tuneIds.add(id);
            } else {
                if (validateIds.size() >= 10) {
                    continue;
                }
                validateIds.add(id);
            }
            yaml.append("  - id: ").append(id).append('\n')
                    .append("    question: question ").append(id).append('\n')
                    .append("    source: test-source\n")
                    .append("    product: test\n")
                    .append("    title_regex: \".*\"\n");
        }
        Path file = tempDir.resolve("test.yaml");
        Files.writeString(file, yaml.toString());
        return file;
    }
}
