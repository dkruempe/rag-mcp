package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.index.SearchIndex.TermStats;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Characterisation tests that pin the behaviour of {@link AnswerabilityGate}
 * before and after structural refactoring of {@code evaluate}/{@code evaluatePage}.
 */
class AnswerabilityGateCharacterizationTest {

    private static AnswerabilityGate gate(String rule) {
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule(rule);
        return new AnswerabilityGate(new Answerability(), properties);
    }

    private static SearchHit hit(long chunkId, String snippet) {
        return new SearchHit(chunkId, chunkId * 10, "Doc", "uri", "db2-luw", "1.0",
                "PUBLIC_WEB", "APACHE2", "en", "Manual", 1.0, snippet, 1, 20);
    }

    private static SearchHit productHit(long chunkId, String product) {
        return new SearchHit(chunkId, chunkId * 10, "Doc", "uri", product, "1.0",
                "PUBLIC_WEB", "APACHE2", "en", "Manual", 1.0,
                "LOCK TABLE acquires an exclusive lock on the named Db2 table.", 1, 20);
    }

    private static TermStats statsFor(String... tokens) {
        Map<String, Integer> df = new LinkedHashMap<>();
        for (String token : tokens) {
            df.put(token, 100);
        }
        return new TermStats(1000, df);
    }

    private static AnswerabilityGate.Input input(String query, List<SearchHit> page,
            List<SearchHit> ranked, TermStats stats, boolean explain) {
        return new AnswerabilityGate.Input(query, query, false, page, ranked, null, stats,
                Map.of(), null, explain);
    }

    private static final String DB2_QUERY = "How do I lock a table in Db2?";

    @Test
    void v1IsTheDefaultActiveMethodWithoutStats() {
        AnswerabilityGate gate = gate("v1");
        List<SearchHit> hits = List.of(productHit(1L, "db2-luw"));

        AnswerabilityGate.Result result = gate.evaluate(
                input(DB2_QUERY, hits, hits, TermStats.UNAVAILABLE, false));

        assertThat(result.method()).isEqualTo(Answerability.METHOD_V1);
        assertThat(result.verdict().answerable()).isTrue();
        assertThat(result.verdict().reason()).isEqualTo(Answerability.REASON_CONFIDENT);
        assertThat(result.v1()).isNotNull();
        assertThat(result.v2()).isNull();
        assertThat(result.mixed()).isNotNull();
        assertThat(result.strict()).isNull();
        assertThat(result.calibratedProbability()).isNull();
        assertThat(result.calibrationDegraded()).isFalse();
        assertThat(result.confidenceBasis())
                .isEqualTo(SearchResult.CONFIDENCE_BASIS_TERM_COVERAGE);
    }

    @Test
    void v1KeepsActiveMethodEvenWhenStatsProduceAV2Verdict() {
        AnswerabilityGate gate = gate("v1");
        List<SearchHit> hits = List.of(hit(1L, "lock table db2 exclusive"));
        TermStats stats = statsFor("lock", "table", "db2", "how", "do", "i", "a", "in");

        AnswerabilityGate.Result result = gate.evaluate(
                input(DB2_QUERY, hits, hits, stats, false));

        assertThat(result.method()).isEqualTo(Answerability.METHOD_V1);
        assertThat(result.v2()).isNotNull();
        assertThat(result.features()).isNotNull();
    }

    @ParameterizedTest
    @ValueSource(strings = {"v2", "mixed", "strict"})
    void ruleVariantSelectsMatchingMethodAndVerdict(String rule) {
        AnswerabilityGate gate = gate(rule);
        List<SearchHit> hits = List.of(hit(1L, "lock table db2 exclusive"));
        TermStats stats = statsFor("lock", "table", "db2", "how", "do", "i", "a", "in");

        AnswerabilityGate.Result result = gate.evaluate(
                input(DB2_QUERY, hits, hits, stats, false));

        String expectedMethod = switch (rule) {
            case "v2" -> Answerability.METHOD_V2;
            case "mixed" -> Answerability.METHOD_MIXED;
            default -> Answerability.METHOD_STRICT;
        };
        assertThat(result.method()).isEqualTo(expectedMethod);
        assertThat(result.verdict()).isNotNull();
        if ("v2".equals(rule)) {
            assertThat(result.verdict()).isEqualTo(result.v2());
        }
        if ("mixed".equals(rule)) {
            assertThat(result.verdict()).isEqualTo(result.mixed());
        }
        if ("strict".equals(rule)) {
            assertThat(result.strict()).isNotNull();
            assertThat(result.verdict()).isEqualTo(result.strict());
        }
    }

    @Test
    void explainPopulatesStrictEvenWhenV1IsActive() {
        AnswerabilityGate gate = gate("v1");
        List<SearchHit> hits = List.of(productHit(1L, "db2-luw"));

        AnswerabilityGate.Result result = gate.evaluate(
                input(DB2_QUERY, hits, hits, TermStats.UNAVAILABLE, true));

        assertThat(result.method()).isEqualTo(Answerability.METHOD_V1);
        assertThat(result.strict()).isNotNull();
    }

    @Test
    void offsetExhaustedReturnsOffsetStatusWithoutEvaluatingRules() {
        AnswerabilityGate gate = gate("v1");
        List<SearchHit> hits = List.of(hit(1L, "lock table"));

        AnswerabilityGate.Result result = gate.evaluate(
                input(DB2_QUERY, List.of(), hits, TermStats.UNAVAILABLE, false));

        assertThat(result.verdict().reason())
                .isEqualTo(Answerability.REASON_OFFSET_EXHAUSTED);
        assertThat(result.v1().reason()).isEqualTo(Answerability.REASON_OFFSET_EXHAUSTED);
        assertThat(result.status()).isEqualTo(SearchResult.STATUS_OFFSET_EXHAUSTED);
        assertThat(result.method()).isEqualTo(Answerability.METHOD_V1);
        assertThat(result.v2()).isNull();
        assertThat(result.strict()).isNull();
    }

    @Test
    void emptyPageAndEmptyRankedReturnsUnanswerableEmptyVerdict() {
        AnswerabilityGate gate = gate("v1");

        AnswerabilityGate.Result result = gate.evaluate(
                input(DB2_QUERY, List.of(), List.of(), TermStats.UNAVAILABLE, false));

        assertThat(result.verdict()).isNotNull();
        assertThat(result.verdict().answerable()).isFalse();
        assertThat(result.method()).isEqualTo(Answerability.METHOD_V1);
        assertThat(result.status()).isEqualTo(AnswerabilityGate.statusOf(result.verdict()));
        assertThat(result.v2()).isNull();
        assertThat(result.strict()).isNull();
    }

    @Test
    void calibratedRuleFallsBackToV1WhenModelIsUnavailable() {
        AnswerabilityGate gate = gate("calibrated");
        gate.useCalibratedModel(null);
        List<SearchHit> hits = List.of(hit(1L, "lock table db2 exclusive"));
        TermStats stats = statsFor("lock", "table", "db2", "how", "do", "i", "a", "in");

        AnswerabilityGate.Result result = gate.evaluate(
                input(DB2_QUERY, hits, hits, stats, false));

        assertThat(result.method()).isEqualTo(Answerability.METHOD_V1);
        assertThat(result.calibrationDegraded()).isTrue();
        assertThat(result.calibratedProbability()).isNull();
        assertThat(result.verdict()).isEqualTo(result.v1());
    }

    @Test
    void calibratedRuleWithModelUsesModelMethodAndCalibratedConfidenceBasis() {
        AnswerabilityGate gate = gate("calibrated");
        int width = AnswerabilityFeatures.NAMES.size();
        double[] zeros = new double[width];
        double[] deviations = new double[width];
        Arrays.fill(deviations, 1.0);
        double[] weights = new double[width];
        AnswerabilityModel model = new AnswerabilityModel(zeros, deviations, weights, 0.0,
                1.0, 10.0, 0.5, new Properties());
        gate.useCalibratedModel(model);
        List<SearchHit> hits = List.of(hit(1L, "lock table db2 exclusive"));
        TermStats stats = statsFor("lock", "table", "db2", "how", "do", "i", "a", "in");

        AnswerabilityGate.Result result = gate.evaluate(
                input(DB2_QUERY, hits, hits, stats, false));

        assertThat(result.method()).isEqualTo(AnswerabilityModel.METHOD);
        assertThat(result.calibrationDegraded()).isFalse();
        assertThat(result.calibratedProbability()).isNotNull();
        assertThat(result.calibratedProbability()).isGreaterThan(0.5);
        assertThat(result.confidenceBasis())
                .isEqualTo(SearchResult.CONFIDENCE_BASIS_CALIBRATED);
        assertThat(result.verdict().answerable()).isTrue();
    }

    @Test
    void statusOfNullIsInsufficientEvidence() {
        assertThat(AnswerabilityGate.statusOf(null))
                .isEqualTo(SearchResult.STATUS_INSUFFICIENT_EVIDENCE);
    }
}
