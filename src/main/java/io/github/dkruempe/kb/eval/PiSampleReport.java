package io.github.dkruempe.kb.eval;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

import com.fasterxml.jackson.annotation.JsonProperty;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads the annotated {@code pi-sample.csv} and reports the share of sampled
 * queries whose top-5 evidence supports the answer.
 *
 * <p>Pure file-to-report logic: no database, no search, no answerability gate.
 * A blank {@code supported} cell means "not annotated yet" and is excluded from
 * every denominator; a non-blank value outside {@code 1/0/true/false/yes/no} is
 * an error, never a silent zero.
 */
public final class PiSampleReport {

    private PiSampleReport() {
    }

    /** One data row with only the columns the report needs. */
    public record Row(String id, String product, String answerableMixed, Boolean supported) {
    }

    /** Labeled row count, supported count and rate for one group. */
    public record Bucket(int labeled, int supported,
            @JsonProperty("supported_rate") double supportedRate) {
    }

    /**
     * Aggregates over labeled rows only. {@code rows} counts every data row,
     * {@code labeled} is the denominator of all rates.
     */
    public record Report(int rows, int labeled, int supported,
            @JsonProperty("supported_rate") double supportedRate,
            @JsonProperty("by_top_product") Map<String, Bucket> byTopProduct,
            @JsonProperty("by_answerable_mixed") Map<String, Bucket> byAnswerableMixed,
            @JsonProperty("confusion") Map<String, Map<String, Integer>> confusion) {

        public int unlabeled() {
            return rows - labeled;
        }
    }

    /**
     * Pre-Spring entry point: reads the CSV, writes the report under
     * {@code $KB_HOME/eval} and prints the summary. No database, no search and
     * no instance lock, so it also runs while {@code serve} is active.
     */
    public static Report runOffline(Path home, Path labels, PrintStream out) throws IOException {
        return runOffline(home, labels, null, out);
    }

    /**
     * Same as {@link #runOffline(Path, Path, PrintStream)} but honours an explicit
     * output directory. A {@code null} directory means {@code $KB_HOME/eval}.
     */
    public static Report runOffline(Path home, Path labels, Path outputDir, PrintStream out)
            throws IOException {
        Path csv = labels.toAbsolutePath().normalize();
        Path target = outputDir != null
                ? outputDir.toAbsolutePath().normalize()
                : home.toAbsolutePath().normalize().resolve("eval");
        Report report = write(csv, target);
        String rate = String.format(Locale.ROOT, "%.3f", report.supportedRate());
        out.println("pi-report: " + report.supported() + "/" + report.labeled()
                + " labeled rows supported (supported_rate " + rate + "), "
                + report.unlabeled() + " unlabeled");
        out.println("pi-report: written to " + target.resolve("pi-support.md"));
        return report;
    }

    /** Reads the annotated CSV and writes {@code pi-support.md}/{@code .json}. */
    public static Report write(Path csv, Path outputDir) throws IOException {
        Report report = read(csv);
        Files.createDirectories(outputDir);
        Files.writeString(outputDir.resolve("pi-support.md"), renderMarkdown(report, csv),
                StandardCharsets.UTF_8);
        ObjectMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        mapper.writeValue(outputDir.resolve("pi-support.json").toFile(), report);
        return report;
    }

    public static Report read(Path csv) throws IOException {
        return analyze(parse(Files.readString(csv, StandardCharsets.UTF_8), csv.toString()));
    }

    /**
     * RFC 4180-like parsing: quoted fields may contain commas, doubled quotes
     * and line breaks; a UTF-8 BOM and CRLF line endings are tolerated. Columns
     * are addressed by header name.
     */
    static List<Row> parse(String content, String source) {
        String text = content.startsWith("\uFEFF") ? content.substring(1) : content;
        text = text.replace("\r\n", "\n");
        List<List<String>> records = splitRecords(text, source);
        if (records.isEmpty()) {
            throw new IllegalArgumentException(source + ": empty CSV, header line is missing");
        }
        List<String> header = new ArrayList<>(records.get(0).size());
        for (String column : records.get(0)) {
            header.add(column.trim().toLowerCase(Locale.ROOT));
        }
        int supportedIndex = requireColumn(header, "supported", source);
        int productIndex = requireColumn(header, "top_product", source);
        int answerableIndex = requireColumn(header, "answerable_mixed", source);
        int idIndex = header.indexOf("id");

        List<Row> rows = new ArrayList<>();
        for (int index = 1; index < records.size(); index++) {
            List<String> fields = records.get(index);
            if (fields.size() == 1 && fields.get(0).isBlank()) {
                continue;
            }
            int recordNumber = index + 1;
            String id = idIndex >= 0 && idIndex < fields.size()
                    ? fields.get(idIndex).trim()
                    : "";
            Boolean supported = parseLabel(
                    field(fields, supportedIndex, source, recordNumber),
                    source, recordNumber, id);
            rows.add(new Row(id,
                    field(fields, productIndex, source, recordNumber).trim(),
                    field(fields, answerableIndex, source, recordNumber).trim(),
                    supported));
        }
        return rows;
    }

    public static Report analyze(List<Row> rows) {
        int labeled = 0;
        int supported = 0;
        Map<String, int[]> byProduct = new TreeMap<>();
        Map<String, int[]> byAnswerable = new TreeMap<>();
        Map<String, Map<String, Integer>> confusion = new LinkedHashMap<>();
        confusion.put("true", new LinkedHashMap<>());
        confusion.put("false", new LinkedHashMap<>());
        confusion.put("unknown", new LinkedHashMap<>());

        for (Row row : rows) {
            if (row.supported() == null) {
                continue;
            }
            labeled++;
            if (row.supported()) {
                supported++;
            }
            String product = row.product() == null || row.product().isBlank()
                    ? "none"
                    : row.product();
            String answerable = normalizeBucket(row.answerableMixed());
            bump(byProduct, product, row.supported());
            bump(byAnswerable, answerable, row.supported());
            confusion.computeIfAbsent(answerable, key -> new LinkedHashMap<>())
                    .merge(row.supported() ? "supported" : "unsupported", 1, Integer::sum);
        }
        return new Report(rows.size(), labeled, supported, rate(supported, labeled),
                buckets(byProduct), buckets(byAnswerable), confusion);
    }

    private static void bump(Map<String, int[]> counts, String key, boolean supported) {
        int[] value = counts.computeIfAbsent(key, ignored -> new int[2]);
        value[0]++;
        if (supported) {
            value[1]++;
        }
    }

    private static Map<String, Bucket> buckets(Map<String, int[]> counts) {
        Map<String, Bucket> out = new LinkedHashMap<>();
        counts.forEach((key, value) -> out.put(key,
                new Bucket(value[0], value[1], rate(value[1], value[0]))));
        return out;
    }

    private static double rate(int supported, int labeled) {
        return labeled == 0 ? 0.0 : (double) supported / labeled;
    }

    private static Boolean parseLabel(String raw, String source, int record, String id) {
        String value = raw.trim();
        if (value.isEmpty()) {
            return null;
        }
        return switch (value.toLowerCase(Locale.ROOT)) {
            case "1", "true", "yes" -> Boolean.TRUE;
            case "0", "false", "no" -> Boolean.FALSE;
            default -> throw new IllegalArgumentException(source + ": record " + record
                    + (id.isEmpty() ? "" : " (id=" + id + ")")
                    + ": unknown supported value '" + value + "'");
        };
    }

    private static String normalizeBucket(String raw) {
        String value = raw == null ? "" : raw.trim().toLowerCase(Locale.ROOT);
        return switch (value) {
            case "1", "true", "yes" -> "true";
            case "0", "false", "no" -> "false";
            case "" -> "unknown";
            default -> value;
        };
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

    static List<List<String>> splitRecords(String text, String source) {
        List<List<String>> records = new ArrayList<>();
        List<String> fields = new ArrayList<>();
        StringBuilder field = new StringBuilder();
        boolean quoted = false;
        int index = 0;
        while (index < text.length()) {
            char current = text.charAt(index);
            if (quoted) {
                if (current == '"') {
                    if (index + 1 < text.length() && text.charAt(index + 1) == '"') {
                        field.append('"');
                        index += 2;
                    } else {
                        quoted = false;
                        index++;
                    }
                } else {
                    field.append(current);
                    index++;
                }
            } else if (current == '"' && field.length() == 0) {
                quoted = true;
                index++;
            } else if (current == ',') {
                fields.add(field.toString());
                field.setLength(0);
                index++;
            } else if (current == '\n') {
                fields.add(field.toString());
                field.setLength(0);
                records.add(fields);
                fields = new ArrayList<>();
                index++;
            } else {
                field.append(current);
                index++;
            }
        }
        if (quoted) {
            throw new IllegalArgumentException(source + ": unterminated quoted field");
        }
        if (field.length() > 0 || !fields.isEmpty()) {
            fields.add(field.toString());
            records.add(fields);
        }
        return records;
    }

    private static String renderMarkdown(Report report, Path csv) {
        StringBuilder out = new StringBuilder("# pi support\n\n");
        out.append("- input: `").append(csv).append("`\n");
        out.append("- rows: ").append(report.rows()).append('\n');
        out.append("- labeled: ").append(report.labeled()).append('\n');
        out.append("- unlabeled (excluded): ").append(report.unlabeled()).append('\n');
        out.append("- supported: ").append(report.supported()).append('\n');
        out.append("- supported_rate: ").append(format(report.supportedRate())).append("\n\n");
        appendBucketTable(out, "top_product", report.byTopProduct());
        appendBucketTable(out, "answerable_mixed", report.byAnswerableMixed());
        out.append("## confusion (answerable_mixed \u00d7 supported)\n\n");
        out.append("| answerable_mixed | supported | unsupported |\n|---|---|---|\n");
        report.confusion().forEach((bucket, counts) -> out.append("| ").append(escape(bucket))
                .append(" | ").append(counts.getOrDefault("supported", 0))
                .append(" | ").append(counts.getOrDefault("unsupported", 0)).append(" |\n"));
        return out.toString();
    }

    private static void appendBucketTable(StringBuilder out, String title,
            Map<String, Bucket> buckets) {
        out.append("## by ").append(title).append("\n\n");
        if (buckets.isEmpty()) {
            out.append("_no labeled rows_\n\n");
            return;
        }
        out.append("| ").append(title).append(" | supported | labeled | supported_rate |\n");
        out.append("|---|---|---|---|\n");
        buckets.forEach((key, bucket) -> out.append("| ").append(escape(key)).append(" | ")
                .append(bucket.supported()).append(" | ").append(bucket.labeled()).append(" | ")
                .append(format(bucket.supportedRate())).append(" |\n"));
        out.append('\n');
    }

    private static String format(double value) {
        return String.format(Locale.ROOT, "%.3f", value);
    }

    private static String escape(String value) {
        return value.replace("|", "\\|").replace("\n", " ");
    }
}
