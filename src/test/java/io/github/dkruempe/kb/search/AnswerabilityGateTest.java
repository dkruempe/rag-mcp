package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.index.SearchIndex.TermStats;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.junit.jupiter.api.Test;

class AnswerabilityGateTest {

    @ParameterizedTest
    @ValueSource(strings = {"v1", "mixed", "v2"})
    void answerableOriginalGermanVerdictIsNotVetoedByHigherConfidenceExpandedVerdict(
            String rule) {
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule(rule);
        AnswerabilityGate gate = new AnswerabilityGate(new Answerability(), properties);

        String original = "SQLCODE -803 foo bar baz qux quux corge grault";
        String expanded = "alpha beta gamma delta epsilon zeta eta theta";
        List<SearchHit> hits = List.of(hit(1L, "SQLCODE -803 alpha beta gamma"));
        Map<String, Integer> df = new LinkedHashMap<>();
        for (String token : List.of("sqlcode", "803", "foo", "bar", "baz", "qux", "quux",
                "corge", "grault", "alpha", "beta", "gamma", "delta", "epsilon", "zeta",
                "eta", "theta")) {
            df.put(token, 100);
        }
        TermStats stats = new TermStats(1000, df);

        AnswerabilityGate.Result result = gate.evaluate(new AnswerabilityGate.Input(
                original, expanded, true, hits, hits, null, stats, Map.of(), null, false));

        Answerability.Verdict expandedOnly = new Answerability().evaluate(
                expanded, hits, null, null, Answerability.DEFAULT_THRESHOLD_GERMAN);
        assertThat(expandedOnly.answerable()).isFalse();
        assertThat(expandedOnly.confidence()).isGreaterThan(result.verdict().confidence());
        assertThat(result.verdict().answerable()).isTrue();
    }

    @Test
    void topProductMatchingButForeignProductWindowStillOverrides() {
        AnswerabilityGate.Result result = evaluateProducts(
                "How do I lock a table in Db2?",
                List.of(productHit(1L, "db2-luw"), productHit(2L, "cics"),
                        productHit(3L, "cics"), productHit(4L, "cics"),
                        productHit(5L, "cics")));

        assertThat(result.verdict().answerable()).isFalse();
        assertThat(result.verdict().reason()).isEqualTo(Answerability.REASON_PRODUCT_MISMATCH);
    }

    @Test
    void nullTopProductWithAMatchingHitInTheWindowDoesNotOverride() {
        AnswerabilityGate.Result result = evaluateProducts(
                "How do I lock a table in Db2?",
                List.of(productHit(1L, null), productHit(2L, "cics"),
                        productHit(3L, "db2-luw")));

        assertThat(result.verdict().answerable()).isTrue();
        assertThat(result.verdict().reason()).isEqualTo(Answerability.REASON_CONFIDENT);
    }

    @Test
    void nullTopProductWithOnlyForeignProductsInTheWindowOverrides() {
        AnswerabilityGate.Result result = evaluateProducts(
                "How do I lock a table in Db2?",
                List.of(productHit(1L, null), productHit(2L, "cics"),
                        productHit(3L, "cics")));

        assertThat(result.verdict().answerable()).isFalse();
        assertThat(result.verdict().reason()).isEqualTo(Answerability.REASON_PRODUCT_MISMATCH);
    }

    @Test
    void nullProductsNeverTriggerTheMismatchOverride() {
        AnswerabilityGate.Result result = evaluateProducts(
                "How do I lock a table in Db2?",
                List.of(productHit(1L, null), productHit(2L, null)));

        assertThat(result.verdict().answerable()).isTrue();
        assertThat(result.verdict().reason()).isEqualTo(Answerability.REASON_CONFIDENT);
    }

    @Test
    void normalSingleProductWindowKeepsTheGateVerdict() {
        AnswerabilityGate.Result result = evaluateProducts(
                "How do I lock a table in Db2?",
                List.of(productHit(1L, "db2-luw"), productHit(2L, "db2-luw")));

        assertThat(result.verdict().answerable()).isTrue();
        assertThat(result.verdict().reason()).isEqualTo(Answerability.REASON_CONFIDENT);
    }

    @Test
    void zeroCoverageLowCoverageStaysInsufficientEvidence() {
        Answerability.Verdict verdict = new Answerability.Verdict(false, 0.0, 0.0, 0.0, false,
                Answerability.REASON_LOW_COVERAGE);

        assertThat(AnswerabilityGate.statusOf(verdict))
                .isEqualTo(SearchResult.STATUS_INSUFFICIENT_EVIDENCE)
                .isNotEqualTo(SearchResult.STATUS_NO_MATCH);
    }

    @Test
    void noMatchReasonIsTheOnlySourceOfNoMatchStatus() {
        Answerability.Verdict noMatch = new Answerability.Verdict(false, 0.0, 0.0, 0.0, false,
                Answerability.REASON_NO_MATCH);
        Answerability.Verdict lowCoverage = new Answerability.Verdict(false, 0.2, 0.2, 0.2, false,
                Answerability.REASON_LOW_COVERAGE);

        assertThat(AnswerabilityGate.statusOf(noMatch)).isEqualTo(SearchResult.STATUS_NO_MATCH);
        assertThat(AnswerabilityGate.statusOf(lowCoverage))
                .isEqualTo(SearchResult.STATUS_INSUFFICIENT_EVIDENCE);
    }

    private static AnswerabilityGate.Result evaluateProducts(String query,
            List<SearchHit> hits) {
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule("mixed");
        AnswerabilityGate gate = new AnswerabilityGate(new Answerability(), properties);
        return gate.evaluate(new AnswerabilityGate.Input(query, query, false, hits, hits, null,
                TermStats.UNAVAILABLE, Map.of(), null, false));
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
}
