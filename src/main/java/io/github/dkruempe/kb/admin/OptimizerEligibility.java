package io.github.dkruempe.kb.admin;

import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;

import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.eval.EvalQuestion;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSplit;
import io.github.dkruempe.kb.search.ProductScope;

/**
 * Decides whether a product has enough gold questions in an eval set for the
 * tune/validate optimizer. The admin API uses this before inserting a run so an
 * impossible request fails synchronously, and {@link RankingOptimizer} uses the
 * same rule when a stored run is executed.
 */
public final class OptimizerEligibility {

    /**
     * Tune/validate coverage of one product in one eval set.
     *
     * @param reason      human-readable explanation when {@code eligible} is false; null otherwise
     * @param exploratory true when eligible but below the exploratory question count
     */
    public record Coverage(String product, int total, int tune, int validate,
            boolean eligible, boolean exploratory, String reason) {
    }

    private OptimizerEligibility() {
    }

    public static Coverage evaluate(List<EvalQuestion> questions, String product,
            RankingOptimizationPolicy policy) {
        List<EvalQuestion> scoped = questions.stream()
                .filter(question -> question.product() != null
                        && ProductScope.appliesToScope(question.product(), product))
                .toList();
        long seed = policy.budget().splitSeed();
        int tune = EvalSplit.filter(scoped, EvalSplit.TUNE, seed).size();
        int validate = EvalSplit.filter(scoped, EvalSplit.VALIDATE, seed).size();
        int min = policy.quality().minQuestionsPerSplit();
        int floor = policy.quality().allowSmallSets() ? Math.max(1, min - 2) : min;
        boolean eligible = tune >= floor && validate >= floor;
        boolean exploratory = eligible
                && (tune < policy.quality().exploratoryBelow()
                        || validate < policy.quality().exploratoryBelow());
        String reason = eligible ? null : reason(tune, validate, min, floor,
                policy.quality().allowSmallSets());
        return new Coverage(ProductScope.normalize(product), scoped.size(), tune, validate,
                eligible, exploratory, reason);
    }

    /**
     * One row per product present in the set, sorted by product key. A
     * {@code db2} question expands to {@code db2-luw} and {@code db2-zos}, the
     * same keys {@code AdminEvalService.productCoverage()} reports; null
     * products are skipped.
     */
    public static List<Coverage> coverage(EvalQuestionSet set, RankingOptimizationPolicy policy) {
        TreeSet<String> products = new TreeSet<>();
        for (EvalQuestion question : set.questions()) {
            String normalized = ProductScope.normalize(question.product());
            if (normalized == null) {
                continue;
            }
            products.addAll(ProductScope.filterValues(normalized));
        }
        List<Coverage> result = new ArrayList<>();
        for (String product : products) {
            result.add(evaluate(set.questions(), product, policy));
        }
        return result;
    }

    private static String reason(int tune, int validate, int min, int floor,
            boolean allowSmallSets) {
        if (allowSmallSets) {
            return "tune=" + tune + ", validate=" + validate + "; requires at least " + floor
                    + " questions per split with allowSmallSets=true";
        }
        return "tune=" + tune + ", validate=" + validate + "; requires at least " + min
                + " questions per split (" + Math.max(1, min - 2)
                + " with allowSmallSets=true)";
    }
}
