package io.github.dkruempe.kb.ops;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Result of one {@code --kb.mode=load-test} run. Latencies are wall-clock
 * nanoseconds per call, measured around the real {@code SearchService}. The
 * embedding sample is the part of that call spent obtaining the query vector
 * (only pre-embedded for vector/hybrid/deep; keyword and auto do not pre-embed);
 * the rest covers index retrieval, reranking, the answerability gates and
 * result construction. Load-test calls suppress the query log and live
 * metrics.
 */
public record LoadTestReport(
        Instant generatedAt,
        int clients,
        int searches,
        int distinctQueries,
        String mode,
        String product,
        String queryFile,
        int warmupQueries,
        long warmupMs,
        long elapsedNanos,
        int errors,
        List<String> errorSamples,
        boolean embeddingAvailable,
        List<Sample> samples) {

    /** One measured call: total wall time and the embedding share of it. */
    public record Sample(long totalNanos, long embeddingNanos) {
    }

    public double qps() {
        return elapsedNanos <= 0 ? 0.0 : samples.size() * 1_000_000_000.0 / elapsedNanos;
    }

    public long p50() {
        return percentile(totals(), 50);
    }

    public long p95() {
        return percentile(totals(), 95);
    }

    public long p99() {
        return percentile(totals(), 99);
    }

    public long max() {
        return percentile(totals(), 100);
    }

    /** Embedding share of the summed call time; 0 when the model is unavailable. */
    public double embeddingShare() {
        long total = samples.stream().mapToLong(Sample::totalNanos).sum();
        long embed = samples.stream().mapToLong(Sample::embeddingNanos).sum();
        return total <= 0 ? 0.0 : (double) embed / total;
    }

    public long embeddingP50() {
        return percentile(embeddings(), 50);
    }

    public long embeddingP95() {
        return percentile(embeddings(), 95);
    }

    public long restP50() {
        return percentile(rest(), 50);
    }

    public long restP95() {
        return percentile(rest(), 95);
    }

    /** The stage that owns most of the measured time, as a short hint. */
    public String dominantStage() {
        if (!embeddingAvailable) {
            return "query embedding unavailable (keyword fallback), no split";
        }
        double share = embeddingShare();
        if (Math.abs(share - 0.5) < 0.1) {
            return String.format(Locale.ROOT,
                    "no clear split (embedding %d %%, rest %d %%)",
                    Math.round(share * 100), Math.round((1.0 - share) * 100));
        }
        return share > 0.5
                ? "query embedding (ONNX inference)"
                : "index + gates (Lucene, answerability)";
    }

    public String summaryLine() {
        String embedding = embeddingAvailable
                ? Math.round(embeddingShare() * 100) + " %"
                : "n/a";
        return String.format(Locale.ROOT,
                "load-test: %d clients, %d searches, %s, %.2f qps, p50 %d ms, p95 %d ms, "
                        + "p99 %d ms, %d errors, embedding %s",
                clients, searches, mode, qps(), millis(p50()), millis(p95()), millis(p99()),
                errors, embedding);
    }

    public String renderMarkdown() {
        StringBuilder out = new StringBuilder();
        out.append("# Concurrent search load test\n\n");
        out.append("- Generated: ").append(generatedAt).append('\n');
        out.append("- Clients: ").append(clients).append('\n');
        out.append("- Searches: ").append(searches).append(" (").append(samples.size())
                .append(" measured, ").append(errors).append(" errors)\n");
        out.append("- Distinct queries: ").append(distinctQueries).append('\n');
        out.append("- Mode: ").append(mode).append('\n');
        out.append("- Product filter: ").append(product == null ? "none" : product).append('\n');
        out.append("- Query source: ")
                .append(queryFile == null ? "built-in list" : "`" + queryFile + "`").append('\n');
        out.append("- Warmup (excluded): ").append(warmupQueries).append(" queries, ")
                .append(warmupMs).append(" ms\n");
        out.append("- Wall time: ").append(millis(elapsedNanos)).append(" ms\n");
        out.append("- Throughput: ").append(decimal(qps())).append(" qps\n\n");

        out.append("## Latency\n\n");
        out.append("| Metric | Total | Query embedding | Rest (index + gates) |\n");
        out.append("|---|---|---|---|\n");
        out.append("| p50 | ").append(millis(p50())).append(" ms | ")
                .append(millis(embeddingP50())).append(" ms | ")
                .append(millis(restP50())).append(" ms |\n");
        out.append("| p95 | ").append(millis(p95())).append(" ms | ")
                .append(millis(embeddingP95())).append(" ms | ")
                .append(millis(restP95())).append(" ms |\n");
        out.append("| p99 | ").append(millis(p99())).append(" ms | — | — |\n");
        out.append("| max | ").append(millis(max())).append(" ms | — | — |\n\n");

        out.append("Embedding share of summed call time: ")
                .append(decimal(embeddingShare() * 100)).append(" %\n\n");

        out.append("## Interpretation\n\n");
        out.append("- Dominant stage: **").append(dominantStage()).append("**.\n");
        out.append("- `distinct queries` vs `searches`: repeated questions are served from the ")
                .append("256-entry query-vector cache and the result cache, so the embedding ")
                .append("share shrinks with repetition. Use a query file with at least as many ")
                .append("distinct questions as searches to measure cold inference.\n");
        out.append("- For vector/hybrid/deep per call the query vector is requested first so ")
                .append("the embedding share is measurable; `SearchService` then reuses the ")
                .append("cached vector. Keyword never embeds; auto skips pre-embedding because ")
                .append("it may resolve to keyword. With `kb.search.query-cache-size=0` the ")
                .append("ONNX work would run twice per call in the pre-embedded modes.\n");
        out.append("- Load-test calls use `recordQuery=false` and `recordMetrics=false`: they ")
                .append("do not write `query_log` rows or live metrics.\n");
        if (!errorSamples.isEmpty()) {
            out.append("- Error samples:\n");
            errorSamples.forEach(line -> out.append("  - ").append(escape(line)).append('\n'));
        }
        out.append("- Measurement only: no defaults, thread counts or cache sizes were changed.\n");
        return out.toString();
    }

    private List<Long> totals() {
        return samples.stream().map(Sample::totalNanos).toList();
    }

    private List<Long> embeddings() {
        return samples.stream().map(Sample::embeddingNanos).toList();
    }

    private List<Long> rest() {
        List<Long> values = new ArrayList<>(samples.size());
        for (Sample sample : samples) {
            values.add(Math.max(0L, sample.totalNanos() - sample.embeddingNanos()));
        }
        return values;
    }

    /** Nearest-rank percentile; empty input reports 0. */
    static long percentile(List<Long> values, int percent) {
        if (values.isEmpty()) {
            return 0L;
        }
        List<Long> sorted = new ArrayList<>(values);
        sorted.sort(null);
        int rank = (int) Math.ceil(percent / 100.0 * sorted.size()) - 1;
        return sorted.get(Math.max(0, Math.min(rank, sorted.size() - 1)));
    }

    private static long millis(long nanos) {
        return Math.round(nanos / 1_000_000.0);
    }

    private static String decimal(double value) {
        return String.format(Locale.ROOT, "%.2f", value);
    }

    private static String escape(String value) {
        return value.replace("|", "\\|").replace("\n", " ");
    }
}
