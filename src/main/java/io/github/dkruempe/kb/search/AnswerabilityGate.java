package io.github.dkruempe.kb.search;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.index.SearchOutcome;
import io.github.dkruempe.kb.index.SearchIndex.TermStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Answerability evaluation extracted from {@link SearchService}.
 *
 * <p>The gate is a pure decision over an already retrieved page plus corpus
 * statistics. It owns the four rule variants (v1/v2/mixed/strict), the calibrated
 * model, the German double-check and the product-mismatch override. Retrieval,
 * paging and logging stay in the service.</p>
 *
 * <p>All verdicts are properties of the query and the reachable evidence, not of the
 * requested page: SearchService retrieves a head of at least ten reachable hits
 * regardless of {@code offset} or {@code top_k}, and the gate reads that fixed
 * window. Strict entity checks use the top-5 full bodies plus the snippets of the
 * top-10 ranked head.</p>
 */
public final class AnswerabilityGate {

    private static final Logger log = LoggerFactory.getLogger(AnswerabilityGate.class);

    /** Fixed feature window: ten matches the window the calibrated model was fitted on. */
    private static final int FEATURE_WINDOW = 10;
    /** Ranked head inspected for product consistency. */
    private static final int PRODUCT_WINDOW = 5;

    private final Answerability answerability;
    private final KbProperties properties;
    private volatile Optional<AnswerabilityModel> calibratedModel =
            AnswerabilityModel.defaultModel();

    public AnswerabilityGate(Answerability answerability, KbProperties properties) {
        this.answerability = answerability;
        this.properties = properties;
    }

    /** Test hook: replace the classpath model without touching search wiring. */
    void useCalibratedModel(AnswerabilityModel model) {
        this.calibratedModel = Optional.ofNullable(model);
    }

    /** True when the configured rule needs corpus statistics. */
    public boolean requiresStatistics() {
        String rule = properties.getSearch().effectiveAnswerabilityRule();
        return "v2".equals(rule) || "strict".equals(rule) || "calibrated".equals(rule);
    }

    public Result evaluate(Input input) {
        String rule = properties.getSearch().effectiveAnswerabilityRule();
        if (input.page().isEmpty() && !input.ranked().isEmpty()) {
            // The query has hits, but this offset is past the last one. That is
            // not an answerability problem: say so instead of blaming filters.
            Answerability.Verdict offset = Answerability.offsetExhausted();
            return new Result(offset, offset, null, null, null, null, null,
                    Answerability.METHOD_V1, offset.confidence(),
                    SearchResult.CONFIDENCE_BASIS_TERM_COVERAGE, offset.confidence(),
                    SearchResult.STATUS_OFFSET_EXHAUSTED, false);
        }
        if (input.page().isEmpty()) {
            Answerability.Verdict empty = answerability.evaluate(
                    input.query(), input.page(), null, null);
            return new Result(empty, empty, null, null, null, null, null,
                    Answerability.METHOD_V1, empty.confidence(),
                    SearchResult.CONFIDENCE_BASIS_TERM_COVERAGE, empty.confidence(),
                    statusOf(empty), false);
        }
        return evaluatePage(input, rule);
    }

    private Result evaluatePage(Input input, String rule) {
        String topHit = input.evidence() == null ? null : input.evidence().topHit();
        String window = input.evidence() == null ? null : input.evidence().window();
        TermStats stats = input.stats() == null ? TermStats.UNAVAILABLE : input.stats();
        double expandedThreshold = input.german()
                ? Answerability.DEFAULT_THRESHOLD_GERMAN
                : answerability.threshold();

        V1Verdicts v1 = evaluateV1(input, topHit, window, expandedThreshold);
        MixedVerdicts mixed = evaluateMixed(input, topHit, window, expandedThreshold, v1);
        Answerability.Verdict strict = evaluateStrict(rule, input, topHit, window, mixed, stats);
        RankedVerdicts ranked = evaluateRanked(input, topHit, window, expandedThreshold, v1,
                stats);

        RuleDecision decision = selectDecision(rule, v1.preferred(), ranked.v2(),
                mixed.preferred(), strict, ranked.features());
        Answerability.Verdict verdict = applyOverrides(input, decision.verdict());

        // The reported scalar must be the score the decision was based on. An
        // earlier version replaced it with an IDF view for display, which made a
        // refusal based on zero coverage report 100 % and made a positive German
        // verdict (v1 0.48 against a 0.40 threshold) display 0.22. The verdict's
        // own confidence keeps the number, the threshold and the answerability
        // sentence consistent. coverageV1 stays available for diagnostics.
        double coverageV1 = v1.preferred().confidence();
        double reportedConfidence = verdict.confidence();
        String confidenceBasis = verdict.identifierAnchored()
                ? SearchResult.CONFIDENCE_BASIS_IDENTIFIER
                : SearchResult.CONFIDENCE_BASIS_TERM_COVERAGE;
        if (decision.calibratedProbability() != null) {
            confidenceBasis = SearchResult.CONFIDENCE_BASIS_CALIBRATED;
        }
        return new Result(verdict, v1.preferred(), ranked.v2(), mixed.preferred(), strict,
                ranked.features(), decision.calibratedProbability(), decision.method(),
                reportedConfidence, confidenceBasis, coverageV1, statusOf(verdict),
                decision.calibrationDegraded());
    }

    /** v1 for the original phrasing, for the expanded query, and the preferred one. */
    private record V1Verdicts(Answerability.Verdict original,
            Answerability.Verdict expanded, Answerability.Verdict preferred) {
    }

    /** Mixed verdicts for the original/expanded query and the preferred one. */
    private record MixedVerdicts(Answerability.Verdict preferred,
            Answerability.Verdict expanded) {
    }

    /** Ranked-model verdict and feature row extracted when statistics exist. */
    private record RankedVerdicts(Answerability.Verdict v2, AnswerabilityFeatures features) {
    }

    /** Active verdict selected for the configured rule plus its reporting fields. */
    private record RuleDecision(Answerability.Verdict verdict, String method,
            Double calibratedProbability, boolean calibrationDegraded) {
    }

    private V1Verdicts evaluateV1(Input input, String topHit, String window,
            double expandedThreshold) {
        Answerability.Verdict original = answerability.evaluate(
                input.query(), input.page(), topHit, window, input.product());
        Answerability.Verdict expanded = null;
        Answerability.Verdict preferred = original;
        if (!input.effectiveQuery().equals(input.query())) {
            // German questions are expanded to English before retrieval. The
            // evidence is English, the question is not, so keep the better
            // supported verdict. Answerable-first: an unanswerable expanded
            // phrasing must never veto an answerable original.
            expanded = answerability.evaluate(input.effectiveQuery(), input.page(), topHit,
                    window, expandedThreshold, input.product());
            preferred = preferAnswerable(original, expanded);
        }
        return new V1Verdicts(original, expanded, preferred);
    }

    private MixedVerdicts evaluateMixed(Input input, String topHit, String window,
            double expandedThreshold, V1Verdicts v1) {
        Answerability.Verdict mixed = answerability.evaluateMixed(
                input.query(), input.page(), topHit, window, v1.original());
        Answerability.Verdict expandedMixed = null;
        if (v1.expanded() != null) {
            expandedMixed = answerability.evaluateMixed(input.effectiveQuery(), input.page(),
                    topHit, window, expandedThreshold, v1.expanded());
            mixed = preferAnswerable(mixed, expandedMixed);
        }
        return new MixedVerdicts(mixed, expandedMixed);
    }

    private Answerability.Verdict evaluateStrict(String rule, Input input, String topHit,
            String window, MixedVerdicts mixed, TermStats stats) {
        if (!"strict".equals(rule) && !input.explain()) {
            return null;
        }
        // Exact technical identifiers may be proven by the top-5 coverage
        // bodies plus the snippets of the reachable ten-hit head: a key can
        // sit past the snippet in a top-5 body, and a command's parameters
        // can sit in the sixth hit. SearchService guarantees the ten-hit
        // head independently of the caller's top_k/offset. Proper nouns are
        // checked against the top-5 evidence window only: a product name in
        // an unrelated lower-ranked hit must not validate a generic top-5
        // passage. Strict keeps the v1/mixed confidence scalar
        // (term_coverage_v1).
        String entityText = (window == null ? "" : window) + "\n"
                + entityWindow(input.ranked());
        String properWindow = window != null ? window : entityText;
        Answerability.Verdict strict = answerability.evaluateStrict(input.query(),
                input.page(), topHit, entityText, properWindow, mixed.preferred(), stats,
                !input.german(), input.german());
        if (mixed.expanded() != null) {
            Answerability.Verdict expandedStrict = answerability.evaluateStrict(
                    input.effectiveQuery(), input.page(), topHit, entityText, properWindow,
                    mixed.expanded(), stats, true, input.german());
            strict = preferAnswerable(strict, expandedStrict);
        }
        return strict;
    }

    private RankedVerdicts evaluateRanked(Input input, String topHit, String window,
            double expandedThreshold, V1Verdicts v1, TermStats stats) {
        if (!stats.available()) {
            return new RankedVerdicts(null, null);
        }
        Answerability.Verdict v2 = answerability.evaluateRanked(input.query(), input.page(),
                topHit, window, stats, v1.original());
        if (v1.expanded() != null) {
            Answerability.Verdict expandedV2 = answerability.evaluateRanked(
                    input.effectiveQuery(), input.page(), topHit, window,
                    expandedThreshold, stats, v1.expanded());
            v2 = preferAnswerable(v2, expandedV2);
        }
        AnswerabilityFeatures features = AnswerabilityFeatures.extract(input.query(),
                featureWindow(input.ranked()), topHit, window, stats, input.vectorScores(),
                input.german());
        if (!input.effectiveQuery().equals(input.query())) {
            // Retrieval ran on the expanded English query and the evidence is
            // English, so the feature row is taken from that same query. The
            // German flag still records the original phrasing. Choosing
            // per-model would make training and serving disagree about which
            // row was scored.
            features = AnswerabilityFeatures.extract(input.effectiveQuery(),
                    featureWindow(input.ranked()), topHit, window, stats,
                    input.vectorScores(), input.german());
        }
        return new RankedVerdicts(v2, features);
    }

    private RuleDecision selectDecision(String rule, Answerability.Verdict v1,
            Answerability.Verdict v2, Answerability.Verdict mixed,
            Answerability.Verdict strict, AnswerabilityFeatures features) {
        if ("calibrated".equals(rule)) {
            Optional<AnswerabilityModel> model = calibratedModel;
            if (model.isPresent() && features != null) {
                double calibratedProbability = model.get().probability(features);
                boolean answerable = calibratedProbability >= model.get().threshold();
                Answerability.Verdict verdict = new Answerability.Verdict(answerable,
                        calibratedProbability, features.idfCoverageTop1(),
                        features.idfCoverageTop5(), v1.identifierAnchored(),
                        answerable ? Answerability.REASON_CONFIDENT
                                : Answerability.REASON_LOW_COVERAGE);
                return new RuleDecision(verdict, AnswerabilityModel.METHOD,
                        calibratedProbability, false);
            }
            log.warn("Answerability rule 'calibrated' selected but {}; falling back to {}",
                    model.isEmpty() ? "no usable model is available"
                            : "no feature row is available",
                    Answerability.METHOD_V1);
            return new RuleDecision(v1, Answerability.METHOD_V1, null, true);
        }
        if ("v2".equals(rule) && v2 != null) {
            return new RuleDecision(v2, Answerability.METHOD_V2, null, false);
        }
        if ("mixed".equals(rule) && mixed != null) {
            return new RuleDecision(mixed, Answerability.METHOD_MIXED, null, false);
        }
        if ("strict".equals(rule) && strict != null) {
            return new RuleDecision(strict, Answerability.METHOD_STRICT, null, false);
        }
        return new RuleDecision(v1, Answerability.METHOD_V1, null, false);
    }

    /**
     * Product mismatch is an override, not a gate: the active rule still names
     * answerability_method. A question that names exactly one product must not
     * be answered by a hit from another product, however well the terms
     * overlap. Ambiguous queries and empty pages keep their verdict.
     *
     * <p>Unresolved same-scope value conflicts are a trust failure, not a
     * context difference: the evidence contradicts itself for the same
     * product/version scope. Cross-product and cross-version conflicts stay
     * answerable because the manuals may legitimately differ.</p>
     */
    private Answerability.Verdict applyOverrides(Input input, Answerability.Verdict verdict) {
        Answerability.Verdict overridden = verdict;
        if (!Answerability.REASON_OFFSET_EXHAUSTED.equals(overridden.reason())
                && !Answerability.REASON_TOO_GENERIC.equals(overridden.reason())) {
            List<String> detected = ProductScope.detectProducts(input.query());
            if (detected.size() == 1 && !input.ranked().isEmpty()) {
                // The mismatch rule is a property of the reachable ranked head,
                // not of the requested page: paging must not flip the verdict.
                if (productMismatch(detected.get(0), input.ranked())) {
                    overridden = Answerability.productMismatch(overridden);
                }
            }
        }
        if (overridden.answerable()
                && EvidenceClusters.hasUnresolvedSameScopeValueConflict(
                        input.ranked(), input.query())) {
            overridden = Answerability.conflictingEvidence(overridden);
        }
        return overridden;
    }

    /**
     * Conservative product-consistency rule over the fixed ranked head. A
     * detected single product is mismatched when the top hit belongs to a
     * foreign product, when the five-hit evidence window has product-bearing
     * hits but none matching the detected product, or when the top hit matches
     * while every other product-bearing hit in that window is foreign. Hits
     * without a product never trigger the override on their own.
     */
    private static boolean productMismatch(String detectedProduct, List<SearchHit> ranked) {
        List<String> allowed = ProductScope.filterValues(detectedProduct);
        String topProduct = ProductScope.normalize(ranked.get(0).product());
        if (topProduct != null && !allowed.contains(topProduct)) {
            return true;
        }
        int window = Math.min(PRODUCT_WINDOW, ranked.size());
        boolean anyProduct = topProduct != null;
        boolean anyMatch = topProduct != null;
        boolean lowerAny = false;
        boolean lowerMatch = false;
        for (int index = 1; index < window; index++) {
            String product = ProductScope.normalize(ranked.get(index).product());
            if (product == null) {
                continue;
            }
            anyProduct = true;
            lowerAny = true;
            if (allowed.contains(product)) {
                anyMatch = true;
                lowerMatch = true;
            }
        }
        if (anyProduct && !anyMatch) {
            return true;
        }
        return topProduct != null && lowerAny && !lowerMatch;
    }

    /** Title, heading and snippet of the reachable head, for exact-entity checks. */
    static String entityWindow(List<SearchHit> ranked) {
        StringBuilder text = new StringBuilder();
        for (SearchHit hit : featureWindow(ranked)) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(hitText(hit));
        }
        return text.toString();
    }

    static List<SearchHit> featureWindow(List<SearchHit> ranked) {
        return ranked.subList(0, Math.min(FEATURE_WINDOW, ranked.size()));
    }

    /** Lower-case title, heading path and snippet: the evidence a reader sees first. */
    static String hitText(SearchHit hit) {
        return String.join(" ",
                hit.title() == null ? "" : hit.title(),
                hit.headingPath() == null ? "" : hit.headingPath(),
                hit.snippet() == null ? "" : hit.snippet()).toLowerCase(Locale.ROOT);
    }

    /**
     * Prefer the answerable verdict; for two verdicts of the same decision keep
     * the more confident one. German questions are checked twice (original and
     * expanded), and neither phrasing may veto the other.
     */
    private static Answerability.Verdict preferAnswerable(Answerability.Verdict first,
            Answerability.Verdict second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        if (first.answerable() != second.answerable()) {
            return first.answerable() ? first : second;
        }
        return first.confidence() >= second.confidence() ? first : second;
    }

    /** Everything one gate evaluation needs from an already retrieved page. */
    public record Input(String query, String effectiveQuery, boolean german,
            List<SearchHit> page, List<SearchHit> ranked, SearchOutcome.Evidence evidence,
            TermStats stats, Map<Long, Double> vectorScores, String product, boolean explain) {
    }

    /** The active verdict plus every rule's independent view and the report fields. */
    public record Result(Answerability.Verdict verdict, Answerability.Verdict v1,
            Answerability.Verdict v2, Answerability.Verdict mixed,
            Answerability.Verdict strict, AnswerabilityFeatures features,
            Double calibratedProbability, String method, double reportedConfidence,
            String confidenceBasis, double coverageV1, String status,
            boolean calibrationDegraded) {

        /** Compatibility constructor for callers that predate the degraded flag. */
        public Result(Answerability.Verdict verdict, Answerability.Verdict v1,
                Answerability.Verdict v2, Answerability.Verdict mixed,
                Answerability.Verdict strict, AnswerabilityFeatures features,
                Double calibratedProbability, String method, double reportedConfidence,
                String confidenceBasis, double coverageV1, String status) {
            this(verdict, v1, v2, mixed, strict, features, calibratedProbability, method,
                    reportedConfidence, confidenceBasis, coverageV1, status, false);
        }
    }

    /** Maps the gate verdict to the stable UI/API status. */
    static String statusOf(Answerability.Verdict verdict) {
        if (verdict == null) {
            return SearchResult.STATUS_INSUFFICIENT_EVIDENCE;
        }
        if (verdict.answerable()) {
            return SearchResult.STATUS_ANSWERABLE;
        }
        return switch (verdict.reason()) {
            case Answerability.REASON_NO_MATCH -> SearchResult.STATUS_NO_MATCH;
            case Answerability.REASON_TOO_GENERIC -> SearchResult.STATUS_TOO_GENERIC;
            case Answerability.REASON_OFFSET_EXHAUSTED -> SearchResult.STATUS_OFFSET_EXHAUSTED;
            case Answerability.REASON_CONFLICTING_EVIDENCE ->
                    SearchResult.STATUS_CONFLICTING_EVIDENCE;
            // Retrieval returns nearest neighbours even when none of them share
            // a query term. The status stays insufficient_evidence so it cannot
            // contradict the low_coverage reason; no_match is reserved for a
            // genuinely empty result set (REASON_NO_MATCH).
            case Answerability.REASON_LOW_COVERAGE -> SearchResult.STATUS_INSUFFICIENT_EVIDENCE;
            default -> SearchResult.STATUS_INSUFFICIENT_EVIDENCE;
        };
    }

    /** Token set helper used by the service for statistics lookups. */
    static Set<String> contentTokens(String query) {
        return new LinkedHashSet<>(Answerability.contentTokens(query));
    }
}
