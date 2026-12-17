package io.github.dkruempe.kb.eval;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.annotation.JsonUnwrapped;

/**
 * Immutable evaluation result. Rendered to Markdown for humans and serialized
 * to JSON for tooling and trend tracking.
 */
public record EvalReport(
        String generatedAt,
        String evalFile,
        int topK,
        String mode,
        boolean ignoreProduct,
        int totalQuestions,
        int validQuestions,
        int invalidQuestions,
        double recallAtK,
        double mrrAtK,
        double strictRecallAtK,
        double strictMrrAtK,
        long p50LatencyMs,
        long p95LatencyMs,
        long warmupMs,
        long citationChecked,
        long citationResolvable,
        long termChecked,
        long termMatched,
        List<CategoryMetrics> categories,
        List<QuestionResult> results,
        @JsonUnwrapped TableMetrics table,
        CorpusFingerprint corpus,
        double recallAt1,
        double recallAt5,
        double strictRecallAt1,
        double strictRecallAt5,
        ScopeMetrics scope,
        RunConfig runConfig) {

    /**
     * Corpus and build identity of a report. Numbers are additive to the report
     * contract: reports written before this field existed deserialize with
     * {@code corpus == null}. {@code contentSha} is the content-only hash of the
     * corpus snapshot (documents and content hashes), separate from build and
     * index-state metadata; {@code eval-gate.sh} compares it directly.
     *
     * @param documents       all documents known to Derby (every status)
     * @param chunks          ACTIVE chunks in Derby, the unit the eval resolves
     * @param sections        stored sections (0 when the repository has none)
     * @param indexedChunks   chunk count recorded in {@code index_state}
     * @param derbyRev        Derby revision watermark the index caught up to
     * @param indexGeneration Lucene generation recorded in {@code index_state}
     * @param indexUpdatedAt  ISO timestamp of the last index-state write, nullable
     * @param schemaVersion   schema version shipped by this binary
     * @param appVersion      manifest implementation version, nullable
     * @param commit          abbreviated git commit from {@code git.properties}, nullable
     * @param embeddingModel  configured embedding model
     * @param rerankModel     configured cross-encoder, null when rerank is disabled
     * @param rerankProducts  products the cross-encoder applies to
     * @param contentSha      content-only SHA-256 of the corpus snapshot, nullable
     */
    public record CorpusFingerprint(
            long documents,
            long chunks,
            long sections,
            long indexedChunks,
            long derbyRev,
            long indexGeneration,
            String indexUpdatedAt,
            int schemaVersion,
            String appVersion,
            String commit,
            String embeddingModel,
            String rerankModel,
            List<String> rerankProducts,
            String contentSha) {

        public CorpusFingerprint {
            rerankProducts = rerankProducts == null ? List.of() : List.copyOf(rerankProducts);
        }

        /** Compatibility constructor for reports written before {@code contentSha}. */
        public CorpusFingerprint(long documents, long chunks, long sections, long indexedChunks,
                long derbyRev, long indexGeneration, String indexUpdatedAt, int schemaVersion,
                String appVersion, String commit, String embeddingModel, String rerankModel,
                List<String> rerankProducts) {
            this(documents, chunks, sections, indexedChunks, derbyRev, indexGeneration,
                    indexUpdatedAt, schemaVersion, appVersion, commit, embeddingModel,
                    rerankModel, rerankProducts, null);
        }
    }

    /**
     * Table-specific metrics and run switches. Serialized unwrapped so the
     * keys are top-level, which keeps {@code table-gate.sh} simple.
     */
    public record TableMetrics(
            @JsonProperty("table_section_count") long sectionCount,
            @JsonProperty("table_section_rate") double sectionRate,
            @JsonProperty("table_doc_term_count") long docTermCount,
            @JsonProperty("table_doc_term_rate") double docTermRate,
            @JsonProperty("table_section_term_count") long sectionTermCount,
            @JsonProperty("table_section_term_rate") double sectionTermRate,
            @JsonProperty("table_section_term_strict_count") long sectionTermStrictCount,
            @JsonProperty("table_target_total") long targetTotal,
            @JsonProperty("table_target_ids") List<Long> targetIds,
            @JsonProperty("table_target_anchors") List<TargetAnchor> targetAnchors,
            @JsonProperty("table_excluded_anchors") List<TargetAnchor> excludedAnchors,
            @JsonProperty("doc_term_count") long globalDocTermCount,
            @JsonProperty("doc_term_rate") double globalDocTermRate,
            @JsonProperty("section_count") long globalSectionCount,
            @JsonProperty("section_rate") double globalSectionRate,
            @JsonProperty("corpus_fingerprint") String corpusFingerprint,
            @JsonProperty("corpus_content_sha256") String corpusContentSha256,
            @JsonProperty("eval_file_sha256") String evalFileSha256,
            @JsonProperty("table_branch_enabled") boolean tableBranchEnabled,
            @JsonProperty("table_boost") double tableBoost,
            @JsonProperty("table_branch_weight") double tableBranchWeight,
            @JsonProperty("table_branch_weight_unscoped") double tableBranchWeightUnscoped,
            @JsonProperty("table_branch_top_k") int tableBranchTopK,
            @JsonProperty("table_intent_max_doc_freq_ratio") double tableIntentMaxDocFreqRatio,
            @JsonProperty("table_branch_active_questions") int tableBranchActiveQuestions,
            @JsonProperty("table_intent_prefilter_count") int tableIntentPrefilterCount,
            @JsonProperty("table_intent_final_count") int tableIntentFinalCount,
            @JsonProperty("table_intent_rarity_evaluated") boolean tableIntentRarityEvaluated,
            @JsonProperty("table_intent_false_positive_count") Integer intentFalsePositiveCount,
            @JsonProperty("table_intent_recall_rate") Double intentRecallRate,
            @JsonProperty("intent_probes") boolean intentProbes) {

        public static final TableMetrics EMPTY = new TableMetrics(
                0, 0, 0, 0, 0, 0, 0, 0, List.of(), List.of(), List.of(), 0, 0, 0, 0,
                null, null, null, false, 0, 0, 0, 0, 0, 0, 0, 0, false, null, null, false);

        public TableMetrics {
            targetIds = targetIds == null ? List.of() : List.copyOf(targetIds);
            targetAnchors = targetAnchors == null ? List.of() : List.copyOf(targetAnchors);
            excludedAnchors = excludedAnchors == null ? List.of() : List.copyOf(excludedAnchors);
        }
    }

    /** Content-stable gold anchor used by {@code scripts/table-target.json}. */
    public record TargetAnchor(
            @JsonProperty("external_id") String externalId,
            @JsonProperty("heading_contains") String headingContains,
            @JsonProperty("must_contain_terms") List<String> mustContainTerms) {

        public TargetAnchor {
            mustContainTerms = mustContainTerms == null ? List.of() : List.copyOf(mustContainTerms);
        }
    }

    /**
     * Automatic-scope false-positive summary with explicit denominators.
     *
     * <p>{@code labelledQuestions} counts valid questions with a gold product;
     * it is the denominator for {@code falsePositiveRate}. A false positive is
     * an automatic (non-explicit) effective product that does not cover the
     * gold product, with the {@code db2} alias covering {@code db2-luw} and
     * {@code db2-zos}. A question with a null gold product is excluded from the
     * denominator and reported separately as {@code goldNullQuestions};
     * {@code goldNullWithEffectiveProduct} counts those that nevertheless got
     * an automatic scope. Explicitly scoped runs have zero false positives.
     */
    public record ScopeMetrics(
            int labelledQuestions,
            int falsePositives,
            double falsePositiveRate,
            int falsePositiveRateDenominator,
            int goldNullQuestions,
            int goldNullWithEffectiveProduct,
            int explicitScopedQuestions) {

        public static final ScopeMetrics EMPTY = new ScopeMetrics(0, 0, 0.0, 0, 0, 0, 0);
    }

    /**
     * Run-selection and search/ranking configuration provenance. Captured from
     * the actual run configuration and properties, not inferred from results.
     *
     * @param split                   normalized {@code kb.eval.split} value
     * @param splitSeed               split seed
     * @param productFilter           normalized product filter, nullable
     * @param questionsBefore         questions in the file before filtering
     * @param questionsAfter          questions selected for this run
     * @param selectedQuestionIdsHash SHA-256 over the sorted selected question ids
     * @param configHash              SHA-256 over the canonical ranking/search flags map
     * @param flags                   human-readable search/ranking switch values
     */
    public record RunConfig(
            String split,
            long splitSeed,
            String productFilter,
            int questionsBefore,
            int questionsAfter,
            String selectedQuestionIdsHash,
            String configHash,
            Map<String, Object> flags) {

        public RunConfig {
            split = split == null || split.isBlank() ? EvalSplit.OFF : split;
            flags = flags == null ? Map.of()
                    : Collections.unmodifiableMap(new LinkedHashMap<>(flags));
        }
    }

    /**
     * Compatibility constructor for callers and tests that predate the
     * fingerprint. Serialized JSON stays valid; only {@code corpus} is null.
     */
    public EvalReport(
            String generatedAt,
            String evalFile,
            int topK,
            String mode,
            boolean ignoreProduct,
            int totalQuestions,
            int validQuestions,
            int invalidQuestions,
            double recallAtK,
            double mrrAtK,
            double strictRecallAtK,
            double strictMrrAtK,
            long p50LatencyMs,
            long p95LatencyMs,
            long warmupMs,
            long citationChecked,
            long citationResolvable,
            long termChecked,
            long termMatched,
            List<CategoryMetrics> categories,
            List<QuestionResult> results) {
        this(generatedAt, evalFile, topK, mode, ignoreProduct, totalQuestions, validQuestions,
                invalidQuestions, recallAtK, mrrAtK, strictRecallAtK, strictMrrAtK, p50LatencyMs,
                p95LatencyMs, warmupMs, citationChecked, citationResolvable, termChecked,
                termMatched, categories, results, TableMetrics.EMPTY, null,
                0.0, 0.0, 0.0, 0.0, ScopeMetrics.EMPTY, null);
    }

    /** Compatibility constructor for callers that predate table metrics. */
    public EvalReport(
            String generatedAt,
            String evalFile,
            int topK,
            String mode,
            boolean ignoreProduct,
            int totalQuestions,
            int validQuestions,
            int invalidQuestions,
            double recallAtK,
            double mrrAtK,
            double strictRecallAtK,
            double strictMrrAtK,
            long p50LatencyMs,
            long p95LatencyMs,
            long warmupMs,
            long citationChecked,
            long citationResolvable,
            long termChecked,
            long termMatched,
            List<CategoryMetrics> categories,
            List<QuestionResult> results,
            CorpusFingerprint corpus) {
        this(generatedAt, evalFile, topK, mode, ignoreProduct, totalQuestions, validQuestions,
                invalidQuestions, recallAtK, mrrAtK, strictRecallAtK, strictMrrAtK, p50LatencyMs,
                p95LatencyMs, warmupMs, citationChecked, citationResolvable, termChecked,
                termMatched, categories, results, TableMetrics.EMPTY, corpus,
                0.0, 0.0, 0.0, 0.0, ScopeMetrics.EMPTY, null);
    }

    /** Compatibility constructor for callers that predate R@1/R@5 and scope provenance. */
    public EvalReport(
            String generatedAt,
            String evalFile,
            int topK,
            String mode,
            boolean ignoreProduct,
            int totalQuestions,
            int validQuestions,
            int invalidQuestions,
            double recallAtK,
            double mrrAtK,
            double strictRecallAtK,
            double strictMrrAtK,
            long p50LatencyMs,
            long p95LatencyMs,
            long warmupMs,
            long citationChecked,
            long citationResolvable,
            long termChecked,
            long termMatched,
            List<CategoryMetrics> categories,
            List<QuestionResult> results,
            TableMetrics table,
            CorpusFingerprint corpus) {
        this(generatedAt, evalFile, topK, mode, ignoreProduct, totalQuestions, validQuestions,
                invalidQuestions, recallAtK, mrrAtK, strictRecallAtK, strictMrrAtK, p50LatencyMs,
                p95LatencyMs, warmupMs, citationChecked, citationResolvable, termChecked,
                termMatched, categories, results, table, corpus,
                0.0, 0.0, 0.0, 0.0, ScopeMetrics.EMPTY, null);
    }

    public enum Status {
        HIT,
        MISS,
        INVALID
    }

    public record CategoryMetrics(String category, int questions, double recallAtK, double mrrAtK) {
    }

    public record QuestionResult(
            String id,
            String question,
            String category,
            String expected,
            Status status,
            String reason,
            int rank,
            Integer strictRank,
            Long matchedDocId,
            String matchedTitle,
            String matchedHeading,
            String top1Title,
            long latencyMs,
            Boolean citationOk,
            boolean termsChecked,
            boolean termsFound,
            String effectiveProduct,
            String scopeStrategy,
            String scopeReason) {

        /** Compatibility constructor for reports written before scope provenance. */
        public QuestionResult(String id, String question, String category, String expected,
                Status status, String reason, int rank, Integer strictRank, Long matchedDocId,
                String matchedTitle, String matchedHeading, String top1Title, long latencyMs,
                Boolean citationOk, boolean termsChecked, boolean termsFound) {
            this(id, question, category, expected, status, reason, rank, strictRank,
                    matchedDocId, matchedTitle, matchedHeading, top1Title, latencyMs,
                    citationOk, termsChecked, termsFound, null, null, null);
        }
    }

    public double citationRate() {
        return RetrievalMetrics.ratio(citationResolvable, citationChecked);
    }

    public double termRate() {
        return RetrievalMetrics.ratio(termMatched, termChecked);
    }

    public String renderMarkdown() {
        StringBuilder out = new StringBuilder();
        out.append("# KB retrieval evaluation\n\n");
        out.append("- Generated: ").append(generatedAt).append('\n');
        out.append("- Eval set: `").append(evalFile).append("`\n");
        out.append("- Top-K: ").append(topK).append('\n');
        out.append("- Mode: ").append(mode).append('\n');
        out.append("- Product filter: ")
                .append(ignoreProduct ? "ignored (product=null, MCP default path)" : "scoped per question")
                .append('\n');
        out.append("- Questions: ").append(totalQuestions)
                .append(" (valid ").append(validQuestions)
                .append(", invalid ").append(invalidQuestions).append(")\n");
        if (runConfig != null) {
            out.append("- Split: ").append(runConfig.split())
                    .append(" (seed ").append(runConfig.splitSeed()).append(")");
            if (runConfig.productFilter() != null) {
                out.append(", product filter ").append(runConfig.productFilter());
            }
            out.append(", selected ").append(runConfig.questionsAfter())
                    .append('/').append(runConfig.questionsBefore()).append('\n');
        }

        if (corpus != null) {
            out.append("- Corpus: ").append(corpus.documents()).append(" documents, ")
                    .append(corpus.chunks()).append(" chunks, ")
                    .append(corpus.sections()).append(" sections\n");
            out.append("- Index: generation ").append(corpus.indexGeneration())
                    .append(", watermark ").append(corpus.derbyRev())
                    .append(", indexed chunks ").append(corpus.indexedChunks());
            if (corpus.indexUpdatedAt() != null && !corpus.indexUpdatedAt().isBlank()) {
                out.append(", updated ").append(corpus.indexUpdatedAt());
            }
            out.append('\n');
            if (corpus.contentSha() != null && !corpus.contentSha().isBlank()) {
                out.append("- Content SHA-256: ").append(corpus.contentSha()).append('\n');
            }
            out.append("- Schema: v").append(corpus.schemaVersion())
                    .append(", app ").append(fingerprintValue(corpus.appVersion()))
                    .append(", commit ").append(fingerprintValue(corpus.commit()))
                    .append('\n');
            out.append("- Models: embedding ").append(fingerprintValue(corpus.embeddingModel()))
                    .append(", rerank ");
            if (corpus.rerankModel() == null) {
                out.append("disabled");
            } else {
                out.append(fingerprintValue(corpus.rerankModel()));
                if (!corpus.rerankProducts().isEmpty()) {
                    out.append(" (").append(String.join(", ", corpus.rerankProducts())).append(')');
                }
            }
            out.append('\n');
        }
        out.append('\n');

        out.append("## Summary\n\n");
        out.append("| Metric | Value |\n|---|---|\n");
        out.append("| Recall@1 | ").append(decimal(recallAt1)).append(" |\n");
        out.append("| Recall@5 | ").append(decimal(recallAt5)).append(" |\n");
        out.append("| Recall@").append(topK).append(" | ").append(decimal(recallAtK)).append(" |\n");
        out.append("| MRR@").append(topK).append(" | ").append(decimal(mrrAtK)).append(" |\n");
        out.append("| Recall@1 (strict substring) | ")
                .append(decimal(strictRecallAt1)).append(" |\n");
        out.append("| Recall@5 (strict substring) | ")
                .append(decimal(strictRecallAt5)).append(" |\n");
        out.append("| Recall@").append(topK).append(" (strict substring) | ")
                .append(decimal(strictRecallAtK)).append(" |\n");
        out.append("| MRR@").append(topK).append(" (strict substring) | ")
                .append(decimal(strictMrrAtK)).append(" |\n");
        out.append("| p50 latency | ").append(p50LatencyMs).append(" ms |\n");
        out.append("| p95 latency | ").append(p95LatencyMs).append(" ms |\n");
        out.append("| warmup (excluded) | ").append(warmupMs).append(" ms |\n");
        out.append("| Citation resolvable | ").append(percent(citationRate()))
                .append(" (").append(citationResolvable).append('/').append(citationChecked)
                .append(") |\n");
        if (termChecked > 0) {
            out.append("| Expected terms found | ").append(percent(termRate()))
                    .append(" (").append(termMatched).append('/').append(termChecked)
                    .append(") |\n");
        }
        if (table != null && table.targetTotal() > 0) {
            out.append("| TableSectionTerm@").append(topK).append(" | ")
                    .append(percent(table.sectionTermRate()))
                    .append(" (").append(table.sectionTermCount()).append('/')
                    .append(table.targetTotal()).append(") |\n");
            out.append("| TableSection@").append(topK).append(" | ")
                    .append(percent(table.sectionRate()))
                    .append(" (").append(table.sectionCount()).append('/')
                    .append(table.targetTotal()).append(") |\n");
            out.append("| TableDocTerm@").append(topK).append(" | ")
                    .append(percent(table.docTermRate()))
                    .append(" (").append(table.docTermCount()).append('/')
                    .append(table.targetTotal()).append(") |\n");
        }
        out.append('\n');

        if (scope != null) {
            out.append("## Scope provenance\n\n");
            out.append("| Metric | Value |\n|---|---|\n");
            out.append("| Labelled questions (gold product present, valid) | ")
                    .append(scope.labelledQuestions()).append(" |\n");
            out.append("| Automatic scope false positives | ")
                    .append(scope.falsePositives()).append('/')
                    .append(scope.falsePositiveRateDenominator()).append(" (")
                    .append(percent(scope.falsePositiveRate())).append(") |\n");
            out.append("| Gold-null questions (excluded from FP denominator) | ")
                    .append(scope.goldNullQuestions()).append(" |\n");
            out.append("| Gold-null with an automatic effective product | ")
                    .append(scope.goldNullWithEffectiveProduct()).append(" |\n");
            out.append("| Explicitly scoped questions | ")
                    .append(scope.explicitScopedQuestions()).append(" |\n");
            out.append('\n');
        }

        out.append("## By category\n\n");
        out.append("| Category | Questions | Recall@").append(topK).append(" | MRR@")
                .append(topK).append(" |\n|---|---|---|---|\n");
        for (CategoryMetrics category : categories) {
            out.append("| ").append(category.category())
                    .append(" | ").append(category.questions())
                    .append(" | ").append(decimal(category.recallAtK()))
                    .append(" | ").append(decimal(category.mrrAtK()))
                    .append(" |\n");
        }
        out.append('\n');

        List<QuestionResult> invalid = results.stream()
                .filter(result -> result.status() == Status.INVALID)
                .toList();
        if (!invalid.isEmpty()) {
            out.append("## Invalid questions\n\n");
            out.append("| ID | Question | Reason |\n|---|---|---|\n");
            for (QuestionResult result : invalid) {
                out.append("| ").append(escape(result.id()))
                        .append(" | ").append(escape(result.question()))
                        .append(" | ").append(escape(result.reason()))
                        .append(" |\n");
            }
            out.append('\n');
        }

        out.append("## Per question\n\n");
        out.append("| # | ID | Category | Rank | Expected | Top-1 | Latency | Question |\n");
        out.append("|---|---|---|---|---|---|---|---|\n");
        int index = 1;
        for (QuestionResult result : results) {
            String rank = switch (result.status()) {
                case HIT -> Integer.toString(result.rank());
                case MISS -> "miss";
                case INVALID -> "invalid";
            };
            out.append("| ").append(index++)
                    .append(" | ").append(escape(result.id()))
                    .append(" | ").append(escape(result.category()))
                    .append(" | ").append(rank)
                    .append(" | ").append(escape(result.expected()))
                    .append(" | ").append(escape(result.top1Title()))
                    .append(" | ").append(result.latencyMs()).append(" ms")
                    .append(" | ").append(escape(result.question()))
                    .append(" |\n");
        }
        return out.toString();
    }

    private static String fingerprintValue(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String percent(double value) {
        return String.format(Locale.ROOT, "%.1f%%", value * 100.0);
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("|", "\\|").replace('\n', ' ').replace('\r', ' ');
    }
}
