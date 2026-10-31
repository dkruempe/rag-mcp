package org.example.kb.eval;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.search.SearchService;
import org.example.kb.store.QueryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Phase 1 of {@code docs/PLAN-ANSWERABILITY-2026-10-30.md}: sample logged
 * queries, re-run them, and export the evidence for blind annotation.
 *
 * <p>The sample is uniform over the whole log, so old rows without a product
 * are re-run unscoped - the harder setting. {@code pi} measured this way is
 * therefore a lower bound, not an unbiased estimate of the scoped traffic.
 */
@Service
public class PiSampler {

    private static final Logger log = LoggerFactory.getLogger(PiSampler.class);

    private final QueryLogRepository queryLog;
    private final SearchService searchService;
    private final KbProperties properties;

    public PiSampler(QueryLogRepository queryLog, SearchService searchService,
            KbProperties properties) {
        this.queryLog = queryLog;
        this.searchService = searchService;
        this.properties = properties;
    }

    /** One sampled query with the evidence a human needs to label it. */
    public record Sample(long logId, String query, String modeLogged, String modeNow,
            Long topDocId, String topTitle, String topHeading, String top5, String topProduct,
            int hits, boolean answerable, double confidence, String snippet) {
    }

    public Report run(int samples, long seed) throws IOException {
        List<QueryLogRepository.QueryLogRow> rows = queryLog.sample(samples, seed);
        List<Sample> out = new ArrayList<>(rows.size());
        for (QueryLogRepository.QueryLogRow row : rows) {
            SearchRequest request = new SearchRequest(row.queryText(), 10, row.mode(),
                    null, null, null, 300);
            SearchService.SearchExplanation explanation = searchService.explain(request);
            SearchResult result = explanation.result();
            SearchHit top = result.hits().isEmpty() ? null : result.hits().get(0);
            boolean answerable = explanation.mixed() != null
                    ? explanation.mixed().answerable()
                    : result.answerable();
            out.add(new Sample(row.id(), row.queryText(), row.mode(), result.mode(),
                    top == null ? null : top.docId(),
                    top == null ? null : top.title(),
                    top == null ? null : top.headingPath(),
                    top5(result.hits()),
                    top == null ? null : top.product(),
                    result.hits().size(), answerable, result.confidence(),
                    top == null ? null : top.snippet()));
        }
        Path csv = outputPath();
        Files.createDirectories(csv.getParent());
        Files.writeString(csv, renderCsv(out));
        Report report = summarize(out, seed);
        Files.writeString(csv.resolveSibling("pi-sample.md"), renderMarkdown(report));
        log.info("pi-sample: {} queries written to {}", out.size(), csv);
        return report;
    }

    public record Report(int sampled, int withHits, int answerable, long seed,
            Map<String, Integer> byMode, Map<String, Integer> byProduct) {

        /** Share of sampled queries the corpus can answer, lower bound (unscoped re-run). */
        public double piLowerBound() {
            return sampled == 0 ? 0.0 : (double) answerable / sampled;
        }
    }

    private Report summarize(List<Sample> samples, long seed) {
        Map<String, Integer> byMode = new LinkedHashMap<>();
        Map<String, Integer> byProduct = new LinkedHashMap<>();
        int withHits = 0;
        int answerable = 0;
        for (Sample sample : samples) {
            byMode.merge(sample.modeNow() == null ? "none" : sample.modeNow(), 1, Integer::sum);
            byProduct.merge(sample.topProduct() == null ? "none" : sample.topProduct(), 1,
                    Integer::sum);
            if (sample.hits() > 0) {
                withHits++;
            }
            if (sample.answerable()) {
                answerable++;
            }
        }
        return new Report(samples.size(), withHits, answerable, seed, byMode, byProduct);
    }

    /** Compact view of the first five hits for the annotator. */
    private static String top5(List<SearchHit> hits) {
        StringBuilder out = new StringBuilder();
        int limit = Math.min(5, hits.size());
        for (int index = 0; index < limit; index++) {
            SearchHit hit = hits.get(index);
            if (index > 0) {
                out.append(" || ");
            }
            out.append(index + 1).append(". ").append(hit.title());
            if (hit.headingPath() != null && !hit.headingPath().isBlank()) {
                out.append(" > ").append(hit.headingPath());
            }
        }
        return out.toString();
    }

    private Path outputPath() {
        String configured = properties.getEval().getPiOut();
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        return Path.of(properties.getHome(), "eval", "pi-sample.csv").toAbsolutePath().normalize();
    }

    static String renderCsv(List<Sample> samples) {
        StringBuilder out = new StringBuilder(
                "id,query,mode_logged,mode_now,top_doc,top_title,top_heading,top5,top_product,"
                        + "hits,answerable_mixed,confidence,supported,snippet\n");
        for (Sample sample : samples) {
            out.append(sample.logId()).append(',')
                    .append(quote(sample.query())).append(',')
                    .append(quote(sample.modeLogged())).append(',')
                    .append(quote(sample.modeNow())).append(',')
                    .append(sample.topDocId() == null ? "" : sample.topDocId()).append(',')
                    .append(quote(sample.topTitle())).append(',')
                    .append(quote(sample.topHeading())).append(',')
                    .append(quote(sample.top5())).append(',')
                    .append(quote(sample.topProduct())).append(',')
                    .append(sample.hits()).append(',')
                    .append(sample.answerable()).append(',')
                    .append(String.format(Locale.ROOT, "%.3f", sample.confidence())).append(',')
                    // Empty column: the annotator fills 1/0, never the gate.
                    .append(',')
                    .append(quote(sample.snippet())).append('\n');
        }
        return out.toString();
    }

    private static String renderMarkdown(Report report) {
        StringBuilder out = new StringBuilder("# pi sample\n\n");
        out.append("- sampled: ").append(report.sampled()).append('\n');
        out.append("- with hits: ").append(report.withHits()).append('\n');
        out.append("- mixed says answerable: ").append(report.answerable())
                .append(" (lower bound for pi, unscoped re-run)\n");
        out.append("- seed: ").append(report.seed()).append("\n\n");
        out.append("## by result mode\n\n");
        report.byMode().forEach((key, value) -> out.append("- ").append(key).append(": ")
                .append(value).append('\n'));
        out.append("\n## by top-document product\n\n");
        report.byProduct().forEach((key, value) -> out.append("- ").append(key).append(": ")
                .append(value).append('\n'));
        out.append("\nLabel `supported` in pi-sample.csv (1 = a top-5 passage states the fact).\n");
        return out.toString();
    }

    private static String quote(String value) {
        if (value == null || value.isEmpty()) {
            return "";
        }
        boolean needsQuotes = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        if (!needsQuotes) {
            return value;
        }
        return '"' + value.replace("\"", "\"\"") + '"';
    }
}
