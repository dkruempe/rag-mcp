package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Opt-in audit over the real IBM PDFs. Run with:
 *
 * <pre>{@code
 * mvn -Dtest=PdfFooterAuditTest -Dkb.audit.pdf=true test
 * }</pre>
 *
 * <p>The normal test suite skips it because parsing all manuals takes minutes.
 * The assertion is intentionally narrow: no table row in the bottom page zone
 * may disappear during footer removal. The report is written to
 * {@code target/pdf-footer-audit.txt}.</p>
 */
class PdfFooterAuditTest {

    @Test
    @EnabledIfSystemProperty(named = "kb.audit.pdf", matches = "true")
    void realIbmPdfsKeepBottomTableRowsWhileFooterLinesDisappear() throws IOException {
        Path root = Path.of("data/ibm");
        assumeTrue(Files.isDirectory(root), "IBM PDF corpus not available");

        PdfLayoutExtractor extractor = new PdfLayoutExtractor();
        PdfDocumentParser parser = new PdfDocumentParser(true);
        List<Path> pdfs;
        try (Stream<Path> stream = Files.walk(root)) {
            pdfs = stream.filter(path -> path.toString().endsWith(".pdf")).sorted().toList();
        }

        List<String> report = new ArrayList<>();
        int totalBottomRows = 0;
        int totalRemovedRows = 0;
        int totalRemovedLines = 0;

        for (Path pdf : pdfs) {
            try (PDDocument document = Loader.loadPDF(pdf.toFile())) {
                List<PdfPage> pages = extractor.extract(document);
                List<PdfPage> cleaned = parser.removeRepeatedHeaderFooterLines(pages, document);
                int bottomRows = 0;
                int removedRows = 0;
                int removedLines = 0;

                for (int pageIndex = 0; pageIndex < pages.size(); pageIndex++) {
                    PdfPage before = pages.get(pageIndex);
                    PdfPage after = cleaned.get(pageIndex);
                    float height = document.getPage(before.page() - 1)
                            .getMediaBox().getHeight();
                    Map<String, Integer> beforeRows = bottomTableRows(before, height);
                    Map<String, Integer> afterRows = bottomTableRows(after, height);
                    bottomRows += beforeRows.values().stream().mapToInt(Integer::intValue).sum();
                    for (Map.Entry<String, Integer> entry : beforeRows.entrySet()) {
                        int missing = entry.getValue()
                                - afterRows.getOrDefault(entry.getKey(), 0);
                        if (missing > 0) {
                            removedRows += missing;
                            report.add("REMOVED " + pdf.getFileName() + " page "
                                    + before.page() + " [" + entry.getKey() + "]");
                        }
                    }
                    removedLines += before.lines().size() - after.lines().size();
                }

                totalBottomRows += bottomRows;
                totalRemovedRows += removedRows;
                totalRemovedLines += removedLines;
                report.add(pdf.getFileName() + ": bottomTableRows=" + bottomRows
                        + " removedTableRows=" + removedRows
                        + " removedLines=" + removedLines);
            }
        }

        report.add("TOTAL docs=" + pdfs.size() + " bottomTableRows=" + totalBottomRows
                + " removedTableRows=" + totalRemovedRows
                + " removedLines=" + totalRemovedLines);
        Path output = Path.of("target", "pdf-footer-audit.txt");
        Files.createDirectories(output.getParent());
        Files.write(output, report);
        report.forEach(System.out::println);

        assertThat(totalRemovedRows).isZero();
        assertThat(totalRemovedLines).isPositive();
    }

    private static Map<String, Integer> bottomTableRows(PdfPage page, float height) {
        Map<String, Integer> rows = new HashMap<>();
        for (PdfLine line : page.lines()) {
            if (line.y() >= height * 0.85f && PdfLayoutExtractor.isTableRow(line)) {
                rows.merge(line.text(), 1, Integer::sum);
            }
        }
        return rows;
    }
}
