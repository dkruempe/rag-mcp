package io.github.dkruempe.kb.ingest.parse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.present.ChunkBodyRenderer;
import org.junit.jupiter.api.Test;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonProperty;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.dataformat.yaml.YAMLFactory;

/**
 * Opt-in labelled table regression measurement:
 *
 * <pre>{@code
 * mvn -B -ntp -Dtest=TableQualityMeasurementTest -Dkb.audit.table=true test
 * }</pre>
 *
 * The label file freezes 40 positive table pages and 9 known negative pages
 * (index/TOC, two-column prose, character rasters). Positives must be detected
 * as TABLE, render as HTML and keep the recorded minimum row/column counts.
 * Negatives must not render an HTML table. It writes a short report to
 * {@code target/table-audit/labels.md}.
 */
class TableQualityMeasurementTest {

    private static final Path CORPUS = Path.of("data", "ibm");
    private static final Path LABELS = Path.of("src", "test", "resources", "table-eval", "labels.yaml");
    private static final Path OUTPUT = Path.of("target", "table-audit", "labels.md");

    @Test
    void measuresLabelledTablePages() throws IOException {
        assumeTrue(Boolean.getBoolean("kb.audit.table")
                        || "true".equals(System.getProperty("kb.audit.table")),
                "enable with -Dkb.audit.table=true");
        assumeTrue(Files.isDirectory(CORPUS), "IBM PDF corpus not available: " + CORPUS);
        assumeTrue(Files.isRegularFile(LABELS), "table label file missing: " + LABELS);

        ObjectMapper mapper = new ObjectMapper(new YAMLFactory());
        LabelSet labels = mapper.readValue(LABELS.toFile(), LabelSet.class);
        PdfLayoutExtractor extractor = new PdfLayoutExtractor();
        Map<String, List<PdfBlock>> cache = new HashMap<>();
        List<String> failures = new ArrayList<>();
        int positives = 0;
        int positivesOk = 0;
        int negatives = 0;
        int falsePositives = 0;

        for (Case label : labels.cases()) {
            List<PdfBlock> blocks = cache.computeIfAbsent(label.file(),
                    file -> extract(extractor, file));
            List<PdfBlock> tables = blocks.stream()
                    .filter(block -> block.kind() == PdfBlockKind.TABLE)
                    .filter(block -> block.pageFrom() <= label.page()
                            && block.pageTo() >= label.page())
                    .toList();
            if ("positive".equals(label.kind())) {
                positives++;
                boolean ok = tables.stream().anyMatch(table -> matches(table, label));
                if (ok) {
                    positivesOk++;
                } else {
                    failures.add(label.id() + " [" + label.file() + " p" + label.page()
                            + "]: no TABLE meets rows>=" + label.minRows()
                            + ", columns>=" + label.minColumns()
                            + ", html=" + label.expectHtml()
                            + "; found=" + tables.size());
                }
            } else {
                negatives++;
                boolean html = tables.stream().anyMatch(table ->
                        ChunkBodyRenderer.render(table.text(), ChunkKind.TABLE)
                                .contains("class=\"data-table\""));
                if (html) {
                    falsePositives++;
                    failures.add(label.id() + " [" + label.file() + " p" + label.page()
                            + "]: negative page rendered an HTML table");
                }
            }
        }

        Files.createDirectories(OUTPUT.getParent());
        String report = "# Labelled table measurement\n\n"
                + "| Metric | Value |\n|---|---:|\n"
                + "| Positive cases | " + positives + " |\n"
                + "| Positive detected/rendered | " + positivesOk + " |\n"
                + "| Positive recall | " + ratio(positivesOk, positives) + " |\n"
                + "| Negative cases | " + negatives + " |\n"
                + "| Negative false positives | " + falsePositives + " |\n"
                + "| Failures | " + failures.size() + " |\n\n"
                + (failures.isEmpty() ? "All labelled cases passed.\n"
                        : "## Failures\n\n- " + String.join("\n- ", failures) + "\n");
        Files.writeString(OUTPUT, report, StandardCharsets.UTF_8);

        assertThat(failures)
                .as("labelled table failures; see " + OUTPUT.toAbsolutePath())
                .isEmpty();
    }

    private static List<PdfBlock> extract(PdfLayoutExtractor extractor, String file) {
        try {
            return extractor.extractBlocks(Files.readAllBytes(CORPUS.resolve(file)));
        } catch (IOException e) {
            throw new IllegalStateException("Cannot extract " + file, e);
        }
    }

    private static boolean matches(PdfBlock table, Case label) {
        String html = ChunkBodyRenderer.render(table.text(), ChunkKind.TABLE);
        boolean htmlTable = html.contains("class=\"data-table\"");
        if (label.expectHtml() != null && label.expectHtml() != htmlTable) {
            return false;
        }
        if (label.minRows() != null && nonBlankLines(table.text()) < label.minRows()) {
            return false;
        }
        return label.minColumns() == null || columns(table.text()) >= label.minColumns();
    }

    private static int nonBlankLines(String text) {
        return (int) text.lines().filter(line -> !line.isBlank()).count();
    }

    private static int columns(String text) {
        int max = 0;
        for (String line : text.lines().toList()) {
            String value = line.strip();
            if (!value.startsWith("|") || !value.endsWith("|")) {
                continue;
            }
            int count = 0;
            String body = value.substring(1, value.length() - 1);
            for (String cell : body.split("\\|", -1)) {
                if (!cell.isBlank()) {
                    count++;
                }
            }
            max = Math.max(max, count);
        }
        return max;
    }

    private static String ratio(int numerator, int denominator) {
        return denominator == 0 ? "n/a"
                : String.format(java.util.Locale.ROOT, "%.2f", numerator / (double) denominator);
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record LabelSet(int version, List<Case> cases) {
        private LabelSet {
            cases = cases == null ? List.of() : List.copyOf(cases);
        }
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record Case(String id, String file, int page, String kind,
            @JsonProperty("min_rows") Integer minRows,
            @JsonProperty("min_columns") Integer minColumns,
            @JsonProperty("expect_html") Boolean expectHtml) {
    }
}
