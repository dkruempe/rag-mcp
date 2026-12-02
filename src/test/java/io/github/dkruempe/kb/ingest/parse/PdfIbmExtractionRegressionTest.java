package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Regression tests anchored on the real IBM corpus for
 * {@code docs/archive/reviews/2026-10-31-pdf-extraction.md} R4. They were written red
 * before the fix and lock the behavior afterwards.
 *
 * <p>Inline footnote markers are set at 7 pt and raised ~3.3-4.0 pt above a
 * 9-10 pt body line. {@link PdfLayoutExtractor} groups by baseline with a
 * fixed 2 pt tolerance, so every marker becomes a standalone line that is
 * ordered before its host sentence and later chunked as a one-digit prose
 * block.</p>
 *
 * <p>The pages below were found by scanning all 23 IBM PDFs: 46 pages in
 * {@code zos_basics.pdf} and four pages in
 * {@code db2_built-in_routines_and_views_115.pdf} show the defect. The test
 * asserts the structural invariant, not a particular merge strategy: no
 * small-font numeric fragment may survive as its own line when it sits
 * horizontally inside a larger line. A fix that deletes the marker instead of
 * merging it would technically pass this invariant, so the fix must keep the
 * glyph in the host line.</p>
 */
class PdfIbmExtractionRegressionTest {

    private static final Path DB2_BUILT_IN =
            Path.of("data/ibm/db2/db2_built-in_routines_and_views_115.pdf");

    private static final Path ZOS_BASICS =
            Path.of("data/ibm/zos/zos_basics.pdf");

    @Test
    void keepsInlineFootnoteMarkerOnDb2BuiltInRoutinesPage60() throws IOException {
        assumeTrue(Files.isRegularFile(DB2_BUILT_IN),
                "IBM Db2 built-in routines PDF not available");

        try (PDDocument pdf = Loader.loadPDF(DB2_BUILT_IN.toFile())) {
            List<PdfPage> pages = new PdfLayoutExtractor().extract(pdf, 60, 60);
            assertThat(hoistedMarkers(pages))
                    .as("7 pt footnote marker was split off its 10 pt host line")
                    .isEmpty();
            assertThat(pageText(pages))
                    .as("the marker glyph must stay in the host line, not be deleted")
                    .contains("string.2");
        }
    }

    @Test
    void keepsInlineFootnoteMarkerOnZosBasicsPage29() throws IOException {
        assumeTrue(Files.isRegularFile(ZOS_BASICS),
                "z/OS Basics PDF not available");

        try (PDDocument pdf = Loader.loadPDF(ZOS_BASICS.toFile())) {
            List<PdfPage> pages = new PdfLayoutExtractor().extract(pdf, 29, 29);
            assertThat(hoistedMarkers(pages))
                    .as("7 pt footnote marker was split off its 9 pt host line")
                    .isEmpty();
            assertThat(pageText(pages))
                    .as("the marker glyph must stay in the host line, not be deleted")
                    .contains("petabytes1");
        }
    }

    /**
     * A marker is hoisted when it is a digit-only line in a smaller font than
     * a line on the same baseline and its x position falls inside that line's
     * horizontal extent.
     */
    private static String pageText(List<PdfPage> pages) {
        StringBuilder text = new StringBuilder();
        for (PdfPage page : pages) {
            for (PdfLine line : page.lines()) {
                if (text.length() > 0) {
                    text.append('\n');
                }
                text.append(line.text());
            }
        }
        return text.toString();
    }

    private static List<String> hoistedMarkers(List<PdfPage> pages) {
        List<String> violations = new ArrayList<>();
        for (PdfPage page : pages) {
            for (PdfLine marker : page.lines()) {
                String text = marker.text().strip();
                if (!text.matches("^\\d{1,3}$")
                        || marker.fontSize() > 9f
                        || marker.width() > 8f) {
                    continue;
                }
                for (PdfLine host : page.lines()) {
                    if (host == marker
                            || host.fontSize() < marker.fontSize() + 1.5f
                            || Math.abs(host.y() - marker.y()) > 6f
                            || marker.x() + 1f < host.x()
                            || marker.x() > host.x() + host.width() + 1f) {
                        continue;
                    }
                    violations.add("page " + page.page() + ": marker [" + text + "]"
                            + " fs=" + marker.fontSize() + " x=" + marker.x()
                            + " dy=" + (host.y() - marker.y())
                            + " host=[" + host.text().strip() + "]");
                    break;
                }
            }
        }
        return violations;
    }
}
