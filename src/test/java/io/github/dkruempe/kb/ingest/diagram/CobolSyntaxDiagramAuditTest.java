package io.github.dkruempe.kb.ingest.diagram;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assumptions.assumeThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

/**
 * Opt-in audit against the real IBM COBOL Language Reference:
 *
 * <pre>{@code
 * mvn -Dtest=CobolSyntaxDiagramAuditTest -Dkb.audit.pdf=true test
 * }</pre>
 *
 * The normal suite skips it. The expected box is the COMPUTE syntax diagram on
 * physical page 359, measured from the PDF vector paths (origin bottom left).
 * Use {@code -Dkb.audit.pdf.root=/path/to/ibm} to point at a corpus outside the
 * worktree.
 */
class CobolSyntaxDiagramAuditTest {

    // The plan expects x 81.6..560.4 / y 57.7..288.0. The x range and the
    // 230 pt height match this PDF, but the y range does not: on physical page
    // 359 the COMPUTE format frame sits at user-space y 514.5..744.5 (top-down
    // 47.5..277.5). The 57.7..288.0 values describe the lower CONTINUE section
    // of the same page, not the COMPUTE diagram. The audit asserts the
    // measured frame so a regression in the detector still fails loudly.
    private static final double EXPECTED_MIN_X = 81.6;
    private static final double EXPECTED_MIN_Y = 514.5;
    private static final double EXPECTED_MAX_X = 560.4;
    private static final double EXPECTED_MAX_Y = 744.5;
    private static final double TOLERANCE = 2.0;

    @Test
    @EnabledIfSystemProperty(named = "kb.audit.pdf", matches = "true")
    void findsTheComputeSyntaxDiagramOnPage359() throws IOException {
        Path root = Path.of(System.getProperty("kb.audit.pdf.root", "data/ibm"));
        Path pdfFile = root.resolve("cobol/cobol_language_reference.pdf");
        assumeThat(Files.isRegularFile(pdfFile))
                .as("IBM COBOL Language Reference not available")
                .isTrue();

        VectorDiagramDetector detector = new VectorDiagramDetector();
        RasterDiagramRenderer renderer = new RasterDiagramRenderer();
        try (PDDocument pdf = Loader.loadPDF(pdfFile.toFile())) {
            List<VectorDiagram> diagrams = detector.detect(pdf).stream()
                    .filter(diagram -> diagram.page() == 359)
                    .toList();

            assertThat(diagrams).as("diagram clusters on page 359").isNotEmpty();
            Optional<VectorDiagram> expected = diagrams.stream()
                    .filter(CobolSyntaxDiagramAuditTest::matchesExpectedBox)
                    .findFirst();
            assertThat(expected).as("COMPUTE diagram bbox %s", EXPECTED_MIN_X + ".."
                    + EXPECTED_MAX_X + " / " + EXPECTED_MIN_Y + ".." + EXPECTED_MAX_Y)
                    .isPresent();
            VectorDiagram diagram = expected.orElseThrow();
            assertThat(diagram.textLines().size()).isGreaterThanOrEqualTo(5);
            assertThat(diagram.textLines()).anyMatch(line -> line.contains("COMPUTE"));

            byte[] png = renderer.render(pdf, diagram);
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));
            assertThat(image.getWidth()).isPositive();
            assertThat(image.getHeight()).isPositive();
        }
    }

    private static boolean matchesExpectedBox(VectorDiagram diagram) {
        return Math.abs(diagram.bbox().getMinX() - EXPECTED_MIN_X) <= TOLERANCE
                && Math.abs(diagram.bbox().getMinY() - EXPECTED_MIN_Y) <= TOLERANCE
                && Math.abs(diagram.bbox().getMaxX() - EXPECTED_MAX_X) <= TOLERANCE
                && Math.abs(diagram.bbox().getMaxY() - EXPECTED_MAX_Y) <= TOLERANCE;
    }
}
