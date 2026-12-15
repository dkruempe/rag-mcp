package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import io.github.dkruempe.kb.index.SearchIndex.ProductTermStats;

/**
 * Evidence-based product detection for unscoped queries.
 *
 * <p>The candidate head of a result page is not a product signal: a single
 * generic phrase can pull a dozen hits from the largest corpus. This class
 * instead asks the index how <em>concentrated</em> the query's content terms
 * are in every product. For each term it compares the within-product rate with
 * the corpus-wide rate (a smoothed likelihood ratio) and weights that lift by
 * the term's global IDF, so a rare identifier decides the product while a
 * word like "table" contributes almost nothing. Scores are normalized so the
 * largest corpus has no structural advantage; a product only wins on term
 * evidence, never on document count.</p>
 *
 * <p>The decision is deliberately conservative and never invents certainty:
 * {@link Strength#CLEAR} is the only state a caller may turn into a scope
 * filter. Weak, ambiguous and conflicting evidence keeps the search unscoped;
 * {@link Strength#CONFLICT} only annotates that an explicitly requested
 * product disagrees with the corpus statistics and never overrides the
 * caller.</p>
 *
 * <p>No index call happens here. The caller supplies a
 * {@link ProductTermStats} snapshot, which makes the decision deterministic and
 * unit-testable without a corpus.</p>
 */
public final class ProductEvidence {

    /** How much the corpus statistics support one product. */
    public enum Strength {
        /** No informative term occurs in the corpus. */
        NONE,
        /** Some evidence, but not enough coverage to scope. */
        WEAK,
        /** Two or more products are comparably supported. */
        AMBIGUOUS,
        /** One product dominates the term evidence. */
        CLEAR,
        /** The explicitly requested product disagrees with the term evidence. */
        CONFLICT
    }

    /**
     * @param product  product value as stored in the index
     * @param score    normalized evidence score ({@code 0..1}, best = 1.0)
     * @param rawScore weighted mean of {@code ln(1 + lift)}, before normalization
     * @param coverage share of informative query terms that occur in the product
     * @param docCount chunks carrying this product
     */
    public record ProductScore(String product, double score, double rawScore,
            double coverage, int docCount) {
    }

    /**
     * @param strength      decision class
     * @param product       product to apply as a scope; only set for
     *                      {@link Strength#CLEAR}
     * @param scores        every product's score, best first
     * @param explicitProduct the product the caller named, when any
     * @param reason        machine-readable explanation ({@code clear_margin},
     *                      {@code ambiguous_products}, ...)
     */
    public record Decision(Strength strength, String product, List<ProductScore> scores,
            String explicitProduct, String reason) {

        public Decision {
            scores = scores == null ? List.of() : List.copyOf(scores);
        }

        /** The best-scoring product, regardless of the decision strength. */
        public String bestProduct() {
            return scores.isEmpty() ? null : scores.get(0).product();
        }

        /** True when a scope filter may be applied. */
        public boolean scoped() {
            return strength == Strength.CLEAR && product != null;
        }

        public Map<String, Object> toMap(int limit) {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("strength", strength.name().toLowerCase(Locale.ROOT));
            if (product != null) {
                map.put("product", product);
            }
            if (explicitProduct != null) {
                map.put("explicit_product", explicitProduct);
            }
            map.put("reason", reason);
            List<Map<String, Object>> byProduct = new ArrayList<>();
            for (ProductScore score : scores.stream().limit(Math.max(0, limit)).toList()) {
                Map<String, Object> row = new LinkedHashMap<>();
                row.put("product", score.product());
                row.put("score", round4(score.score()));
                row.put("raw_score", round4(score.rawScore()));
                row.put("coverage", round4(score.coverage()));
                row.put("documents", score.docCount());
                byProduct.add(row);
            }
            map.put("scores", byProduct);
            return map;
        }

        private static double round4(double value) {
            return Math.round(value * 10_000.0) / 10_000.0;
        }
    }

    /**
     * @param minScore       minimum weighted evidence before any scoping
     * @param clearMargin    best score must exceed the runner-up by this factor
     * @param ambiguousMargin runner-up within this factor means ambiguous
     * @param minCoverage    share of informative terms the best product must contain
     * @param smoothingDocs  pseudo-document prior that damps tiny corpora
     * @param maxDocFreqRatio terms occurring in more of the corpus than this are
     *                       not product-specific and are ignored
     */
    public record Config(double minScore, double clearMargin, double ambiguousMargin,
            double minCoverage, double smoothingDocs, double maxDocFreqRatio) {

        public static final Config DEFAULT =
                new Config(0.20, 1.60, 1.25, 0.45, 20.0, 0.30);

        public Config {
            minScore = Math.max(0.0, minScore);
            clearMargin = Math.max(1.0, clearMargin);
            ambiguousMargin = Math.max(1.0, ambiguousMargin);
            minCoverage = Math.min(1.0, Math.max(0.0, minCoverage));
            smoothingDocs = Math.max(0.0, smoothingDocs);
            maxDocFreqRatio = Math.min(1.0, Math.max(0.0, maxDocFreqRatio));
        }
    }

    private ProductEvidence() {
    }

    /**
     * @param explicitProduct product the caller already requested (normalized),
     *                        or {@code null}
     * @param tokens          query content tokens; folded and de-duplicated here
     * @param stats           per-product document frequencies; {@code UNAVAILABLE}
     *                        yields {@link Strength#NONE}
     */
    public static Decision analyze(String explicitProduct, Collection<String> tokens,
            ProductTermStats stats, Config config) {
        return analyze(explicitProduct, tokens, stats, config, 0.0);
    }

    /**
     * @param headingWeight experimental blend of title/heading term statistics
     *                      into the per-term lift; 0 keeps the body-only score
     */
    public static Decision analyze(String explicitProduct, Collection<String> tokens,
            ProductTermStats stats, Config config, double headingWeight) {
        Config effectiveConfig = config == null ? Config.DEFAULT : config;
        double effectiveHeadingWeight = Math.max(0.0, headingWeight);
        boolean useHeading = effectiveHeadingWeight > 0.0
                && stats != null && stats.hasHeadingStats();
        String explicit = ProductScope.normalize(explicitProduct);
        if (stats == null || !stats.available() || tokens == null || tokens.isEmpty()) {
            return new Decision(Strength.NONE, null, List.of(), explicit, "no_statistics");
        }
        int docCount = stats.docCount();
        Set<String> terms = fold(tokens);
        if (terms.isEmpty()) {
            return new Decision(Strength.NONE, null, List.of(), explicit, "no_terms");
        }
        Map<String, Double> idfs = new LinkedHashMap<>();
        Map<String, Integer> globalDf = new LinkedHashMap<>();
        Map<String, Integer> globalHeadingDf = new LinkedHashMap<>();
        double totalIdf = 0.0;
        int maxDf = (int) Math.ceil(docCount * effectiveConfig.maxDocFreqRatio());
        for (String term : terms) {
            int df = 0;
            for (String product : stats.productDocCount().keySet()) {
                df += stats.df(product, term);
            }
            if (df <= 0 || df > maxDf) {
                continue;
            }
            double idf = Math.log(1.0
                    + (docCount - df + 0.5) / (df + 0.5));
            if (idf <= 0.0) {
                continue;
            }
            idfs.put(term, idf);
            globalDf.put(term, df);
            if (useHeading) {
                int hdf = 0;
                for (String product : stats.productDocCount().keySet()) {
                    hdf += stats.headingDf(product, term);
                }
                globalHeadingDf.put(term, hdf);
            }
            totalIdf += idf;
        }
        if (idfs.isEmpty() || totalIdf <= 0.0) {
            return new Decision(Strength.NONE, null, List.of(), explicit, "no_informative_terms");
        }
        List<ProductScore> raw = new ArrayList<>();
        for (Map.Entry<String, Integer> entry : stats.productDocCount().entrySet()) {
            String product = entry.getKey();
            int productDocs = entry.getValue();
            if (productDocs <= 0) {
                continue;
            }
            double weighted = 0.0;
            int present = 0;
            for (Map.Entry<String, Double> term : idfs.entrySet()) {
                String token = term.getKey();
                int dfp = stats.df(product, token);
                int hdfp = useHeading ? stats.headingDf(product, token) : 0;
                if (dfp <= 0 && hdfp <= 0) {
                    continue;
                }
                present++;
                double bodyLogLift = 0.0;
                if (dfp > 0) {
                    double globalRate = (double) globalDf.get(token) / docCount;
                    double smoothedRate = (dfp + effectiveConfig.smoothingDocs() * globalRate)
                            / (productDocs + effectiveConfig.smoothingDocs());
                    double lift = globalRate <= 0.0 ? 1.0 : smoothedRate / globalRate;
                    bodyLogLift = Math.log(1.0 + Math.max(0.0, lift));
                }
                double headingLogLift = 0.0;
                if (useHeading) {
                    int hGlobal = globalHeadingDf.getOrDefault(token, 0);
                    if (hdfp > 0 && hGlobal > 0) {
                        double hGlobalRate = (double) hGlobal / docCount;
                        double hSmoothed = (hdfp + effectiveConfig.smoothingDocs() * hGlobalRate)
                                / (productDocs + effectiveConfig.smoothingDocs());
                        double hLift = hGlobalRate <= 0.0 ? 1.0 : hSmoothed / hGlobalRate;
                        headingLogLift = Math.log(1.0 + Math.max(0.0, hLift));
                    }
                }
                double combined = useHeading
                        ? (bodyLogLift + effectiveHeadingWeight * headingLogLift)
                                / (1.0 + effectiveHeadingWeight)
                        : bodyLogLift;
                weighted += term.getValue() * combined;
            }
            double rawScore = weighted / totalIdf;
            raw.add(new ProductScore(product, rawScore, rawScore,
                    (double) present / idfs.size(), productDocs));
        }
        if (raw.isEmpty()) {
            return new Decision(Strength.NONE, null, List.of(), explicit, "no_products");
        }
        raw.sort((left, right) -> {
            int byScore = Double.compare(right.rawScore(), left.rawScore());
            return byScore != 0 ? byScore : left.product().compareTo(right.product());
        });
        List<ProductScore> merged = mergeDb2Platforms(raw, idfs, stats, docCount,
                effectiveConfig);
        double bestRaw = merged.stream().mapToDouble(ProductScore::rawScore).max().orElse(0.0);
        List<ProductScore> normalized = new ArrayList<>(merged.size());
        for (ProductScore score : merged) {
            normalized.add(new ProductScore(score.product(),
                    bestRaw <= 0.0 ? 0.0 : score.rawScore() / bestRaw,
                    score.rawScore(), score.coverage(), score.docCount()));
        }
        normalized.sort((left, right) -> {
            int byScore = Double.compare(right.rawScore(), left.rawScore());
            return byScore != 0 ? byScore : left.product().compareTo(right.product());
        });
        ProductScore best = normalized.get(0);
        ProductScore second = normalized.size() > 1 ? normalized.get(1) : null;
        if (explicit != null) {
            return explicitConflict(explicit, normalized, best, second, effectiveConfig);
        }
        if (best.rawScore() <= 0.0 || best.rawScore() < effectiveConfig.minScore()) {
            return new Decision(Strength.NONE, null, normalized, null, "insufficient_evidence");
        }
        if (best.coverage() < effectiveConfig.minCoverage()) {
            return new Decision(Strength.WEAK, null, normalized, null, "low_coverage");
        }
        double margin = second == null || second.rawScore() <= 0.0
                ? Double.POSITIVE_INFINITY
                : best.rawScore() / second.rawScore();
        if (second != null && second.rawScore() >= best.rawScore() * 0.5
                && margin < effectiveConfig.ambiguousMargin()) {
            return new Decision(Strength.AMBIGUOUS, null, normalized, null,
                    "ambiguous_products");
        }
        if (margin < effectiveConfig.clearMargin()) {
            return new Decision(Strength.WEAK, null, normalized, null, "weak_margin");
        }
        return new Decision(Strength.CLEAR, best.product(), normalized, null, "clear_margin");
    }

    /**
     * The two Db2 platforms are separate products with separate manuals. A
     * generic Db2 question is often supported by both; scoping to the {@code db2}
     * alias then covers both platforms without pretending one platform is the
     * answer.
     */
    private static List<ProductScore> mergeDb2Platforms(List<ProductScore> scores,
            Map<String, Double> idfs, ProductTermStats stats, int docCount, Config config) {
        ProductScore luw = find(scores, ProductScope.DB2_LUW);
        ProductScore zos = find(scores, ProductScope.DB2_ZOS);
        if (luw == null || zos == null) {
            return scores;
        }
        ProductScore best = scores.get(0);
        if (!ProductScope.isDb2Platform(best.product())) {
            return scores;
        }
        int productDocs = luw.docCount() + zos.docCount();
        double weighted = 0.0;
        int present = 0;
        for (Map.Entry<String, Double> term : idfs.entrySet()) {
            int dfp = stats.df(ProductScope.DB2_LUW, term.getKey())
                    + stats.df(ProductScope.DB2_ZOS, term.getKey());
            if (dfp <= 0) {
                continue;
            }
            present++;
            int df = 0;
            for (String product : stats.productDocCount().keySet()) {
                df += stats.df(product, term.getKey());
            }
            double globalRate = (double) df / docCount;
            double smoothedRate = (dfp + config.smoothingDocs() * globalRate)
                    / (productDocs + config.smoothingDocs());
            double lift = globalRate <= 0.0 ? 1.0 : smoothedRate / globalRate;
            weighted += term.getValue() * Math.log(1.0 + Math.max(0.0, lift));
        }
        double totalIdf = idfs.values().stream().mapToDouble(Double::doubleValue).sum();
        double rawScore = totalIdf <= 0.0 ? 0.0 : weighted / totalIdf;
        // Only the aggregate replaces its two components when it is at least
        // as strong as the stronger platform, so the margin is not measured
        // against a part of itself.
        boolean aggregateWins = rawScore >= Math.max(luw.rawScore(), zos.rawScore());
        if (!aggregateWins) {
            return scores;
        }
        List<ProductScore> merged = new ArrayList<>(scores.size());
        for (ProductScore score : scores) {
            if (!ProductScope.isDb2Platform(score.product())) {
                merged.add(score);
            }
        }
        merged.add(new ProductScore(ProductScope.DB2, 0.0, rawScore,
                (double) present / idfs.size(), productDocs));
        return merged;
    }

    private static Decision explicitConflict(String explicit, List<ProductScore> scores,
            ProductScore best, ProductScore second, Config config) {
        boolean explicitIncludesBest = ProductScope.appliesToScope(explicit, best.product())
                || (ProductScope.isDb2Alias(explicit) && ProductScope.isDb2Platform(best.product()));
        if (explicitIncludesBest) {
            return new Decision(Strength.CLEAR, explicit, scores, explicit, "explicit_product");
        }
        ProductScore explicitScore = find(scores, explicit);
        double explicitRaw = explicitScore == null ? 0.0 : explicitScore.rawScore();
        boolean bestStrong = best.rawScore() >= config.minScore()
                && best.coverage() >= config.minCoverage();
        boolean margin = best.rawScore() >= Math.max(config.clearMargin(), 1.0)
                * Math.max(explicitRaw, 1e-9);
        if (bestStrong && margin) {
            return new Decision(Strength.CONFLICT, null, scores, explicit,
                    "explicit_product_not_supported_by_corpus_statistics");
        }
        return new Decision(Strength.CLEAR, explicit, scores, explicit, "explicit_product");
    }

    private static ProductScore find(List<ProductScore> scores, String product) {
        for (ProductScore score : scores) {
            if (score.product().equals(product)) {
                return score;
            }
        }
        return null;
    }

    private static Set<String> fold(Collection<String> tokens) {
        Set<String> terms = new LinkedHashSet<>();
        for (String token : tokens) {
            if (token == null || token.isBlank()) {
                continue;
            }
            String folded = java.text.Normalizer.normalize(token, java.text.Normalizer.Form.NFD)
                    .replaceAll("\\p{M}+", "")
                    .toLowerCase(Locale.ROOT);
            if (!folded.isBlank()) {
                terms.add(folded);
            }
        }
        return terms;
    }
}
