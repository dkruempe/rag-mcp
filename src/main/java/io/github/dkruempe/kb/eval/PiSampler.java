package io.github.dkruempe.kb.eval;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Phase 1 of {@code docs/plans/2026-10-30-answerability.md}: sample logged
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
    /** Top-5 evidence rows for a fixed query list; only written in rescore mode. */
    private final List<Evidence> evidence = new ArrayList<>();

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
        String queryFile = properties.getEval().getPiQueries();
        boolean fromLog = queryFile == null || queryFile.isBlank();
        evidence.clear();
        List<Sample> out = fromLog ? sampleLog(samples, seed) : rescore(Path.of(queryFile));
        Path csv = outputPath();
        Files.createDirectories(csv.getParent());
        Files.writeString(csv, renderCsv(out));
        Report report = summarize(out, seed);
        if (!fromLog) {
            Files.writeString(csv.resolveSibling("pi-evidence.md"), renderEvidence(evidence));
        }
        if (fromLog) {
            // The summary describes the uniform log sample; a fixed query list
            // only refreshes evidence and must not overwrite that summary.
            Files.writeString(csv.resolveSibling("pi-sample.md"), renderMarkdown(report));
        }
        log.info("pi-sample: {} queries written to {}", out.size(), csv);
        return report;
    }

    /** Uniform sample from the query log (the historical behaviour). */
    private List<Sample> sampleLog(int samples, long seed) {
        List<QueryLogRepository.QueryLogRow> rows = queryLog.sample(samples, seed);
        List<Sample> out = new ArrayList<>(rows.size());
        for (QueryLogRepository.QueryLogRow row : rows) {
            out.add(search(row.id(), row.queryText(), row.mode()));
        }
        return out;
    }

    /** Fixed query list: re-run every row against the current index. */
    private List<Sample> rescore(Path file) throws IOException {
        String source = file.toAbsolutePath().normalize().toString();
        List<QueryRow> rows = parseQueries(Files.readString(file), source);
        List<Sample> out = new ArrayList<>(rows.size());
        for (QueryRow row : rows) {
            String mode = row.mode() == null ? properties.getEval().getMode() : row.mode();
            out.add(search(row.id(), row.query(), mode));
        }
        log.info("pi-sample: rescored {} fixed queries from {}", out.size(), source);
        return out;
    }

    private Sample search(long id, String query, String requestedMode) {
        SearchRequest request = new SearchRequest(query, 10, requestedMode,
                null, null, null, 300);
        SearchService.SearchExplanation explanation = searchService.explain(request);
        SearchResult result = explanation.result();
        int rank = 0;
        for (SearchHit hit : result.hits()) {
            if (++rank > 5) {
                break;
            }
            evidence.add(new Evidence(id, query, rank, hit.chunkId(), hit.docId(), hit.title(),
                    hit.headingPath(), hit.product(), hit.snippet()));
        }
        SearchHit top = result.hits().isEmpty() ? null : result.hits().get(0);
        boolean answerable = explanation.mixed() != null
                ? explanation.mixed().answerable()
                : result.answerable();
        return new Sample(id, query, requestedMode, result.mode(),
                top == null ? null : top.docId(),
                top == null ? null : top.title(),
                top == null ? null : top.headingPath(),
                top5(result.hits()),
                top == null ? null : top.product(),
                result.hits().size(), answerable, result.confidence(),
                top == null ? null : top.snippet());
    }

    /** One fixed query row from {@code kb.eval.pi-queries}. */
    record QueryRow(long id, String query, String mode) {
    }

    /** One of the five ranked passages a labeler has to judge. */
    record Evidence(long id, String query, int rank, long chunkId, long docId, String title,
            String heading, String product, String snippet) {
    }

    /**
     * Human-readable top-5 evidence for a fixed query list. The labeler reads
     * one block per query instead of guessing from a single snippet.
     */
    static String renderEvidence(List<Evidence> rows) {
        StringBuilder out = new StringBuilder("# pi evidence\n\n");
        Map<Long, List<Evidence>> byId = new LinkedHashMap<>();
        for (Evidence row : rows) {
            byId.computeIfAbsent(row.id(), ignored -> new ArrayList<>()).add(row);
        }
        for (Map.Entry<Long, List<Evidence>> entry : byId.entrySet()) {
            List<Evidence> hits = entry.getValue();
            out.append("## ").append(entry.getKey()).append(" — ")
                    .append(hits.get(0).query()).append("\n\n");
            for (Evidence hit : hits) {
                out.append(hit.rank()).append(". **").append(hit.title()).append("**");
                if (hit.heading() != null && !hit.heading().isBlank()) {
                    out.append(" — ").append(hit.heading());
                }
                out.append("\n\n> ").append(hit.snippet() == null ? ""
                        : hit.snippet().replace("\n", " ")).append("\n\n");
            }
        }
        return out.toString();
    }

    /**
     * Header-based CSV reading: columns are looked up by name, quoted fields may
     * contain commas, doubled quotes and line breaks, and a UTF-8 BOM plus CRLF
     * endings are tolerated. {@code id} and {@code query} are required,
     * {@code mode} is optional.
     */
    static List<QueryRow> parseQueries(String content, String source) {
        String text = content.startsWith("\uFEFF") ? content.substring(1) : content;
        text = text.replace("\r\n", "\n");
        List<List<String>> records = PiSampleReport.splitRecords(text, source);
        if (records.isEmpty()) {
            throw new IllegalArgumentException(source + ": empty CSV, header line is missing");
        }
        List<String> header = new ArrayList<>(records.get(0).size());
        for (String column : records.get(0)) {
            header.add(column.trim().toLowerCase(Locale.ROOT));
        }
        int idIndex = requireColumn(header, "id", source);
        int queryIndex = requireColumn(header, "query", source);
        int modeIndex = header.indexOf("mode");

        List<QueryRow> rows = new ArrayList<>();
        for (int index = 1; index < records.size(); index++) {
            List<String> fields = records.get(index);
            if (fields.size() == 1 && fields.get(0).isBlank()) {
                continue;
            }
            int recordNumber = index + 1;
            String id = field(fields, idIndex, source, recordNumber).trim();
            long numericId;
            try {
                numericId = Long.parseLong(id);
            } catch (NumberFormatException ex) {
                throw new IllegalArgumentException(source + ": record " + recordNumber
                        + ": id '" + id + "' is not a number", ex);
            }
            String query = field(fields, queryIndex, source, recordNumber);
            String mode = modeIndex < 0 ? null
                    : field(fields, modeIndex, source, recordNumber).trim();
            rows.add(new QueryRow(numericId, query, mode == null || mode.isBlank() ? null : mode));
        }
        return rows;
    }

    private static int requireColumn(List<String> header, String name, String source) {
        int index = header.indexOf(name);
        if (index < 0) {
            throw new IllegalArgumentException(source + ": missing column '" + name
                    + "' (header: " + String.join(",", header) + ")");
        }
        return index;
    }

    private static String field(List<String> fields, int index, String source, int record) {
        if (index >= fields.size()) {
            throw new IllegalArgumentException(source + ": record " + record + " has "
                    + fields.size() + " column(s), expected at least " + (index + 1));
        }
        return fields.get(index);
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
