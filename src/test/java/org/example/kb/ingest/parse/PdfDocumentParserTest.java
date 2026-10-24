package org.example.kb.ingest.parse;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.example.kb.domain.norm.NormBlock;
import org.example.kb.domain.norm.NormDoc;
import org.example.kb.domain.norm.NormSection;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.MalformedDocumentException;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfig;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PdfDocumentParserTest {

    private static final float BODY_FONT_SIZE = 12f;

    private final PdfDocumentParser parser = new PdfDocumentParser();

    @Test
    void supportsPdfMimeAndExtension() {
        assertThat(parser.supports("application/pdf", "https://example.test/spec")).isTrue();
        assertThat(parser.supports("application/pdf; charset=binary", null)).isTrue();
        assertThat(parser.supports(null, "https://example.test/spec.pdf?download=1")).isTrue();
        assertThat(parser.supports(null, "https://example.test/spec.PDF")).isTrue();
        assertThat(parser.supports("text/html", "https://example.test/spec.html")).isFalse();
        assertThat(parser.supports(null, null)).isFalse();
    }

    @Test
    void parsesEveryPageAsSectionWithPageNumbers() throws IOException {
        byte[] pdf = pdfWithTitle("Sample PDF", List.of(bodyLines("alpha"), bodyLines("beta")));

        NormDoc doc = parser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/spec.pdf"),
                candidate("Candidate PDF"),
                SourceConfig.defaults());

        assertThat(doc.title()).isEqualTo("Sample PDF");
        assertThat(doc.uri()).isEqualTo("https://example.test/spec.pdf");
        assertThat(doc.externalId()).isEqualTo("ext-1");
        assertThat(doc.mime()).isEqualTo("application/pdf");
        assertThat(doc.sections()).hasSize(2);

        assertThat(doc.sections())
                .extracting(NormSection::level, NormSection::heading, NormSection::anchor,
                        NormSection::pageFrom, NormSection::pageTo)
                .containsExactly(
                        tuple(1, "Page 1", "page-1", 1, 1),
                        tuple(1, "Page 2", "page-2", 2, 2));

        assertThat(blocksText(doc.sections().get(0))).contains("alpha");
        assertThat(blocksText(doc.sections().get(1))).contains("beta");
        assertThat(doc.sections().get(0).blocks()).isNotEmpty();
    }

    @Test
    void fallsBackToCandidateTitleAndCandidateMetadata() throws IOException {
        byte[] pdf = pdfWithTitle(null, List.of(bodyLines("gamma")));

        NormDoc doc = parser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/no-title.pdf"),
                candidate("Candidate PDF"),
                null);

        assertThat(doc.title()).isEqualTo("Candidate PDF");
        assertThat(doc.product()).isEqualTo("prod");
        assertThat(doc.productVersion()).isEqualTo("1.0");
        assertThat(doc.lang()).isEqualTo("de");
        assertThat(doc.sections()).hasSize(1);
    }

    @Test
    void removesRunningHeadersAndFooters() throws IOException {
        byte[] pdf = pdfWithRunningHeaderAndFooter(List.of(
                bodyLines("alpha"),
                bodyLines("beta"),
                bodyLines("gamma")));

        NormDoc doc = parser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/report.pdf"),
                candidate("Report"),
                new SourceConfig(null, null, null, null, null, null, true));

        assertThat(doc.sections()).hasSize(3);
        for (NormSection section : doc.sections()) {
            String text = blocksText(section);
            assertThat(text)
                    .doesNotContain("ACME Manual")
                    .doesNotContain("Confidential");
        }
        assertThat(blocksText(doc.sections().get(0))).contains("alpha");
        assertThat(blocksText(doc.sections().get(1))).contains("beta");
        assertThat(blocksText(doc.sections().get(2))).contains("gamma");
    }

    @Test
    void rejectsPdfWithoutExtractableText() throws IOException {
        byte[] pdf = pdfWithTitle("Scanned", List.of(List.of("Too short")));

        assertThatThrownBy(() -> parser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/scanned.pdf"),
                candidate("Scanned"), SourceConfig.defaults()))
                .isInstanceOf(MalformedDocumentException.class)
                .hasMessage("PDF contains no extractable text (scanned?)");
    }

    @Test
    void rejectsBrokenPdfBytes() {
        byte[] broken = "not a pdf at all".getBytes(java.nio.charset.StandardCharsets.UTF_8);

        assertThatThrownBy(() -> parser.parse(
                new RawDocument(broken, "application/pdf", "https://example.test/broken.pdf"),
                candidate("Broken"), SourceConfig.defaults()))
                .isInstanceOf(MalformedDocumentException.class);
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private IngestCandidate candidate(String title) {
        return new IngestCandidate("ext-1", "https://example.test/spec.pdf",
                title, "prod", "1.0", "de", "application/pdf");
    }

    private static List<String> bodyLines(String keyword) {
        return List.of(
                "Body text for a page mentions " + keyword + " and is long enough to be extracted.",
                "Another line adds more characters so the page passes the minimum threshold.");
    }

    private static byte[] pdfWithTitle(String infoTitle, List<List<String>> pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            if (infoTitle != null) {
                document.getDocumentInformation().setTitle(infoTitle);
            }
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (List<String> lines : pages) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    float y = 760;
                    for (String line : lines) {
                        drawLine(content, font, line, 50, y);
                        y -= 18;
                    }
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithRunningHeaderAndFooter(List<List<String>> bodyPages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Report");
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (List<String> lines : bodyPages) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    drawLine(content, font, "ACME Manual", 50, 800);
                    float y = 760;
                    for (String line : lines) {
                        drawLine(content, font, line, 50, y);
                        y -= 18;
                    }
                    drawLine(content, font, "Confidential", 50, 40);
                }
            }
            return save(document);
        }
    }

    private static void drawLine(PDPageContentStream content, PDType1Font font,
                                 String text, float x, float y) throws IOException {
        content.beginText();
        content.setFont(font, BODY_FONT_SIZE);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }

    private static String blocksText(NormSection section) {
        return section.blocks().stream()
                .map(NormBlock::text)
                .reduce("", (left, right) -> left.isEmpty() ? right : left + "\n" + right);
    }

    private static org.assertj.core.groups.Tuple tuple(Object... values) {
        return org.assertj.core.groups.Tuple.tuple(values);
    }
}
