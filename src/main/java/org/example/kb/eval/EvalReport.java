package org.example.kb.eval;

import java.util.List;
import java.util.Locale;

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
        CorpusFingerprint corpus) {

    /**
     * Corpus and build identity of a report. Numbers are additive to the report
     * contract: reports written before this field existed deserialize with
     * {@code corpus == null}.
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
            List<String> rerankProducts) {

        public CorpusFingerprint {
            rerankProducts = rerankProducts == null ? List.of() : List.copyOf(rerankProducts);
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
                termMatched, categories, results, null);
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
            Long matchedDocId,
            String matchedTitle,
            String matchedHeading,
            String top1Title,
            long latencyMs,
            Boolean citationOk,
            boolean termsChecked,
            boolean termsFound) {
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
        out.append("| Recall@").append(topK).append(" | ").append(decimal(recallAtK)).append(" |\n");
        out.append("| MRR@").append(topK).append(" | ").append(decimal(mrrAtK)).append(" |\n");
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
        out.append('\n');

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
