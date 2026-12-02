package io.github.dkruempe.kb.ingest.diagram;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.List;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.junit.jupiter.api.Test;

class VectorDiagramDetectorTest {

    private final VectorDiagramDetector detector = new VectorDiagramDetector();

    @Test
    void findsTheDiagramButNotTheTableOrPageFrame() throws IOException {
        try (PDDocument pdf = Loader.loadPDF(DiagramPdfFixture.twoPages())) {
            List<VectorDiagram> diagrams = detector.detect(pdf);

            List<VectorDiagram> page1 = diagrams.stream()
                    .filter(diagram -> diagram.page() == 1)
                    .toList();
            assertThat(page1).singleElement().satisfies(diagram -> {
                assertThat(diagram.bbox().getMinX()).isCloseTo(80.0, within(2.0));
                assertThat(diagram.bbox().getMinY()).isCloseTo(560.0, within(2.0));
                assertThat(diagram.bbox().getMaxX()).isCloseTo(380.0, within(2.0));
                assertThat(diagram.bbox().getMaxY()).isCloseTo(700.0, within(2.0));
                assertThat(diagram.textLines()).contains("COMPUTE", "ROUNDED",
                        "SIZE ERROR", "END-COMPUTE");
                assertThat(diagram.textLines())
                        .noneMatch(line -> line.contains("adds numeric values"))
                        .noneMatch(line -> line.contains("following rules apply"));
                assertThat(diagram.pathCount()).isGreaterThanOrEqualTo(5);
                assertThat(diagram.ordinal()).isZero();
            });
        }
    }

    @Test
    void multipleDiagramsOnOnePageGetTopToBottomOrdinals() throws IOException {
        try (PDDocument pdf = Loader.loadPDF(DiagramPdfFixture.twoPages())) {
            List<VectorDiagram> page2 = detector.detect(pdf).stream()
                    .filter(diagram -> diagram.page() == 2)
                    .toList();

            assertThat(page2).hasSize(2);
            assertThat(page2.get(0).ordinal()).isZero();
            assertThat(page2.get(0).bbox().getMaxY()).isGreaterThan(page2.get(1).bbox().getMaxY());
            assertThat(page2.get(0).textLines()).contains("IF", "THEN", "END-IF");
            assertThat(page2.get(1).ordinal()).isEqualTo(1);
            assertThat(page2.get(1).textLines()).contains("PERFORM", "UNTIL",
                    "END-PERFORM");
        }
    }

    private static org.assertj.core.data.Offset<Double> within(double value) {
        return org.assertj.core.data.Offset.offset(value);
    }
}
