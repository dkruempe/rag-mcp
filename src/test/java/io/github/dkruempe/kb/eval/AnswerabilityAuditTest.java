package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class AnswerabilityAuditTest {

    @Test
    void derivesProbeCountsFromTheSuppliedSetAndReportsExplicitDenominators() {
        AnswerabilityProbeSet probes = new AnswerabilityProbeSet(1, List.of(
                new AnswerabilityProbe("p-1", "How do I tune autovacuum?", 
                        AnswerabilityProbe.Kind.OFF_CORPUS, "en", null,
                        List.of("autovacuum"), "not in corpus"),
                new AnswerabilityProbe("p-2", "How do I lock a table?", 
                        AnswerabilityProbe.Kind.NEAR_MISS, "de", "docs",
                        List.of("lock"), "near miss")));
        EvalRunner.AnswerabilityCounts counts = new EvalRunner.AnswerabilityCounts(10, 4, 6, 3);
        EvalRunner.RequestContract contract =
                new EvalRunner.RequestContract("hybrid", 10, 1000, false);

        String audit = AnswerabilityAudit.render(probes, List.of(), counts, null, null, 0.909,
                contract, "No calibrated model was trained in this run.");

        assertThat(audit)
                .contains("Probes: 2 (1 off-corpus, 1 near-miss, 0 ambiguous, 0 wrong-product, "
                        + "0 insufficient-evidence, 1 German)")
                .contains("supplied 2-probe set")
                .contains("Positive denominators: all valid positives = 10 (answerable all = 4, "
                        + "TPR all = 40.0 %); positives with hit@10 = 6 (answerable with hit = 3, "
                        + "TPR@hit10 = 50.0 %)")
                .contains("Request contract (same mode, topK and snippet budget for positive "
                        + "and negative rows): mode=hybrid, topK=10, snippetTokens=1000; "
                        + "ignoreProduct=false, positive product policy=gold question product; "
                        + "negative product policy=probe product when declared, else null")
                .contains("Model provenance: No calibrated model was trained in this run.")
                .doesNotContain("300-entry");
    }

    @Test
    void reportsNoCalibratedModelWhenTrainingIsMissing() {
        assertThat(AnswerabilityAudit.modelLimitationNote(null))
                .contains("No calibrated model was trained")
                .contains("answerability-model.properties");
    }
}
