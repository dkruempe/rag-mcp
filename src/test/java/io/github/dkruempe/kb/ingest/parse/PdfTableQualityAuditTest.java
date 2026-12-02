package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.present.ChunkBodyRenderer;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Opt-in diagnostic audit of PDF table extraction and rendering. Run with:
 *
 * <pre>{@code
 * mvn -B -ntp -Dtest=PdfTableQualityAuditTest -Dkb.audit.table=true test
 * }</pre>
 *
 * <p>The normal suite skips this test because it extracts every page of the
 * real IBM manuals. The audit does not assert table quality: it records what
 * the current pipeline produces, then a human decides which defects to fix.
 * Output:</p>
 *
 * <ul>
 *   <li>{@code target/table-audit/report.tsv} - one line per TABLE block</li>
 *   <li>{@code target/table-audit/summary.md} - aggregates and examples</li>
 * </ul>
 *
 * <p>Optional page cap: {@code -Dkb.audit.table.maxpages=40}. Without it every
 * page of every PDF under {@code data/ibm} is read. The corpus root can be
 * moved with {@code -Dkb.audit.data-dir}; with the audit flag set a missing
 * root fails instead of skipping.</p>
 */
class PdfTableQualityAuditTest {

    private static final Path OUTPUT = Path.of("target", "table-audit");

    /** Same separator as {@link PdfLayoutExtractor} and {@code ChunkBodyRenderer}. */
    private static final Pattern CELL_SEPARATOR = Pattern.compile("\\s{2,}");

    /** A right cell that reads like a numeric value or a short label. */
    private static final Pattern NUMERIC_RIGHT = Pattern.compile("[-+\\u2212]?\\d[\\d.,%/()xX:]*");

    private static final int MAX_RENDERER_COLUMNS = 64;

    @Test
    void surveysPdfTables() throws IOException {
        assumeTrue(Boolean.getBoolean("kb.audit.table")
                || "true".equals(System.getProperty("kb.audit.table")),
                "enable with -Dkb.audit.table=true");
        Path corpus = dataRoot();
        assertThat(Files.isDirectory(corpus))
                .as("IBM PDF corpus not available: %s (set -Dkb.audit.data-dir)", corpus)
                .isTrue();

        List<Path> pdfs;
        try (Stream<Path> stream = Files.walk(corpus)) {
            pdfs = stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .toLowerCase(Locale.ROOT).endsWith(".pdf"))
                    .sorted()
                    .toList();
        }
        assertThat(pdfs).as("no PDFs under %s", corpus).isNotEmpty();

        int maxPages = Integer.getInteger("kb.audit.table.maxpages", 0);
        PdfLayoutExtractor extractor = new PdfLayoutExtractor();

        List<TableExample> tables = new ArrayList<>();
        List<MissedRun> missed = new ArrayList<>();
        List<MissedRun> indexLike = new ArrayList<>();
        Map<String, Integer> flagCounts = new LinkedHashMap<>();
        List<FileStats> fileStats = new ArrayList<>();
        List<String> errors = new ArrayList<>();
        long totalPages = 0;

        for (int index = 0; index < pdfs.size(); index++) {
            Path pdf = pdfs.get(index);
            String file = corpus.relativize(pdf).toString().replace('\\', '/');
            int tablesBefore = tables.size();
            int missedBefore = missed.size();
            int indexBefore = indexLike.size();
            int pagesRead = 0;
            try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
                int pageCount = document.getNumberOfPages();
                List<PdfPage> pages = maxPages > 0 && maxPages < pageCount
                        ? extractor.extract(document, 1, maxPages)
                        : extractor.extract(document);
                pagesRead = pages.size();
                List<PdfBlock> blocks = extractor.classify(pages);

                Set<String> nonProseLines = new HashSet<>();
                for (PdfBlock block : blocks) {
                    if (block.kind() == PdfBlockKind.PROSE
                            || block.kind() == PdfBlockKind.CATALOG_ENTRY) {
                        continue;
                    }
                    for (String line : block.text().split("\n")) {
                        String normalized = TextNormalizer.normalizeProse(line);
                        if (!normalized.isEmpty()) {
                            nonProseLines.add(normalized);
                        }
                        // Markdown tables no longer preserve the original
                        // wide gaps; join their cells with one space so the
                        // raw PDF line is still recognized as covered.
                        List<String> cells = cells(line);
                        if (cells.isEmpty()) {
                            continue;
                        }
                        String joined = TextNormalizer.normalizeProse(
                                String.join(" ", cells));
                        if (!joined.isEmpty()) {
                            nonProseLines.add(joined);
                        }
                    }
                }

                for (PdfBlock block : blocks) {
                    if (block.kind() != PdfBlockKind.TABLE) {
                        continue;
                    }
                    TableExample example = tableExample(file, block);
                    tables.add(example);
                    for (String flag : example.flags()) {
                        flagCounts.merge(flag, 1, Integer::sum);
                    }
                }
                MissedScan scan = missedTwoColumnRuns(file, pages, nonProseLines);
                missed.addAll(scan.tables());
                indexLike.addAll(scan.excluded());
            } catch (Exception e) {                errors.add(file + ": " + e.getClass().getSimpleName() + ": " + e.getMessage());
            }

            int fileTables = tables.size() - tablesBefore;
            int fileHtml = (int) tables.subList(tablesBefore, tables.size()).stream()
                    .filter(TableExample::htmlTable).count();
            int fileMissed = missed.size() - missedBefore;
            int fileIndexLike = indexLike.size() - indexBefore;
            totalPages += pagesRead;
            fileStats.add(new FileStats(file, pagesRead, fileTables, fileHtml,
                    fileTables - fileHtml, fileMissed, fileIndexLike));
            System.out.println("TABLE-AUDIT " + (index + 1) + "/" + pdfs.size()
                    + " " + file + " pages=" + pagesRead
                    + " tables=" + fileTables + " html=" + fileHtml
                    + " missed2col=" + fileMissed
                    + " indexLike=" + fileIndexLike);
        }

        Files.createDirectories(OUTPUT);
        Path tsv = OUTPUT.resolve("report.tsv");
        Path summary = OUTPUT.resolve("summary.md");
        Files.writeString(tsv, reportTsv(tables), StandardCharsets.UTF_8);
        Files.writeString(summary, summaryMarkdown(pdfs.size(), totalPages, tables, missed,
                indexLike, flagCounts, fileStats, errors), StandardCharsets.UTF_8);

        System.out.println("TABLE-AUDIT documents=" + pdfs.size()
                + " pages=" + totalPages
                + " tables=" + tables.size()
                + " fallback=" + tables.stream().filter(t -> !t.htmlTable()).count()
                + " missed2col=" + missed.size()
                + " indexLike=" + indexLike.size()
                + " errors=" + errors.size());
        System.out.println("TABLE-AUDIT wrote " + tsv.toAbsolutePath());
        System.out.println("TABLE-AUDIT wrote " + summary.toAbsolutePath());

        assertThat(Files.size(tsv)).isPositive();
        assertThat(Files.size(summary)).isPositive();
    }

    // ------------------------------------------------------------------
    // TABLE block analysis
    // ------------------------------------------------------------------

    private static TableExample tableExample(String file, PdfBlock block) {
        List<List<String>> rows = new ArrayList<>();
        for (String line : block.text().split("\n")) {
            if (line.isBlank()) {
                continue;
            }
            List<String> cells = cells(line);
            if (cells.isEmpty() || cells.stream().allMatch(String::isBlank)
                    || cells.stream().allMatch(cell -> cell.matches("-{3,}"))) {
                continue;
            }
            rows.add(cells);
        }

        List<Integer> cellCounts = rows.stream().map(List::size).toList();
        Mode mode = mode(rows);
        boolean html = ChunkBodyRenderer.render(block.text(), ChunkKind.TABLE)
                .contains("class=\"data-table\"");
        boolean firstRowHasLetters = !rows.isEmpty()
                && rows.get(0).stream().anyMatch(cell -> cell.chars()
                        .anyMatch(Character::isLetter));
        boolean noHeader = rows.isEmpty()
                || !looksLikeHeader(rows.get(0))
                || !firstRowHasLetters;
        boolean uneven = cellCounts.stream().distinct().count() > 1;
        boolean emptyCellShift = cellCounts.stream().anyMatch(count -> count < mode.cells());
        boolean wrapped = rows.stream().anyMatch(row -> row.size() == 1)
                || rows.stream().anyMatch(row -> row.size() < mode.cells()
                        && trailingFragment(row));
        boolean veryWide = rows.stream().flatMap(List::stream)
                .anyMatch(cell -> cell.length() > 120);
        boolean manyColumns = cellCounts.stream().anyMatch(count -> count > 8);
        boolean shortTable = rows.size() <= 2;

        List<String> flags = new ArrayList<>();
        if (!html) {
            flags.add("FALLBACK_PRE");
        }
        if (uneven) {
            flags.add("UNEVEN_ROWS");
        }
        if (emptyCellShift) {
            flags.add("EMPTY_CELL_SHIFT");
        }
        if (noHeader) {
            flags.add("NO_HEADER");
        }
        if (wrapped) {
            flags.add("WRAPPED_ROW");
        }
        if (veryWide) {
            flags.add("VERY_WIDE");
        }
        if (manyColumns) {
            flags.add("MANY_COLUMNS");
        }
        if (shortTable) {
            flags.add("SINGLE_PAGE_SHORT");
        }

        return new TableExample(file, block.pageFrom(), block.pageTo(), rows.size(),
                mode.cells(), mode.count(), html, List.copyOf(flags),
                List.copyOf(cellCounts), excerpt(rows, 3));
    }

    private static boolean trailingFragment(List<String> row) {
        String text = String.join(" ", row).strip();
        if (text.isEmpty()) {
            return false;
        }
        char first = text.charAt(0);
        char last = text.charAt(text.length() - 1);
        return Character.isLowerCase(first) || last == ',' || last == '-'
                || last == '(' || last == '/';
    }

    private static Mode mode(List<List<String>> rows) {
        Map<Integer, Integer> frequencies = new HashMap<>();
        for (List<String> row : rows) {
            frequencies.merge(row.size(), 1, Integer::sum);
        }
        int mode = 0;
        int best = 0;
        // Mirrors ChunkBodyRenderer.pdfTable: highest frequency wins, ties keep
        // the first entry reached by HashMap iteration.
        for (Map.Entry<Integer, Integer> entry : frequencies.entrySet()) {
            if (entry.getValue() > best) {
                best = entry.getValue();
                mode = entry.getKey();
            }
        }
        return new Mode(mode, best);
    }

    private static Path dataRoot() {
        String configured = System.getProperty("kb.audit.data-dir");
        return Path.of(configured == null || configured.isBlank()
                ? "data/ibm"
                : configured.strip());
    }

    private static boolean looksLikeHeader(List<String> row) {
        if (row.isEmpty()) {
            return false;
        }
        String first = row.get(0).strip();
        if (first.isEmpty() || Character.isDigit(first.charAt(0))) {
            return false;
        }
        return first.chars().anyMatch(Character::isLetter);
    }

    private static List<String> cells(String line) {
        String value = line.strip();
        if (value.isEmpty()) {
            return List.of();
        }
        if (value.length() >= 2 && value.startsWith("|") && value.endsWith("|")) {
            List<String> cells = new ArrayList<>();
            StringBuilder cell = new StringBuilder();
            String body = value.substring(1, value.length() - 1);
            for (int i = 0; i < body.length(); i++) {
                char c = body.charAt(i);
                if (c == '\\' && i + 1 < body.length() && body.charAt(i + 1) == '|') {
                    cell.append('|');
                    i++;
                } else if (c == '|') {
                    cells.add(cell.toString().strip());
                    cell.setLength(0);
                } else {
                    cell.append(c);
                }
            }
            cells.add(cell.toString().strip());
            return cells;
        }
        return Arrays.stream(CELL_SEPARATOR.split(value))
                .map(String::strip)
                .filter(cell -> !cell.isEmpty())
                .toList();
    }

    // ------------------------------------------------------------------
    // Missed two-column tables
    // ------------------------------------------------------------------

    /**
     * Finds runs of lines that were not classified as TABLE but still look like
     * two-column tables. {@code PdfLayoutExtractor.isTableRow} requires three
     * cells, so two-cell tables fall through to prose or catalogue-entry blocks.
     * The run must be at least four lines and 80% of them must split into
     * exactly two cells, with at least one numeric/short right-hand value.
     */
    private static MissedScan missedTwoColumnRuns(String file, List<PdfPage> pages,
            Set<String> nonProseLines) {
        List<MissedRun> tables = new ArrayList<>();
        List<MissedRun> excluded = new ArrayList<>();
        for (PdfPage page : pages) {
            List<PdfLine> lines = page.lines();
            int index = 0;
            while (index < lines.size()) {
                if (!isMissedCandidate(lines.get(index), nonProseLines)) {
                    index++;
                    continue;
                }
                int start = index;
                List<List<String>> run = new ArrayList<>();
                while (index < lines.size()) {
                    PdfLine line = lines.get(index);
                    if (line.text().isBlank() || !isMissedCandidate(line, nonProseLines)) {
                        break;
                    }
                    List<String> cells = cells(line.text());
                    if (cells.size() > 2) {
                        break;
                    }
                    run.add(cells);
                    index++;
                }
                if (isMissedTwoColumnRun(run)) {
                    MissedRun example = new MissedRun(file, page.page(), run.size(),
                            twoCellShare(run), excerpt(run, 3));
                    if (isIndexOrTocRun(run)) {
                        excluded.add(example);
                    } else {
                        tables.add(example);
                    }
                }
                if (index == start) {
                    index++;
                }
            }
        }
        return new MissedScan(tables, excluded);
    }

    private static boolean isMissedCandidate(PdfLine line, Set<String> nonProseLines) {
        if (line == null || line.text().isBlank() || PdfLayoutExtractor.isTableRow(line)) {
            return false;
        }
        String normalized = TextNormalizer.normalizeProse(line.text());
        return !normalized.isEmpty() && !nonProseLines.contains(normalized);
    }

    private static boolean isMissedTwoColumnRun(List<List<String>> run) {
        if (run.size() < 4 || twoCellShare(run) < 0.8) {
            return false;
        }
        long exact = run.stream().filter(row -> row.size() == 2).count();
        if (exact < 3) {
            return false;
        }
        return run.stream()
                .filter(row -> row.size() == 2)
                .anyMatch(row -> numericOrShort(row.get(1)));
    }

    /**
     * Index and table-of-contents pages also split into two columns with short
     * right-hand page references. They are not table defects, so they are
     * counted separately instead of inflating the missed-table count.
     */
    private static boolean isIndexOrTocRun(List<List<String>> run) {
        List<List<String>> twoCell = run.stream().filter(row -> row.size() == 2).toList();
        if (twoCell.isEmpty()) {
            return false;
        }
        long dotted = twoCell.stream().filter(row -> row.get(0).contains("..")).count();
        if (dotted * 2 >= twoCell.size()) {
            return true;
        }
        // Index entries put a page reference at the end of a column, for example
        // "chaining 260 | exception handling 505" or "DFHMAPS, ... 716 | ...
        // 711". Require natural-language words in both cells so a two-column
        // table of numeric values is not mistaken for an index.
        long pageRefs = twoCell.stream()
                .filter(row -> pageRef(row.get(0)) || pageRef(row.get(1)))
                .count();
        if (pageRefs * 5 >= twoCell.size() * 2) {
            return true;
        }
        long continued = twoCell.stream()
                .filter(row -> row.get(0).toLowerCase(Locale.ROOT).contains("continued")
                        || row.get(1).toLowerCase(Locale.ROOT).contains("continued"))
                .count();
        return continued * 5 >= twoCell.size();
    }

    private static boolean pageRef(String value) {
        return value.strip().matches(".*\\b\\d{1,5}(?:\\s*[,;]\\s*\\d{1,5})*\\s*$");
    }

    private static boolean hasWord(String value) {
        return Pattern.compile("[a-z]{3,}").matcher(value).find();
    }

    private static double twoCellShare(List<List<String>> run) {
        if (run.isEmpty()) {
            return 0;
        }
        long exact = run.stream().filter(row -> row.size() == 2).count();
        return (double) exact / run.size();
    }

    private static boolean numericOrShort(String value) {
        String text = value.strip();
        if (text.isEmpty()) {
            return false;
        }
        if (NUMERIC_RIGHT.matcher(text).matches()) {
            return true;
        }
        return text.length() <= 12 && text.chars().anyMatch(Character::isLetterOrDigit)
                && !text.endsWith(".") && !text.endsWith(";") && !text.endsWith(":");
    }

    // ------------------------------------------------------------------
    // Reports
    // ------------------------------------------------------------------

    private static String reportTsv(List<TableExample> tables) {
        StringBuilder out = new StringBuilder();
        out.append("FILE\tPAGE_FROM\tPAGE_TO\tROWS\tMODE_CELLS\tMODE_SHARE\t")
                .append("HTML_TABLE\tFLAGS\tCELL_COUNTS\tEXCERPT\n");
        for (TableExample table : tables) {
            out.append(field(table.file())).append('\t')
                    .append(table.pageFrom()).append('\t')
                    .append(table.pageTo()).append('\t')
                    .append(table.rows()).append('\t')
                    .append(table.modeCells()).append('\t')
                    .append(String.format(Locale.ROOT, "%.2f", table.share())).append('\t')
                    .append(table.htmlTable() ? "yes" : "no").append('\t')
                    .append(field(String.join(",", table.flags()))).append('\t')
                    .append(field(table.cellCounts().stream()
                            .map(String::valueOf).reduce((a, b) -> a + "," + b).orElse("")))
                    .append('\t')
                    .append(field(table.excerpt()))
                    .append('\n');
        }
        return out.toString();
    }

    private static String summaryMarkdown(int documents, long pages, List<TableExample> tables,
            List<MissedRun> missed, List<MissedRun> indexLike,
            Map<String, Integer> flagCounts, List<FileStats> fileStats,
            List<String> errors) {
        long html = tables.stream().filter(TableExample::htmlTable).count();
        long fallback = tables.size() - html;
        StringBuilder out = new StringBuilder();
        out.append("# PDF table quality audit\n\n");
        out.append("| Metric | Value |\n|---|---:|\n");
        out.append("| Documents | ").append(documents).append(" |\n");
        out.append("| Pages extracted | ").append(pages).append(" |\n");
        out.append("| TABLE blocks | ").append(tables.size()).append(" |\n");
        out.append("| Rendered as HTML table | ").append(html).append(" |\n");
        out.append("| Rendered as `<pre>` fallback | ").append(fallback).append(" |\n");
        out.append("| Missed two-column runs | ").append(missed.size()).append(" |\n");
        out.append("| Index/TOC-like two-column runs (excluded) | ")
                .append(indexLike.size()).append(" |\n");
        if (!errors.isEmpty()) {
            out.append("| Extraction errors | ").append(errors.size()).append(" |\n");
        }
        out.append('\n');

        out.append("## Per file\n\n");
        out.append("| File | Pages | Tables | HTML | Fallback | Missed 2-col | Index/TOC |\n");
        out.append("|---|---:|---:|---:|---:|---:|---:|\n");
        for (FileStats stats : fileStats) {
            out.append("| ").append(md(stats.file())).append(" | ")
                    .append(stats.pages()).append(" | ")
                    .append(stats.tables()).append(" | ")
                    .append(stats.html()).append(" | ")
                    .append(stats.fallback()).append(" | ")
                    .append(stats.missed()).append(" | ")
                    .append(stats.indexLike()).append(" |\n");
        }
        out.append('\n');

        out.append("## Flags\n\n");
        out.append("| Flag | Count | Meaning |\n|---|---:|---|\n");
        Map<String, String> meanings = new LinkedHashMap<>();
        meanings.put("FALLBACK_PRE", "renderer would emit `<pre>`, not `<table>`");
        meanings.put("UNEVEN_ROWS", "row cell counts differ");
        meanings.put("EMPTY_CELL_SHIFT", "row has fewer cells than the dominant count");
        meanings.put("NO_HEADER", "first row is numeric or has no letters");
        meanings.put("WRAPPED_ROW", "one-cell row or trailing continuation fragment");
        meanings.put("VERY_WIDE", "cell longer than 120 characters");
        meanings.put("MANY_COLUMNS", "more than 8 cells in a row");
        meanings.put("SINGLE_PAGE_SHORT", "only 1-2 rows");
        for (Map.Entry<String, String> entry : meanings.entrySet()) {
            out.append("| ").append(entry.getKey()).append(" | ")
                    .append(flagCounts.getOrDefault(entry.getKey(), 0)).append(" | ")
                    .append(entry.getValue()).append(" |\n");
        }
        out.append('\n');

        out.append("## Most informative TABLE examples\n\n");
        out.append("| File | Page | Rows | Flags | Excerpt |\n");
        out.append("|---|---:|---:|---|---|\n");
        List<TableExample> ranked = tables.stream()
                .sorted(Comparator
                        .comparingInt(PdfTableQualityAuditTest::informativeness).reversed()
                        .thenComparing(TableExample::file)
                        .thenComparingInt(TableExample::pageFrom))
                .limit(30)
                .toList();
        for (TableExample table : ranked) {
            out.append("| ").append(md(table.file())).append(" | ")
                    .append(pageRange(table.pageFrom(), table.pageTo())).append(" | ")
                    .append(table.rows()).append(" | ")
                    .append(md(String.join(", ", table.flags()))).append(" | ")
                    .append(md(table.excerpt())).append(" |\n");
        }
        out.append('\n');

        out.append("## Missed two-column runs\n\n");
        out.append("| File | Page | Lines | 2-cell share | Excerpt |\n");
        out.append("|---|---:|---:|---:|---|\n");
        missed.stream()
                .sorted(Comparator.comparingDouble(MissedRun::twoCellShare).reversed()
                        .thenComparing(MissedRun::file)
                        .thenComparingInt(MissedRun::page))
                .limit(20)
                .forEach(run -> out.append("| ").append(md(run.file())).append(" | ")
                        .append(run.page()).append(" | ")
                        .append(run.lines()).append(" | ")
                        .append(String.format(Locale.ROOT, "%.2f", run.twoCellShare()))
                        .append(" | ")
                        .append(md(run.excerpt())).append(" |\n"));
        out.append('\n');

        out.append("### Excluded index/TOC-like runs (top 10)\n\n");
        out.append("These split into two aligned cells but are index or table-of-contents pages, not tables.\n\n");
        out.append("| File | Page | Lines | 2-cell share | Excerpt |\n");
        out.append("|---|---:|---:|---:|---|\n");
        indexLike.stream()
                .sorted(Comparator.comparingDouble(MissedRun::twoCellShare).reversed()
                        .thenComparing(MissedRun::file)
                        .thenComparingInt(MissedRun::page))
                .limit(10)
                .forEach(run -> out.append("| ").append(md(run.file())).append(" | ")
                        .append(run.page()).append(" | ")
                        .append(run.lines()).append(" | ")
                        .append(String.format(Locale.ROOT, "%.2f", run.twoCellShare()))
                        .append(" | ")
                        .append(md(run.excerpt())).append(" |\n"));
        out.append('\n');

        if (!errors.isEmpty()) {
            out.append("## Extraction errors\n\n");
            for (String error : errors) {
                out.append("- ").append(error).append('\n');
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static int informativeness(TableExample table) {
        int score = table.flags().size() * 100;
        if (table.flags().contains("FALLBACK_PRE")) {
            score += 60;
        }
        if (table.flags().contains("NO_HEADER")) {
            score += 20;
        }
        score += Math.min(table.rows(), 25);
        return score;
    }

    private static String pageRange(int from, int to) {
        return from == to ? String.valueOf(from) : from + "-" + to;
    }

    private static String excerpt(List<List<String>> rows, int maxRows) {
        return rows.stream()
                .limit(maxRows)
                .map(row -> row.stream()
                        .map(cell -> truncate(cell, 50))
                        .reduce((a, b) -> a + " | " + b).orElse(""))
                .reduce((a, b) -> a + " || " + b).orElse("");
    }

    private static String truncate(String value, int max) {
        String text = value.strip();
        if (text.length() <= max) {
            return text;
        }
        return text.substring(0, Math.max(0, max - 3)) + "...";
    }

    /** Tab/newline safe for a TSV field. */
    private static String field(String value) {
        if (value == null) {
            return "";
        }
        return value.replace('\t', ' ')
                .replace('\r', ' ')
                .replace('\n', ' ')
                .replaceAll(" {2,}", " ")
                .strip();
    }

    private static String md(String value) {
        return field(value).replace("|", "\\|");
    }

    private record Mode(int cells, int count) {
    }

    private record TableExample(
            String file,
            int pageFrom,
            int pageTo,
            int rows,
            int modeCells,
            int modeCount,
            boolean htmlTable,
            List<String> flags,
            List<Integer> cellCounts,
            String excerpt) {

        double share() {
            return rows == 0 ? 0 : (double) modeCount / rows;
        }
    }

    private record MissedRun(String file, int page, int lines, double twoCellShare,
            String excerpt) {
    }

    private record MissedScan(List<MissedRun> tables, List<MissedRun> excluded) {
    }

    private record FileStats(String file, int pages, int tables, int html, int fallback,
            int missed, int indexLike) {
    }
}
