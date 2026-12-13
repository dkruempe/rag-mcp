package io.github.dkruempe.kb.config;

import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Structured guidelines for the ranking optimizer. Every value has a default
 * that mirrors the documented standards; unknown JSON keys are rejected by
 * {@link RankingOptimizationPolicyCodec}.
 */
public record RankingOptimizationPolicy(
        Integer version,
        Quality quality,
        Answerability answerability,
        Performance performance,
        Objective objective,
        Budget budget,
        Scope scope,
        Safety safety) {

    public static final Set<String> KNOBS = Set.of("bm25Operator", "rrfBm25Weight",
            "rrfVectorWeight", "maxChunksPerDoc", "tableBranchEnabled", "tableBranchWeight",
            "tableBoost", "tableBoostQueryTerms", "headingTokenRerank", "headingVectorBoost",
            "mmrLambda", "crossEncoderEnabled", "crossEncoderTopN", "passageRerankEnabled",
            "docAuthorityBoost", "navigationPenalty", "appendixPenalty");

    public RankingOptimizationPolicy {
        version = version == null ? 1 : version;
        quality = quality == null ? Quality.defaults() : quality;
        answerability = answerability == null ? Answerability.defaults() : answerability;
        performance = performance == null ? Performance.defaults() : performance;
        objective = objective == null ? Objective.defaults() : objective;
        budget = budget == null ? Budget.defaults() : budget;
        scope = scope == null ? Scope.defaults() : scope;
        safety = safety == null ? Safety.defaults() : safety;
    }

    public static RankingOptimizationPolicy defaults() {
        return new RankingOptimizationPolicy(1, Quality.defaults(), Answerability.defaults(),
                Performance.defaults(), Objective.defaults(), Budget.defaults(),
                Scope.defaults(), Safety.defaults());
    }

    public void validate() {
        if (version == null || version != 1) {
            throw new IllegalArgumentException("Unsupported optimizer policy version: " + version);
        }
        quality.validate();
        answerability.validate();
        performance.validate();
        objective.validate();
        budget.validate();
        scope.validate();
        safety.validate();
    }

    public record Quality(double maxRecallDrop, double maxMrrDrop, double maxStrictMrrDrop,
            int minQuestionsPerSplit, int exploratoryBelow, boolean allowSmallSets,
            Double minScoreGain) {

        /**
         * Legacy policies (and hand-written JSON) predate {@code minScoreGain};
         * a missing field must keep parsing instead of failing on upgrade.
         */
        public Quality {
            minScoreGain = minScoreGain == null ? 0.005 : minScoreGain;
        }

        public static Quality defaults() {
            return new Quality(0.02, 0.02, 0.02, 10, 20, false, 0.005);
        }

        void validate() {
            fraction("maxRecallDrop", maxRecallDrop);
            fraction("maxMrrDrop", maxMrrDrop);
            fraction("maxStrictMrrDrop", maxStrictMrrDrop);
            fraction("quality.minScoreGain", minScoreGain);
            if (minQuestionsPerSplit < 1) {
                throw new IllegalArgumentException("minQuestionsPerSplit must be >= 1");
            }
            if (exploratoryBelow < minQuestionsPerSplit) {
                throw new IllegalArgumentException(
                        "exploratoryBelow must be >= minQuestionsPerSplit");
            }
        }
    }

    /**
     * Answerability gate settings. {@code rule} accepts the gate names the
     * search service supports: {@code strict}, {@code v1}, {@code v2},
     * {@code mixed} and {@code calibrated}. The optimizer measures
     * {@code strict} with the strict rows and every other value with the v1
     * positive counts and the default negative false-positive rate.
     */
    public record Answerability(boolean enabled, double maxFpr, double minTpr, String rule,
            String probeFile) {

        /** Normalizes case and surrounding whitespace so the gate name is canonical. */
        public Answerability {
            rule = rule == null ? null : rule.strip().toLowerCase(Locale.ROOT);
        }

        public static Answerability defaults() {
            return new Answerability(true, 0.10, 0.90, "strict",
                    "answerability-negatives.yaml");
        }

        void validate() {
            fraction("answerability.maxFpr", maxFpr);
            fraction("answerability.minTpr", minTpr);
            if (rule == null || rule.isBlank()) {
                throw new IllegalArgumentException("answerability.rule is required");
            }
            if (!"strict".equals(rule) && !"v1".equals(rule) && !"v2".equals(rule)
                    && !"mixed".equals(rule) && !"calibrated".equals(rule)) {
                throw new IllegalArgumentException(
                        "answerability.rule must be one of: strict, v1, v2, mixed, calibrated");
            }
            if (enabled && (probeFile == null || probeFile.isBlank())) {
                throw new IllegalArgumentException("answerability.probeFile is required");
            }
        }
    }

    public record Performance(double maxP95RegressionPct, double p95FloorMs,
            double rerankP95FloorMs, int latencyRepeats) {
        public static Performance defaults() {
            return new Performance(0.10, 150.0, 400.0, 3);
        }

        void validate() {
            if (maxP95RegressionPct < 0.0 || maxP95RegressionPct > 1.0) {
                throw new IllegalArgumentException(
                        "performance.maxP95RegressionPct must be between 0 and 1");
            }
            if (p95FloorMs <= 0.0 || rerankP95FloorMs <= 0.0) {
                throw new IllegalArgumentException("p95 floors must be positive");
            }
            if (latencyRepeats < 1 || latencyRepeats > 5) {
                throw new IllegalArgumentException("latencyRepeats must be 1..5");
            }
        }
    }

    public record Objective(double qualityWeight, double latencyWeight, String qualityMetric) {
        public static Objective defaults() {
            return new Objective(0.7, 0.3, "mrr");
        }

        void validate() {
            if (qualityWeight < 0.0 || latencyWeight < 0.0
                    || qualityWeight + latencyWeight <= 0.0) {
                throw new IllegalArgumentException("objective weights must be non-negative "
                        + "and not both zero");
            }
            if (qualityMetric == null || qualityMetric.isBlank()) {
                throw new IllegalArgumentException("objective.qualityMetric is required");
            }
        }
    }

    public record Budget(int screenCandidates, int fullCandidates, int validateCandidates,
            int maxRuntimeMinutes, long splitSeed) {
        public static Budget defaults() {
            return new Budget(24, 4, 2, 20, 42L);
        }

        void validate() {
            if (screenCandidates < 1 || fullCandidates < 1 || validateCandidates < 1) {
                throw new IllegalArgumentException("candidate budgets must be >= 1");
            }
            if (maxRuntimeMinutes < 1) {
                throw new IllegalArgumentException("maxRuntimeMinutes must be >= 1");
            }
        }
    }

    public record Scope(List<String> allowedKnobs) {
        public static Scope defaults() {
            return new Scope(List.copyOf(KNOBS));
        }

        public Scope {
            allowedKnobs = allowedKnobs == null ? List.copyOf(KNOBS)
                    : List.copyOf(allowedKnobs);
        }

        void validate() {
            if (allowedKnobs.isEmpty()) {
                throw new IllegalArgumentException("scope.allowedKnobs must not be empty");
            }
            for (String knob : allowedKnobs) {
                if (!KNOBS.contains(knob)) {
                    throw new IllegalArgumentException("Unknown optimizer knob: " + knob);
                }
            }
        }
    }

    public record Safety(boolean requireManualApply, boolean requireCorpusFingerprint) {
        public static Safety defaults() {
            return new Safety(true, true);
        }

        void validate() {
            if (!requireManualApply) {
                throw new IllegalArgumentException(
                        "requireManualApply=false is not supported by this version");
            }
        }
    }

    private static void fraction(String field, double value) {
        if (value < 0.0 || value > 1.0) {
            throw new IllegalArgumentException(field + " must be between 0 and 1");
        }
    }
}
