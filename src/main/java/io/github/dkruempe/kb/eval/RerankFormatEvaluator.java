package io.github.dkruempe.kb.eval;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.rerank.CrossEncoderModel;
import io.github.dkruempe.kb.rerank.CrossEncoderReranker;
import io.github.dkruempe.kb.rerank.RerankInputs;
import io.github.dkruempe.kb.search.QueryExpander;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.ChunkRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Offline comparison of cross-encoder input formats on one product family.
 * For every gold question it takes the un-reranked hybrid top-20, scores those
 * candidates under each format, and reports MRR@10, nDCG@10, Recall@10 and
 * latency per format and per product stratum, with a paired bootstrap over
 * questions. It never changes ranking; it only measures.
 *
 * <p>Format D is the un-reranked retrieval order and the baseline for every
 * delta. Format E reproduces the production passage (title + heading path) so
 * the harness can show whether a change is actually an improvement over what
 * ships today.
 */
@Service
public class RerankFormatEvaluator {

    private static final Logger log = LoggerFactory.getLogger(RerankFormatEvaluator.class);

    /** Candidate window retrieved before reranking; {@code SearchRequest.MAX_TOP_K}. */
    public static final int CANDIDATES = 20;
    /** Rank cutoff for all reported metrics. */
    public static final int METRIC_K = 10;
    /** Production top-N, measured separately so the latency column is deployable. */
    private static final int PRODUCTION_TOP_N = 5;

    private static final List<String> STRATUM_ORDER = List.of(
            "db2-luw", "db2-zos", "cics", "cobol", "hlasm", "zos");

    private final EvalSetLoader loader;
    private final EvalRunner evalRunner;
    private final ChunkRepository chunks;
    private final SearchService searchService;
    private final QueryExpander queryExpander;
    private final CrossEncoderModel model;
    private final CrossEncoderReranker reranker;
    private final KbProperties properties;

    public RerankFormatEvaluator(EvalSetLoader loader, EvalRunner evalRunner,
            ChunkRepository chunks, SearchService searchService, QueryExpander queryExpander,
            CrossEncoderModel model, CrossEncoderReranker reranker, KbProperties properties) {
        this.loader = loader;
        this.evalRunner = evalRunner;
        this.chunks = chunks;
        this.searchService = searchService;
        this.queryExpander = queryExpander;
        this.model = model;
        this.reranker = reranker;
        this.properties = properties;
    }

    /**
     * Runs the comparison and writes {@code rerank-formats.md}/{@code .json} to
     * the eval output directory. A missing model yields a report that says so
     * instead of a fabricated comparison.
     */
    public RerankFormatReport runAndWrite(Path evalFile) throws IOException {
        RerankFormatReport report = run(evalFile);
        Path outputDir = outputDir();
        Files.createDirectories(outputDir);
        ObjectMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        mapper.writeValue(outputDir.resolve("rerank-formats.json").toFile(), report);
        Files.writeString(outputDir.resolve("rerank-formats.md"), report.renderMarkdown());
        log.info("Rerank format report written to {}", outputDir.resolve("rerank-formats.md"));
        return report;
    }

    public RerankFormatReport run(Path evalFile) {
        EvalQuestionSet questionSet = loader.load(evalFile);
        boolean modelAvailable = model.available();
        List<Row> rows = new ArrayList<>();
        List<String> invalid = new ArrayList<>();
        List<Long> retrievalLatencies = new ArrayList<>();

        if (modelAvailable) {
            model.score("warmup", List.of("warmup passage"));
        } else {
            log.warn("Rerank model unavailable; reporting retrieval-only baseline");
        }

        for (EvalQuestion question : questionSet.questions()) {
            Set<Long> docIds = evalRunner.resolveDocIds(question);
            if (docIds.isEmpty()) {
                invalid.add(question.id());
                continue;
            }
            if (reranker.appliesTo(question.product())) {
                throw new IllegalStateException("Product '" + question.product()
                        + "' is configured for reranking, so the retrieved order is already "
                        + "reranked. Remove it from kb.rerank.products before measuring.");
            }
            long searchStart = System.nanoTime();
            SearchResult result = searchService.explain(new SearchRequest(
                    question.question(), CANDIDATES, "hybrid", question.product(),
                    null, null, 1000)).result();
            retrievalLatencies.add((System.nanoTime() - searchStart) / 1_000_000);
            List<SearchHit> hits = result.hits();
            // Production scores the expanded query, not the raw gold text.
            String scoringQuery = queryExpander.expand(question.question(), question.product());

            Map<String, Metric> metrics = new LinkedHashMap<>();
            metrics.put(Format.D.code, metric(hits, hits, docIds, question, 0L, 0L));
            if (modelAvailable && hits.size() >= 2) {
                for (Format format : Format.CANDIDATES) {
                    List<String> passages = passages(format, scoringQuery, hits);
                    long scoreStart = System.nanoTime();
                    double[] scores = model.score(scoringQuery, passages);
                    long score20Ms = (System.nanoTime() - scoreStart) / 1_000_000;
                    if (scores.length != passages.size()) {
                        throw new IllegalStateException("Model returned " + scores.length
                                + " scores for " + passages.size() + " passages");
                    }
                    List<SearchHit> order20 = reorder(hits, scores);
                    List<SearchHit> orderTopN = reorderTopN(hits, scores, PRODUCTION_TOP_N);

                    List<String> productionSlice = passages.subList(0,
                            Math.min(PRODUCTION_TOP_N, passages.size()));
                    long topStart = System.nanoTime();
                    model.score(scoringQuery, productionSlice);
                    long score5Ms = (System.nanoTime() - topStart) / 1_000_000;
                    metrics.put(format.code, metric(order20, orderTopN, docIds, question,
                            score20Ms, score5Ms));
                }
            }
            rows.add(new Row(question.product(), metrics));
        }

        List<FormatMetrics> overall = aggregateAll(rows, false);
        List<FormatMetrics> overallTopN = aggregateAll(rows, true);
        List<Stratum> strata = new ArrayList<>();
        List<Stratum> strataTopN = new ArrayList<>();
        for (String product : stratumOrder(rows)) {
            List<Row> subset = rows.stream()
                    .filter(row -> product.equals(row.product))
                    .toList();
            strata.add(new Stratum(product, aggregateAll(subset, false)));
            strataTopN.add(new Stratum(product, aggregateAll(subset, true)));
        }

        return new RerankFormatReport(
                Instant.now().toString(),
                evalFile.toString(),
                model.modelId(),
                modelAvailable,
                CANDIDATES,
                METRIC_K,
                PRODUCTION_TOP_N,
                questionSet.questions().size(),
                rows.size(),
                RetrievalMetrics.percentile(retrievalLatencies, 50),
                RetrievalMetrics.percentile(retrievalLatencies, 95),
                overall,
                overallTopN,
                List.copyOf(strata),
                List.copyOf(strataTopN),
                List.copyOf(invalid));
    }

    private static List<FormatMetrics> aggregateAll(List<Row> rows, boolean topN) {
        List<FormatMetrics> metrics = new ArrayList<>(Format.ALL.size());
        for (Format format : Format.ALL) {
            metrics.add(aggregate(rows, format, topN));
        }
        return List.copyOf(metrics);
    }

    private List<String> passages(Format format, String query, List<SearchHit> hits) {
        List<String> passages = new ArrayList<>(hits.size());
        for (SearchHit hit : hits) {
            String body = body(hit);
            passages.add(switch (format) {
                case A -> RerankInputs.firstTokens(body,
                        RerankInputs.DEFAULT_PASSAGE_TOKENS);
                case B -> RerankInputs.headingThenTokens(hit.headingPath(), body,
                        RerankInputs.DEFAULT_PASSAGE_TOKENS);
                case C -> RerankInputs.bestWindow(body, query,
                        RerankInputs.DEFAULT_PASSAGE_TOKENS,
                        RerankInputs.DEFAULT_WINDOW_STEP);
                case E -> RerankInputs.production(hit.title(), hit.headingPath());
                case D -> throw new IllegalArgumentException("D is not scored");
            });
        }
        return passages;
    }

    private String body(SearchHit hit) {
        return chunks.findById(hit.chunkId())
                .map(ChunkRecord::text)
                .orElse(hit.snippet());
    }

    private static List<SearchHit> reorder(List<SearchHit> hits, double[] scores) {
        return reorderTopN(hits, scores, hits.size());
    }

    /**
     * Reorders only the first {@code topN} hits and leaves the rest in retrieval
     * order. This mirrors production, where {@code kb.rerank.top-n} defaults to
     * 5, so a format is not rejected for displacing hits the reranker would
     * never have touched.
     */
    private static List<SearchHit> reorderTopN(List<SearchHit> hits, double[] scores, int topN) {
        int prefix = Math.min(Math.max(1, topN), hits.size());
        List<Integer> order = new ArrayList<>(prefix);
        for (int index = 0; index < prefix; index++) {
            order.add(index);
        }
        order.sort((left, right) -> {
            int byScore = Double.compare(scores[right], scores[left]);
            return byScore != 0 ? byScore : Integer.compare(left, right);
        });
        List<SearchHit> reranked = new ArrayList<>(hits);
        for (int position = 0; position < prefix; position++) {
            reranked.set(position, hits.get(order.get(position)));
        }
        return reranked;
    }

    private static Metric metric(List<SearchHit> order20, List<SearchHit> orderTopN,
            Set<Long> docIds, EvalQuestion question, long score20Ms, long score5Ms) {
        return new Metric(rankMetrics(order20, docIds, question),
                rankMetrics(orderTopN, docIds, question), score20Ms, score5Ms);
    }

    private static RankMetrics rankMetrics(List<SearchHit> order, Set<Long> docIds,
            EvalQuestion question) {
        int limit = Math.min(METRIC_K, order.size());
        int rank = HitMatcher.firstMatchingRank(order.subList(0, limit), docIds,
                question.headingContains());
        double reciprocal = rank > 0 ? 1.0 / rank : 0.0;
        double ndcg = rank > 0 ? 1.0 / (Math.log(rank + 1.0) / Math.log(2.0)) : 0.0;
        return new RankMetrics(rank, rank > 0 ? 1.0 : 0.0, reciprocal, ndcg);
    }

    private static FormatMetrics aggregate(List<Row> rows, Format format, boolean topN) {
        List<Double> recall = new ArrayList<>(rows.size());
        List<Double> mrr = new ArrayList<>(rows.size());
        List<Double> ndcg = new ArrayList<>(rows.size());
        List<Double> baselineNdcg = new ArrayList<>(rows.size());
        List<Double> baselineMrr = new ArrayList<>(rows.size());
        List<Double> baselineRecall = new ArrayList<>(rows.size());
        List<Long> score20 = new ArrayList<>(rows.size());
        List<Long> score5 = new ArrayList<>(rows.size());
        for (Row row : rows) {
            Metric candidateMetric = row.metrics.get(format.code);
            Metric baselineMetric = row.metrics.get(Format.D.code);
            if (candidateMetric == null || baselineMetric == null) {
                continue;
            }
            RankMetrics candidate = topN ? candidateMetric.topN : candidateMetric.top20;
            RankMetrics baseline = topN ? baselineMetric.topN : baselineMetric.top20;
            recall.add(candidate.recall);
            mrr.add(candidate.mrr);
            ndcg.add(candidate.ndcg);
            baselineRecall.add(baseline.recall);
            baselineMrr.add(baseline.mrr);
            baselineNdcg.add(baseline.ndcg);
            score20.add(candidateMetric.score20Ms);
            score5.add(candidateMetric.score5Ms);
        }
        int questions = ndcg.size();
        if (questions == 0) {
            return new FormatMetrics(format.code, format.label, 0, 0.0, 0.0, 0.0,
                    new PairedBootstrap.Interval(0.0, 0.0, 0.0),
                    new PairedBootstrap.Interval(0.0, 0.0, 0.0),
                    new PairedBootstrap.Interval(0.0, 0.0, 0.0), 0L, 0L);
        }
        return new FormatMetrics(
                format.code,
                format.label,
                questions,
                mean(recall),
                mean(mrr),
                mean(ndcg),
                PairedBootstrap.meanDifference(toArray(ndcg), toArray(baselineNdcg)),
                PairedBootstrap.meanDifference(toArray(mrr), toArray(baselineMrr)),
                PairedBootstrap.meanDifference(toArray(recall), toArray(baselineRecall)),
                RetrievalMetrics.percentile(score20, 95),
                RetrievalMetrics.percentile(score5, 95));
    }

    private static double mean(List<Double> values) {
        double sum = 0.0;
        for (double value : values) {
            sum += value;
        }
        return sum / values.size();
    }

    private static double[] toArray(List<Double> values) {
        double[] array = new double[values.size()];
        for (int index = 0; index < values.size(); index++) {
            array[index] = values.get(index);
        }
        return array;
    }

    private static List<String> stratumOrder(List<Row> rows) {
        List<String> present = new ArrayList<>();
        for (String product : STRATUM_ORDER) {
            if (rows.stream().anyMatch(row -> product.equals(row.product))) {
                present.add(product);
            }
        }
        rows.stream()
                .map(row -> row.product == null ? "unscoped" : row.product)
                .distinct()
                .filter(product -> !present.contains(product))
                .sorted()
                .forEach(present::add);
        return present;
    }

    private Path outputDir() {
        String configured = properties.getEval().getOutputDir();
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        return Path.of(properties.getHome(), "eval").toAbsolutePath().normalize();
    }

    private enum Format {
        D("D", "no rerank (baseline)"),
        A("A", "query + first 200 body words"),
        B("B", "query + heading + first 200 body words"),
        C("C", "query + best 200-word window"),
        E("E", "reference: production title + heading");

        static final List<Format> ALL = List.of(D, A, B, C, E);
        /** Formats that need the model; D is the retrieval order. */
        static final List<Format> CANDIDATES = List.of(A, B, C, E);

        final String code;
        final String label;

        Format(String code, String label) {
            this.code = code;
            this.label = label;
        }
    }

    /** One ranking's quality on a single question. */
    private record RankMetrics(int rank, double recall, double mrr, double ndcg) {
    }

    /**
     * Per-question metrics: {@code top20} reranks the whole candidate window,
     * {@code topN} reranks only the production prefix. Both scoring costs are
     * measured separately so latency matches the deployed {@code top-n}.
     */
    private record Metric(RankMetrics top20, RankMetrics topN,
            long score20Ms, long score5Ms) {
    }

    private record Row(String product, Map<String, Metric> metrics) {
    }

    /** One format on one stratum. Deltas are paired against format D. */
    public record FormatMetrics(String code, String label, int questions,
            double recall, double mrr, double ndcg,
            PairedBootstrap.Interval ndcgDelta,
            PairedBootstrap.Interval mrrDelta,
            PairedBootstrap.Interval recallDelta,
            long p95Score20Ms, long p95Score5Ms) {
    }

    /** One product stratum; {@code product} is "unscoped" for null products. */
    public record Stratum(String product, List<FormatMetrics> formats) {
    }

    public record RerankFormatReport(String generatedAt, String evalFile, String modelId,
            boolean modelAvailable, int candidates, int metricK, int topN, int totalQuestions,
            int validQuestions, long retrievalP50Ms, long retrievalP95Ms,
            List<FormatMetrics> overall, List<FormatMetrics> overallTopN,
            List<Stratum> strata, List<Stratum> strataTopN,
            List<String> invalidQuestions) {

        public String renderMarkdown() {
            StringBuilder out = new StringBuilder(8192);
            out.append("# Cross-encoder input formats on IBM gold questions\n\n");
            out.append("- Generated: ").append(generatedAt).append('\n');
            out.append("- Eval set: `").append(evalFile).append("`\n");
            out.append("- Model: `").append(modelId).append("` (")
                    .append(modelAvailable ? "available" : "UNAVAILABLE").append(")\n");
            out.append("- Candidates per question: ").append(candidates)
                    .append(", metrics at ").append(metricK)
                    .append(", production top-n: ").append(topN).append('\n');
            out.append("- Questions: ").append(totalQuestions).append(" (valid ")
                    .append(validQuestions).append(", invalid ")
                    .append(totalQuestions - validQuestions).append(")\n");
            out.append("- Retrieval p50/p95: ").append(retrievalP50Ms).append(" / ")
                    .append(retrievalP95Ms).append(" ms\n");
            out.append("- Passages are scored with the same expanded query production uses.\n");
            out.append("- Paired bootstrap: 10 000 resamples over questions, seed 42, "
                    + "95 % percentile interval\n");
            out.append("- nDCG@10 equals MRR@10 here: each question has one binary gold "
                    + "section, so IDCG = 1.\n");
            out.append("- Format E is a reference for the input that ships today, not a "
                    + "candidate.\n\n");
            if (!modelAvailable) {
                out.append("**Model unavailable: no rerank comparison was run.**\n\n");
            }
            out.append("## Overall - rerank top-").append(candidates).append("\n\n");
            renderTable(out, overall);
            out.append("## Overall - rerank top-").append(topN)
                    .append(" (production setting)\n\n");
            renderTable(out, overallTopN);
            for (int index = 0; index < strata.size(); index++) {
                Stratum stratum = strata.get(index);
                out.append("## ").append(stratum.product()).append(" (n=")
                        .append(stratum.formats().isEmpty() ? 0
                                : stratum.formats().get(0).questions())
                        .append(") - rerank top-").append(candidates).append("\n\n");
                renderTable(out, stratum.formats());
                if (index < strataTopN.size()) {
                    out.append("## ").append(stratum.product()).append(" (n=")
                            .append(stratum.formats().isEmpty() ? 0
                                    : stratum.formats().get(0).questions())
                            .append(") - rerank top-").append(topN).append("\n\n");
                    renderTable(out, strataTopN.get(index).formats());
                }
            }
            if (!invalidQuestions.isEmpty()) {
                out.append("## Invalid questions\n\n");
                for (String id : invalidQuestions) {
                    out.append("- ").append(id).append('\n');
                }
            }
            return out.toString();
        }

        private static void renderTable(StringBuilder out, List<FormatMetrics> metrics) {
            out.append("| Format | Recall@10 | MRR@10 | nDCG@10 | ΔnDCG@10 vs D [95% CI] "
                    + "| ΔMRR@10 vs D [95% CI] | p95 score@20 | p95 score@5 |\n");
            out.append("|---|---|---|---|---|---|---|---|\n");
            for (FormatMetrics row : metrics) {
                out.append("| ").append(row.code()).append(' ').append(row.label())
                        .append(" | ").append(format(row.recall()))
                        .append(" | ").append(format(row.mrr()))
                        .append(" | ").append(format(row.ndcg()))
                        .append(" | ").append(interval(row.ndcgDelta()))
                        .append(" | ").append(interval(row.mrrDelta()))
                        .append(" | ").append(row.p95Score20Ms()).append(" ms")
                        .append(" | ").append(row.p95Score5Ms()).append(" ms")
                        .append(" |\n");
            }
            out.append('\n');
        }

        private static String format(double value) {
            return String.format(java.util.Locale.ROOT, "%.3f", value);
        }

        private static String interval(PairedBootstrap.Interval interval) {
            return String.format(java.util.Locale.ROOT, "%+.3f [%+.3f, %+.3f]",
                    interval.mean(), interval.low(), interval.high());
        }
    }
}
