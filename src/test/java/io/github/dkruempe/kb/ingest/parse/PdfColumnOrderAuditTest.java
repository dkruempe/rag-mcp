package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Opt-in reading-order audit over the real IBM PDFs. Run with:
 *
 * <pre>{@code
 * mvn -Dtest=PdfColumnOrderAuditTest -Dkb.audit.pdf=true test
 * }</pre>
 *
 * <p>The normal suite skips it because it needs the manual corpus. The
 * assertions are page-bound and phrase-based: they name the lines that the
 * row-wise reading fused, not the whole page text.</p>
 */
class PdfColumnOrderAuditTest {

    private static final String CODESBOOK = "zos/db2z_12_codesbook.pdf";

    /** Right column of the dense two-column pages of the codes book. */
    private static final float RIGHT_COLUMN_X = 346f;

    @Test
    @EnabledIfSystemProperty(named = "kb.audit.pdf", matches = "true")
    void readsDenseCodesbookPage223ColumnWise() throws IOException {
        Path codesbook = dataRoot().resolve(CODESBOOK);
        assertThat(Files.isRegularFile(codesbook))
                .as("Db2 z/OS codes book PDF not available: %s (set -Dkb.audit.data-dir)",
                        codesbook)
                .isTrue();

        // Page 223 was read row by row: "18 An ARRAY SQLTYPE was specified in
        // an SQLDA. • The collection-id in the package list was not correct
        // when the application 19 plan that is identified by plan-name was
        // Invalid program name. bound." Both columns share many baselines, the
        // left column is justified to x = 341 and the right column starts at
        // x = 346, so the old 6 pt gutter gate rejected the page.
        List<PdfPage> pages;
        try (PDDocument document = Loader.loadPDF(codesbook.toFile())) {
            pages = extractor().extract(document, 223, 223);
        }
        assertThat(pages).hasSize(1);
        List<PdfLine> lines = pages.get(0).lines();

        assertThat(lines).extracting(PdfLine::text)
                .contains("An ARRAY SQLTYPE was specified in an SQLDA.")
                .contains("Invalid program name.")
                .contains("• The collection-id in the package list")
                .noneMatch(text -> text.contains("SQLDA. • The collection-id"))
                .noneMatch(text -> text.contains("SQLDA. The collection-id"));

        // Reading order: the left column first, then the right column. A single
        // switch is allowed because a full-width band would flush the columns.
        assertThat(switchesBetweenColumns(lines)).isLessThanOrEqualTo(1);
        assertNoMidWordJumpIntoOtherColumn(lines);

        // The block that carries the SQLCODE text must not swallow the right
        // column's explanation.
        List<PdfBlock> blocks = extractor().classify(pages);
        assertThat(blocks).anySatisfy(block -> {
            assertThat(block.text()).contains("An ARRAY SQLTYPE was specified in an SQLDA.");
            assertThat(block.text()).doesNotContain("The collection-id in the package list");
        });
        assertThat(blocks).anySatisfy(block -> assertThat(block.text())
                .contains("was not correct when the application")
                .contains("plan that is identified by plan-name was bound."));
    }

    private static PdfLayoutExtractor extractor() {
        return new PdfLayoutExtractor();
    }

    private static Path dataRoot() {
        String configured = System.getProperty("kb.audit.data-dir");
        return Path.of(configured == null || configured.isBlank()
                ? "data/ibm"
                : configured.strip());
    }

    private static int switchesBetweenColumns(List<PdfLine> lines) {
        int switches = 0;
        Boolean previousRight = null;
        for (PdfLine line : lines) {
            boolean right = line.x() >= RIGHT_COLUMN_X;
            if (previousRight != null && previousRight != right) {
                switches++;
            }
            previousRight = right;
        }
        return switches;
    }

    /**
     * A line that stops mid-sentence must be continued by the next line of the
     * same column, never by the other column on a different baseline.
     */
    private static void assertNoMidWordJumpIntoOtherColumn(List<PdfLine> lines) {
        List<String> offenders = new ArrayList<>();
        for (int i = 1; i < lines.size(); i++) {
            PdfLine previous = lines.get(i - 1);
            PdfLine current = lines.get(i);
            boolean previousRight = previous.x() >= RIGHT_COLUMN_X;
            boolean currentRight = current.x() >= RIGHT_COLUMN_X;
            if (previousRight == currentRight) {
                continue;
            }
            String previousText = previous.text().stripTrailing();
            if (previousText.isEmpty() || !Character.isLetter(
                    previousText.charAt(previousText.length() - 1))) {
                continue;
            }
            String currentText = current.text().stripLeading();
            if (currentText.isEmpty() || Character.isLowerCase(currentText.charAt(0))) {
                continue;
            }
            offenders.add(previousText + " -> " + currentText);
        }
        assertThat(offenders).isEmpty();
    }
}
