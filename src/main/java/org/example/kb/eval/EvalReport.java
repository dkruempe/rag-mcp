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
        List<QuestionResult> results) {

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
                .append(", invalid ").append(invalidQuestions).append(")\n\n");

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
