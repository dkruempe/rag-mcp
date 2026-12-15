package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.eval.EvalQuestion;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSplit;
import org.junit.jupiter.api.Test;

class OptimizerEligibilityTest {

    private static final long SEED = 42L;
    private static final String PRODUCT = "kubernetes";

    @Test
    void tenAndTenIsEligible() {
        OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                questions(10, 10, PRODUCT), PRODUCT, policy(10, 20, false));

        assertThat(coverage.tune()).isEqualTo(10);
        assertThat(coverage.validate()).isEqualTo(10);
        assertThat(coverage.eligible()).isTrue();
    }

    @Test
    void eightAndNineIsIneligibleWithoutAllowSmallSets() {
        OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                questions(8, 9, PRODUCT), PRODUCT, policy(10, 20, false));

        assertThat(coverage.eligible()).isFalse();
        assertThat(coverage.reason())
                .contains("tune=8", "validate=9", "requires at least 10");
    }

    @Test
    void eightAndNineIsEligibleWithAllowSmallSets() {
        OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                questions(8, 9, PRODUCT), PRODUCT, policy(10, 20, true));

        assertThat(coverage.eligible()).isTrue();
    }

    @Test
    void sevenAndNineStaysIneligibleWithAllowSmallSets() {
        OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                questions(7, 9, PRODUCT), PRODUCT, policy(10, 20, true));

        assertThat(coverage.eligible()).isFalse();
        assertThat(coverage.reason())
                .contains("requires at least 8", "allowSmallSets=true");
    }

    @Test
    void tenAndTenIsExploratoryBelowTheThreshold() {
        OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                questions(10, 10, PRODUCT), PRODUCT, policy(10, 20, false));

        assertThat(coverage.eligible()).isTrue();
        assertThat(coverage.exploratory()).isTrue();
    }

    @Test
    void twentyFiveAndTwentyFiveIsNotExploratory() {
        OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                questions(25, 25, PRODUCT), PRODUCT, policy(10, 20, false));

        assertThat(coverage.eligible()).isTrue();
        assertThat(coverage.exploratory()).isFalse();
    }

    @Test
    void coverageExpandsDb2AliasesAndSkipsNullProducts() {
        List<EvalQuestion> questions = new ArrayList<>(questions(10, 10, "db2"));
        questions.add(question("unscoped", null));

        List<OptimizerEligibility.Coverage> coverage = OptimizerEligibility.coverage(
                new EvalQuestionSet(1, questions), policy(10, 20, false));

        assertThat(coverage).extracting(OptimizerEligibility.Coverage::product)
                .containsExactly("db2-luw", "db2-zos");
        assertThat(coverage).allSatisfy(row -> {
            assertThat(row.total()).isEqualTo(20);
            assertThat(row.eligible()).isTrue();
        });
    }

    private static RankingOptimizationPolicy policy(int min, int exploratoryBelow,
            boolean allowSmallSets) {
        RankingOptimizationPolicy defaults = RankingOptimizationPolicy.defaults();
        return new RankingOptimizationPolicy(defaults.version(),
                new RankingOptimizationPolicy.Quality(0.02, 0.02, 0.02, min,
                        exploratoryBelow, allowSmallSets, defaults.quality().minScoreGain()),
                defaults.answerability(), defaults.performance(), defaults.objective(),
                defaults.budget(), defaults.scope(), defaults.safety());
    }

    private static List<EvalQuestion> questions(int tune, int validate, String product) {
        List<EvalQuestion> questions = new ArrayList<>();
        int tuneCount = 0;
        int validateCount = 0;
        int index = 0;
        while (tuneCount < tune || validateCount < validate) {
            String id = product + "-" + index++;
            boolean isTune = EvalSplit.isTune(id, SEED);
            if (isTune) {
                if (tuneCount < tune) {
                    questions.add(question(id, product));
                    tuneCount++;
                }
            } else if (validateCount < validate) {
                questions.add(question(id, product));
                validateCount++;
            }
        }
        return questions;
    }

    private static EvalQuestion question(String id, String product) {
        return new EvalQuestion(id, "question " + id, EvalQuestion.Category.NATURAL_EN,
                "test-source", product, null, ".*", null, List.of());
    }
}
