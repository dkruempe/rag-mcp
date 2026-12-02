package io.github.dkruempe.kb.ingest.diagram;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.List;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

class RasterDiagramRendererTest {

    private final VectorDiagramDetector detector = new VectorDiagramDetector();
    private final RasterDiagramRenderer renderer = new RasterDiagramRenderer();

    @Test
    void rendersTheDiagramAtThreeHundredDpiWithoutBlankPixels() throws IOException {
        byte[] pdfBytes = DiagramPdfFixture.twoPages();
        VectorDiagram diagram;
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            diagram = detector.detect(pdf).stream()
                    .filter(candidate -> candidate.page() == 1)
                    .findFirst()
                    .orElseThrow();
        }

        byte[] png = renderer.render(pdfBytes, diagram);
        BufferedImage image = ImageIO.read(new ByteArrayInputStream(png));

        double scale = RasterDiagramRenderer.DPI / 72.0;
        double expectedWidth = (diagram.bbox().getWidth()
                + 2 * RasterDiagramRenderer.PADDING_POINTS) * scale;
        double expectedHeight = (diagram.bbox().getHeight()
                + 2 * RasterDiagramRenderer.PADDING_POINTS) * scale;
        assertThat(image.getWidth()).isCloseTo((int) Math.round(expectedWidth),
                org.assertj.core.data.Offset.offset(2));
        assertThat(image.getHeight()).isCloseTo((int) Math.round(expectedHeight),
                org.assertj.core.data.Offset.offset(2));

        long dark = 0;
        long total = (long) image.getWidth() * image.getHeight();
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                int red = (rgb >> 16) & 0xff;
                int green = (rgb >> 8) & 0xff;
                int blue = rgb & 0xff;
                if (red + green + blue < 3 * 160) {
                    dark++;
                }
            }
        }
        assertThat(dark).isGreaterThan(0);
        assertThat((double) dark / total).isBetween(0.005, 0.6);
    }

    @Test
    void rendersEveryDetectedDiagramOnTheSecondPage() throws IOException {
        byte[] pdfBytes = DiagramPdfFixture.twoPages();
        List<VectorDiagram> diagrams;
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            diagrams = detector.detect(pdf).stream()
                    .filter(candidate -> candidate.page() == 2)
                    .toList();
        }

        for (VectorDiagram diagram : diagrams) {
            BufferedImage image = ImageIO.read(new ByteArrayInputStream(
                    renderer.render(pdfBytes, diagram)));
            assertThat(image.getWidth()).isPositive();
            assertThat(image.getHeight()).isPositive();
        }
    }
}
