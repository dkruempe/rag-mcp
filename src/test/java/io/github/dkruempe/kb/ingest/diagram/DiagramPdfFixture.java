package io.github.dkruempe.kb.ingest.diagram;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;

/**
 * Deterministic synthetic PDF for the vector-diagram tests. Every page has an
 * excluded full-page frame; page 1 additionally holds one diagram and one
 * table grid, page 2 holds two diagrams.
 */
public final class DiagramPdfFixture {

    private DiagramPdfFixture() {
    }

    public static byte[] twoPages() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page1 = new PDPage(PDRectangle.A4);
            document.addPage(page1);
            try (PDPageContentStream content = new PDPageContentStream(document, page1)) {
                pageFrame(content, PDRectangle.A4);
                diagram(content, 80, 560, 300, 140,
                        List.of("COMPUTE", "ROUNDED", "SIZE ERROR", "END-COMPUTE"));
                // Prose directly above and below the frame; only the labels
                // inside the frame belong to the diagram.
                text(content, 80, 704, 10, "The COMPUTE statement adds numeric values.");
                text(content, 80, 552, 10, "The following rules apply.");
                text(content, 80, 500, 10, "The COMPUTE statement adds numeric values.");
                table(content, 80, 300, 220, 120);
            }

            PDPage page2 = new PDPage(PDRectangle.A4);
            document.addPage(page2);
            try (PDPageContentStream content = new PDPageContentStream(document, page2)) {
                pageFrame(content, PDRectangle.A4);
                diagram(content, 80, 600, 300, 140,
                        List.of("IF", "THEN", "END-IF"));
                diagram(content, 80, 300, 300, 140,
                        List.of("PERFORM", "UNTIL", "END-PERFORM"));
            }

            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            return output.toByteArray();
        }
    }

    private static void pageFrame(PDPageContentStream content, PDRectangle page)
            throws IOException {
        content.setLineWidth(1f);
        content.addRect(20, 20, page.getWidth() - 40, page.getHeight() - 40);
        content.stroke();
    }

    private static void diagram(PDPageContentStream content, float x, float y, float width,
            float height, List<String> labels) throws IOException {
        content.setLineWidth(1.4f);
        content.addRect(x, y, width, height);
        content.stroke();

        // A horizontal arrow with a filled head, inside the frame.
        content.setLineWidth(0.8f);
        content.moveTo(x + 20, y + height - 55);
        content.lineTo(x + width - 40, y + height - 55);
        content.stroke();
        arrowHead(content, x + width - 40, y + height - 55, true);

        // A vertical arrow with a filled head.
        content.moveTo(x + width / 2f, y + 30);
        content.lineTo(x + width / 2f, y + height - 30);
        content.stroke();
        arrowHead(content, x + width / 2f, y + height - 30, false);

        float baseline = y + height - 18;
        for (String label : labels) {
            text(content, x + 14, baseline, 8, label);
            baseline -= 18;
        }
    }

    private static void arrowHead(PDPageContentStream content, float tipX, float tipY,
            boolean horizontal) throws IOException {
        if (horizontal) {
            content.moveTo(tipX, tipY);
            content.lineTo(tipX - 9, tipY + 4);
            content.lineTo(tipX - 9, tipY - 4);
        } else {
            content.moveTo(tipX, tipY);
            content.lineTo(tipX - 4, tipY - 9);
            content.lineTo(tipX + 4, tipY - 9);
        }
        content.closePath();
        content.fill();
    }

    private static void table(PDPageContentStream content, float x, float y, float width,
            float height) throws IOException {
        content.setLineWidth(0.6f);
        content.addRect(x, y, width, height);
        content.stroke();
        float step = height / 4f;
        for (int i = 1; i <= 3; i++) {
            content.moveTo(x, y + step * i);
            content.lineTo(x + width, y + step * i);
            content.stroke();
        }
        float column = width / 4f;
        for (int i = 1; i <= 3; i++) {
            content.moveTo(x + column * i, y);
            content.lineTo(x + column * i, y + height);
            content.stroke();
        }
        // Cell labels; the grid is still a table, not a diagram.
        for (int row = 0; row < 2; row++) {
            for (int col = 0; col < 2; col++) {
                text(content, x + 8 + column * col, y + step * (3 - row), 8,
                        "C" + row + col);
            }
        }
    }

    private static void text(PDPageContentStream content, float x, float baseline, float size,
            String value) throws IOException {
        content.beginText();
        content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), size);
        content.newLineAtOffset(x, baseline);
        content.showText(value);
        content.endText();
    }
}
