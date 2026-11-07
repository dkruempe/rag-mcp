package org.example.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.BufferedWriter;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in audit of the side-column reading order over the real IBM PDFs.
 *
 * <pre>{@code
 * # 1. Dump every extracted line BEFORE changing the parser:
 * mvn -B -ntp -Dtest=PdfSideColumnAuditTest -Dkb.audit.pdf=true \
 *   -Dkb.audit.data-dir=/home/dominik/rag-mcp/data/ibm \
 *   -Dkb.audit.side.dump=target/table-audit/side-column-before.tsv test
 *
 * # 2. After the parser change, compare against that dump:
 * mvn -B -ntp -Dtest=PdfSideColumnAuditTest -Dkb.audit.pdf=true \
 *   -Dkb.audit.data-dir=/home/dominik/rag-mcp/data/ibm \
 *   -Dkb.audit.side.baseline=target/table-audit/side-column-before.tsv test
 * }</pre>
 *
 * <p>The normal suite skips it. It needs the manual corpus; the data root is
 * {@value #DEFAULT_DATA_DIR} unless {@code -Dkb.audit.data-dir} points
 * elsewhere. With the flag set a missing root, PDF or baseline fails instead
 * of skipping.</p>
 *
 * <p>Dump format is a stable TSV: {@code pdf<TAB>page<TAB>normalized line}.
 * The audit compares the normalized line list of every page, so a changed
 * reading order or a re-split line is visible. Pages 236 and 268 of
 * {@code zos_basics.pdf} are the known negative set: their primary gutter must
 * stay untouched.</p>
 */
@EnabledIfSystemProperty(named = "kb.audit.pdf", matches = "true")
class PdfSideColumnAuditTest {

    private static final String DEFAULT_DATA_DIR = "data/ibm";

    /** Doc 111: the DISP page with the narrow left sidebar. */
    private static final String SIDE_COLUMN_PDF = "zos/zos_basics.pdf";

    private static final int SIDE_COLUMN_PAGE = 271;

    /** Same PDF, two pages whose primary gutter must not change. */
    private static final int[] NEGATIVE_PAGES = {236, 268};

    /** Fused strings the old row-wise reading produced on page 271. */
    private static final List<String> FUSED_STRINGS = List.of(
            "Job step: The normal end parameter",
            "(the The JCL");

    private final PdfLayoutExtractor extractor = new PdfLayoutExtractor();

    @Test
    void auditsSideColumnReadingOrder() throws IOException {
        Path root = dataRoot();
        assertThat(Files.isDirectory(root))
                .as("PDF corpus root does not exist: %s (set -Dkb.audit.data-dir)", root)
                .isTrue();

        Path dump = propertyPath("kb.audit.side.dump");
        if (dump != null) {
            writeDump(root, dump);
            return;
        }

        Path baseline = propertyPath("kb.audit.side.baseline");
        if (baseline != null) {
            compareAgainstBaseline(root, baseline);
            return;
        }

        assertPage271(extractPage(root, SIDE_COLUMN_PDF, SIDE_COLUMN_PAGE).lines().stream()
                .map(PdfLine::text)
                .map(PdfSideColumnAuditTest::normalizeLine)
                .toList());
        assertNegativePages(root);
    }

    // ------------------------------------------------------------------
    // Dump
    // ------------------------------------------------------------------

    private void writeDump(Path root, Path dump) throws IOException {
        Path parent = dump.toAbsolutePath().getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        List<Path> pdfs = pdfs(root);
        long pages = 0;
        long lines = 0;
        try (BufferedWriter writer = Files.newBufferedWriter(dump, StandardCharsets.UTF_8)) {
            for (Path pdf : pdfs) {
                String file = relative(root, pdf);
                try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
                    for (PdfPage page : extractor.extract(document)) {
                        pages++;
                        for (PdfLine line : page.lines()) {
                            writer.write(file);
                            writer.write('\t');
                            writer.write(Integer.toString(page.page()));
                            writer.write('\t');
                            writer.write(normalizeLine(line.text()));
                            writer.write('\n');
                            lines++;
                        }
                    }
                }
            }
        }
        System.out.println("SIDE-COLUMN-AUDIT wrote " + dump.toAbsolutePath()
                + " pdfs=" + pdfs.size() + " pages=" + pages + " lines=" + lines);
    }

    // ------------------------------------------------------------------
    // Compare
    // ------------------------------------------------------------------

    private void compareAgainstBaseline(Path root, Path baseline) throws IOException {
        assertThat(Files.isRegularFile(baseline))
                .as("pre-fix baseline dump does not exist: %s", baseline)
                .isTrue();
        Map<PageKey, List<String>> before = readBaseline(baseline);
        assertThat(before).as("baseline dump is empty: %s", baseline).isNotEmpty();

        Map<PageKey, List<String>> after = readCorpus(root);

        Set<PageKey> allPages = new LinkedHashSet<>(before.keySet());
        allPages.addAll(after.keySet());
        List<PageKey> changed = new ArrayList<>();
        for (PageKey key : sorted(allPages)) {
            List<String> oldLines = before.getOrDefault(key, List.of());
            List<String> newLines = after.getOrDefault(key, List.of());
            if (!oldLines.equals(newLines)) {
                changed.add(key);
            }
        }

        System.out.println("SIDE-COLUMN-AUDIT compared " + allPages.size()
                + " pages, changed=" + changed.size());
        for (PageKey key : changed) {
            int oldCount = before.getOrDefault(key, List.of()).size();
            int newCount = after.getOrDefault(key, List.of()).size();
            System.out.println("SIDE-COLUMN-AUDIT CHANGED " + key.pdf()
                    + " page " + key.page()
                    + " lines " + oldCount + " -> " + newCount);
        }

        // The detector must fire somewhere, but a runaway split would touch a
        // large share of the corpus. 10 % is a loose ceiling, not a target.
        assertThat(changed)
                .as("side-column detector changed no page at all")
                .isNotEmpty();
        long ceiling = Math.max(1L, allPages.size() / 10L);
        assertThat((long) changed.size())
                .as("side-column detector changed %d of %d pages (ceiling %d)",
                        changed.size(), allPages.size(), ceiling)
                .isLessThanOrEqualTo(ceiling);
        // Pin the reviewed corpus result so one new page cannot hide behind a
        // different page leaving the changed set.
        assertThat(changed)
                .as("reviewed side-column change set changed size")
                .hasSize(55);

        PageKey sideColumn = new PageKey(SIDE_COLUMN_PDF, SIDE_COLUMN_PAGE);
        assertThat(changed)
                .as("%s page %d must be re-read", SIDE_COLUMN_PDF, SIDE_COLUMN_PAGE)
                .contains(sideColumn);
        List<String> sideColumnLines = after.get(sideColumn);
        assertThat(sideColumnLines).isNotNull();
        assertPage271(sideColumnLines);

        for (int page : NEGATIVE_PAGES) {
            PageKey key = new PageKey(SIDE_COLUMN_PDF, page);
            assertThat(before).as("baseline lacks %s page %d", SIDE_COLUMN_PDF, page)
                    .containsKey(key);
            assertThat(after.get(key))
                    .as("%s page %d is a known negative case and must stay identical",
                            SIDE_COLUMN_PDF, page)
                    .isEqualTo(before.get(key));
        }
        assertNegativePages(root);
    }

    private Map<PageKey, List<String>> readBaseline(Path baseline) throws IOException {
        Map<PageKey, List<String>> pages = new LinkedHashMap<>();
        for (String line : Files.readAllLines(baseline, StandardCharsets.UTF_8)) {
            if (line.isEmpty()) {
                continue;
            }
            String[] fields = line.split("\t", 3);
            assertThat(fields)
                    .as("malformed baseline line: %s", line)
                    .hasSize(3);
            PageKey key = new PageKey(fields[0], Integer.parseInt(fields[1]));
            pages.computeIfAbsent(key, ignored -> new ArrayList<>()).add(fields[2]);
        }
        return pages;
    }

    private Map<PageKey, List<String>> readCorpus(Path root) throws IOException {
        Map<PageKey, List<String>> pages = new LinkedHashMap<>();
        for (Path pdf : pdfs(root)) {
            String file = relative(root, pdf);
            try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
                for (PdfPage page : extractor.extract(document)) {
                    PageKey key = new PageKey(file, page.page());
                    List<String> lines = new ArrayList<>(page.lines().size());
                    for (PdfLine line : page.lines()) {
                        lines.add(normalizeLine(line.text()));
                    }
                    pages.put(key, lines);
                }
            }
        }
        return pages;
    }

    // ------------------------------------------------------------------
    // Page 271
    // ------------------------------------------------------------------

    private static void assertPage271(List<String> lines) {
        assertThat(lines).isNotEmpty();
        String joined = String.join(" ", lines);
        for (String fused : FUSED_STRINGS) {
            assertThat(joined)
                    .as("page 271 still fuses the side column: %s", fused)
                    .doesNotContain(fused);
        }
        assertThat(lines)
                .as("sidebar label must be its own line")
                .contains("Job step:")
                .contains("The JCL");
        assertThat(lines)
                .as("main column must start on its own line")
                .anyMatch(line -> line.startsWith("The normal end parameter"));
    }

    private void assertNegativePages(Path root) throws IOException {
        List<String> page236 = extractPage(root, SIDE_COLUMN_PDF, 236).lines().stream()
                .map(PdfLine::text)
                .map(PdfSideColumnAuditTest::normalizeLine)
                .toList();
        assertThat(page236)
                .as("page 236 definition list must stay in its primary gutter order")
                .hasSize(51)
                .contains("FB (Fixed Blocked)")
                .noneMatch(line -> line.startsWith("FB (Fixed Blocked) Several"));

        List<String> page268 = extractPage(root, SIDE_COLUMN_PDF, 268).lines().stream()
                .map(PdfLine::text)
                .map(PdfSideColumnAuditTest::normalizeLine)
                .toList();
        assertThat(page268)
                .as("page 268 must keep the primary column order")
                .hasSize(45)
                .contains("6.2 JOB, EXEC, and DD parameters");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Path dataRoot() {
        String configured = System.getProperty("kb.audit.data-dir");
        return Path.of(configured == null || configured.isBlank()
                ? DEFAULT_DATA_DIR
                : configured.strip());
    }

    private static Path propertyPath(String name) {
        String value = System.getProperty(name);
        return value == null || value.isBlank() ? null : Path.of(value.strip());
    }

    private static List<Path> pdfs(Path root) throws IOException {
        try (Stream<Path> stream = Files.walk(root)) {
            return stream
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString()
                            .toLowerCase(Locale.ROOT).endsWith(".pdf"))
                    .sorted(Comparator.comparing(path -> relative(root, path)))
                    .toList();
        }
    }

    private static String relative(Path root, Path pdf) {
        return root.relativize(pdf).toString().replace('\\', '/');
    }

    /** Stable line key: collapsed whitespace, no tabs or line breaks. */
    private static String normalizeLine(String text) {
        return TextNormalizer.normalize(text)
                .replace('\t', ' ')
                .replace('\r', ' ')
                .replace('\n', ' ');
    }

    private static List<PageKey> sorted(Set<PageKey> keys) {
        List<PageKey> sorted = new ArrayList<>(keys);
        sorted.sort(Comparator.comparing(PageKey::pdf).thenComparingInt(PageKey::page));
        return sorted;
    }

    private PdfPage extractPage(Path root, String pdfName, int pageNumber) throws IOException {
        Path pdf = root.resolve(pdfName);
        assertThat(Files.isRegularFile(pdf))
                .as("PDF not available: %s (set -Dkb.audit.data-dir)", pdf)
                .isTrue();
        try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
            List<PdfPage> pages = extractor.extract(document, pageNumber, pageNumber);
            assertThat(pages).as("page %d not extracted from %s", pageNumber, pdf).hasSize(1);
            return pages.get(0);
        }
    }

    private record PageKey(String pdf, int page) {
    }
}
