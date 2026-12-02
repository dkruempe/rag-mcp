package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.index.SearchIndex.TermStats;
import org.junit.jupiter.api.Test;

class AnswerabilityFeaturesTest {

    @Test
    void computesIdfWeightedCoverageAndRareTokenHit() {
        SearchHit top = hit(1L, 1, 1, "alpha beta passage");
        SearchHit second = hit(2L, 2, 2, "gamma passage");
        TermStats stats = new TermStats(100, Map.of("alpha", 1, "beta", 10, "gamma", 1));

        AnswerabilityFeatures features = AnswerabilityFeatures.extract(
                "alpha beta gamma", List.of(top, second), null, null, stats,
                Map.of(1L, 0.81, 2L, 0.74), false);

        double alpha = idf(1);
        double beta = idf(10);
        double gamma = idf(1);
        double total = alpha + beta + gamma;
        assertThat(features.idfCoverageTop1()).isCloseTo((alpha + beta) / total, within(1e-9));
        assertThat(features.idfCoverageTop5()).isCloseTo(1.0, within(1e-9));
        assertThat(features.rareTokenHit()).isEqualTo(1.0);
        assertThat(features.maxCosine()).isEqualTo(0.81);
        assertThat(features.german()).isZero();
        assertThat(features.queryTokens()).isEqualTo(3.0);
    }

    @Test
    void flagsGermanAndAbsentIdentifiers() {
        SearchHit top = hit(1L, 1, 1, "Die Tabelle wird gesperrt");
        AnswerabilityFeatures features = AnswerabilityFeatures.extract(
                "Wie sperre ich SQLCODE -803?", List.of(top), null, null,
                new TermStats(100, Map.of("sperre", 5)), Map.of(), true);

        assertThat(features.german()).isEqualTo(1.0);
        assertThat(features.identifierPresent()).isZero();
    }

    @Test
    void identifierPresentWhenTheCodeAppearsInTheWindow() {
        SearchHit top = hit(1L, 1, 1, "unrelated");
        SearchHit second = hit(2L, 2, 2, "reported as SQLCODE -803");
        AnswerabilityFeatures features = AnswerabilityFeatures.extract(
                "What does SQLCODE -803 mean?", List.of(top, second), null, null,
                new TermStats(100, Map.of()), Map.of(), false);

        assertThat(features.identifierPresent()).isEqualTo(1.0);
    }

    @Test
    void hlasmUppercaseKeywordsMatchLowercaseEvidence() {
        SearchHit top = hit(1L, 1, 1, "the using instruction establishes addressability");
        TermStats stats = new TermStats(100, Map.of("using", 1, "instruction", 10));

        AnswerabilityFeatures features = AnswerabilityFeatures.extract(
                "USING instruction", List.of(top), null, null, stats, Map.of(), false);

        assertThat(features.idfCoverageTop1()).isEqualTo(1.0);
        assertThat(features.rareTokenHit()).isEqualTo(1.0);
    }

    @Test
    void kendallTauMeasuresRankAgreement() {
        assertThat(AnswerabilityFeatures.kendallTau(List.of(
                hit(1L, 1, 1, "a"), hit(2L, 2, 2, "b"), hit(3L, 3, 3, "c"))))
                .isCloseTo(1.0, within(1e-9));
        assertThat(AnswerabilityFeatures.kendallTau(List.of(
                hit(1L, 3, 1, "a"), hit(2L, 2, 2, "b"), hit(3L, 1, 3, "c"))))
                .isCloseTo(-1.0, within(1e-9));
        assertThat(AnswerabilityFeatures.kendallTau(List.of(
                hit(1L, 1, 1, "a")))).isZero();
    }

    @Test
    void emptyHitsAndEmptyQueriesStayAtZero() {
        AnswerabilityFeatures emptyHits = AnswerabilityFeatures.extract(
                "alpha beta", List.of(), null, null, new TermStats(10, Map.of("alpha", 1)),
                Map.of(), true);
        assertThat(emptyHits.idfCoverageTop5()).isZero();
        assertThat(emptyHits.german()).isEqualTo(1.0);

        AnswerabilityFeatures stopwordOnly = AnswerabilityFeatures.extract(
                "the and of", List.of(hit(1L, 1, 1, "passage")), null, null,
                new TermStats(10, Map.of()), Map.of(), false);
        assertThat(stopwordOnly.queryTokens()).isZero();
        assertThat(stopwordOnly.idfCoverageTop1()).isZero();
    }

    private static double idf(int df) {
        int docCount = 100;
        return Math.log(1.0 + (docCount - df + 0.5) / (df + 0.5));
    }

    private static SearchHit hit(long chunkId, int keywordRank, int vectorRank, String snippet) {
        return new SearchHit(chunkId, 1L, "Title", "uri", "demo", "1.0", "PUBLIC_WEB",
                "APACHE2", "en", "Manual", 1.0, snippet, 1, 2, null, null,
                keywordRank, vectorRank, "prose", 0, 1.0, 1.0);
    }
}
