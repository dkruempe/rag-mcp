package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.index.SearchIndex.ProductTermStats;
import org.junit.jupiter.api.Test;

class ProductEvidenceTest {

    private static final ProductEvidence.Config CONFIG = ProductEvidence.Config.DEFAULT;

    @Test
    void aRareTermConcentratedInASmallProductWinsOverTheLargestCorpus() {
        ProductTermStats stats = stats(
                Map.of("spring-boot", 100, "postgresql", 1000, "db2-zos", 50),
                Map.of("sqlcode", Map.of("db2-zos", 40)));

        ProductEvidence.Decision decision =
                ProductEvidence.analyze(null, List.of("sqlcode"), stats, CONFIG);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.CLEAR);
        assertThat(decision.product()).isEqualTo("db2-zos");
        assertThat(decision.reason()).isEqualTo("clear_margin");
    }

    @Test
    void equallySupportedProductsAreAmbiguousAndStayUnscoped() {
        ProductTermStats stats = stats(
                Map.of("db2-luw", 100, "postgresql", 1000),
                Map.of("lock", Map.of("db2-luw", 20, "postgresql", 200)));

        ProductEvidence.Decision decision =
                ProductEvidence.analyze(null, List.of("lock"), stats, CONFIG);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.AMBIGUOUS);
        assertThat(decision.product()).isNull();
        assertThat(decision.scoped()).isFalse();
        assertThat(decision.reason()).isEqualTo("ambiguous_products");
    }

    @Test
    void unknownTermsProduceNoEvidence() {
        ProductTermStats stats = stats(Map.of("db2-luw", 10), Map.of("unheardof", Map.of()));

        ProductEvidence.Decision decision =
                ProductEvidence.analyze(null, List.of("unheardof"), stats, CONFIG);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.NONE);
        assertThat(decision.product()).isNull();
    }

    @Test
    void missingStatisticsAreReportedNotGuessed() {
        ProductEvidence.Decision decision = ProductEvidence.analyze(null,
                List.of("sqlcode"), ProductTermStats.UNAVAILABLE, CONFIG);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.NONE);
        assertThat(decision.reason()).isEqualTo("no_statistics");
    }

    @Test
    void aProductCoveringTooFewQueryTermsIsWeakNotClear() {
        ProductTermStats stats = stats(
                Map.of("a", 100, "b", 100),
                Map.of("sqlcode", Map.of("a", 20),
                        "commarea", Map.of("b", 20)));
        ProductEvidence.Config strictCoverage = new ProductEvidence.Config(
                0.2, 1.6, 1.25, 0.6, 20.0, 0.3);

        ProductEvidence.Decision decision = ProductEvidence.analyze(null,
                List.of("sqlcode", "commarea"), stats, strictCoverage);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.WEAK);
        assertThat(decision.reason()).isEqualTo("low_coverage");
        assertThat(decision.product()).isNull();
    }

    @Test
    void anExplicitProductContradictedByStrongEvidenceIsAConflictAndNeverOverridden() {
        ProductTermStats stats = stats(
                Map.of("db2-luw", 1000, "cics", 100),
                Map.of("commarea", Map.of("cics", 80)));

        ProductEvidence.Decision decision =
                ProductEvidence.analyze("db2-luw", List.of("commarea"), stats, CONFIG);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.CONFLICT);
        assertThat(decision.product()).isNull();
        assertThat(decision.explicitProduct()).isEqualTo("db2-luw");
        assertThat(decision.bestProduct()).isEqualTo("cics");
    }

    @Test
    void anExplicitProductSupportedByTheEvidenceStaysScoped() {
        ProductTermStats stats = stats(
                Map.of("db2-luw", 100, "cics", 100),
                Map.of("sqlcode", Map.of("db2-luw", 60)));

        ProductEvidence.Decision decision =
                ProductEvidence.analyze("db2-luw", List.of("sqlcode"), stats, CONFIG);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.CLEAR);
        assertThat(decision.product()).isEqualTo("db2-luw");
        assertThat(decision.reason()).isEqualTo("explicit_product");
    }

    @Test
    void bothDb2PlatformsMergeIntoTheAlias() {
        ProductTermStats stats = stats(
                Map.of("db2-luw", 9, "db2-zos", 1, "postgresql", 1000),
                Map.of("sqlcode", Map.of("db2-luw", 5, "db2-zos", 1),
                        "sqlstate", Map.of("db2-luw", 4, "db2-zos", 1)));

        ProductEvidence.Decision decision = ProductEvidence.analyze(null,
                List.of("sqlcode", "sqlstate"), stats, CONFIG);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.CLEAR);
        assertThat(decision.product()).isEqualTo("db2");
    }

    @Test
    void veryCommonTermsAreIgnoredInsteadOfFavouringTheLargestCorpus() {
        ProductTermStats stats = stats(
                Map.of("postgresql", 1000, "cics", 10),
                Map.of("table", Map.of("postgresql", 700, "cics", 8)));

        ProductEvidence.Decision decision =
                ProductEvidence.analyze(null, List.of("table"), stats, CONFIG);

        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.NONE);
        assertThat(decision.reason()).isEqualTo("no_informative_terms");
    }

    @Test
    void theMinimumRawScoreThresholdIsComparedAgainstRawEvidence() {
        ProductTermStats stats = stats(
                Map.of("a", 100, "b", 100),
                Map.of("alpha", Map.of("a", 30, "b", 25)));
        ProductEvidence.Config threshold = new ProductEvidence.Config(
                0.80, 1.05, 1.05, 0.45, 20.0, 0.3);

        ProductEvidence.Decision decision =
                ProductEvidence.analyze(null, List.of("alpha"), stats, threshold);

        // The normalized score of the best product is always 1.0; the threshold
        // must compare the raw weighted evidence (about 0.73 here).
        assertThat(decision.strength()).isEqualTo(ProductEvidence.Strength.NONE);
        assertThat(decision.reason()).isEqualTo("insufficient_evidence");
    }

    @Test
    void headingStatisticsBlendIntoEvidenceWhenWeighted() {
        ProductTermStats bodyOnly = new ProductTermStats(200,
                Map.of("a", 100, "b", 100),
                Map.of("alpha", Map.of("a", 20, "b", 20)),
                Map.of("alpha", Map.of("a", 80, "b", 0)));

        ProductEvidence.Decision withoutHeading = ProductEvidence.analyze(null,
                List.of("alpha"), bodyOnly, CONFIG, 0.0);
        ProductEvidence.Decision withHeading = ProductEvidence.analyze(null,
                List.of("alpha"), bodyOnly, CONFIG, 2.0);

        assertThat(bodyOnly.headingDf("a", "alpha")).isEqualTo(80);
        assertThat(bodyOnly.headingDf("b", "alpha")).isZero();
        assertThat(withHeading.scores().get(0).rawScore())
                .isGreaterThan(withoutHeading.scores().get(0).rawScore());
        assertThat(withHeading.scores().get(0).product()).isEqualTo("a");
    }

    @Test
    void scoresAreNormalizedAndExposeCoverage() {
        ProductTermStats stats = stats(
                Map.of("a", 100, "b", 100),
                Map.of("alpha", Map.of("a", 30), "beta", Map.of("a", 30)));

        ProductEvidence.Decision decision =
                ProductEvidence.analyze(null, List.of("alpha", "beta"), stats, CONFIG);

        assertThat(decision.scores()).isNotEmpty();
        assertThat(decision.scores().get(0).score()).isEqualTo(1.0);
        assertThat(decision.scores().get(0).coverage()).isEqualTo(1.0);
        assertThat(decision.toMap(2)).containsEntry("strength", "clear");
    }

    private static ProductTermStats stats(Map<String, Integer> productDocs,
            Map<String, Map<String, Integer>> docFreqByProduct) {
        int docCount = productDocs.values().stream().mapToInt(Integer::intValue).sum();
        Map<String, Map<String, Integer>> frequencies = new LinkedHashMap<>();
        docFreqByProduct.forEach((token, perProduct) ->
                frequencies.put(token, new LinkedHashMap<>(perProduct)));
        return new ProductTermStats(docCount, productDocs, frequencies);
    }
}
