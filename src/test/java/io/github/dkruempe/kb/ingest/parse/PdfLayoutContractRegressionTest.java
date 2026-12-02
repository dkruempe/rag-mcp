package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Red regression tests for the findings in
 * {@code docs/archive/reviews/2026-10-31-pdf-extraction.md}.
 *
 * <p>These tests lock the expected behavior for the findings in
 * {@code docs/archive/reviews/2026-10-31-pdf-extraction.md}. They were written red
 * before the fixes and stay green afterwards; if one fails, the corresponding
 * contract regressed. The fixtures are deliberately small: the IBM corpus has
 * no rotated pages, no {@code CropBox != MediaBox} pages and no pages below the
 * 100-character threshold (verified over all 23 PDFs), so R2/R3/R5/R6/R7/R9
 * cannot be anchored on a real manual. R1 is covered here as well because the
 * corpus loses no real footnote text to the footer band; the fixture is the
 * minimal document shape that triggers the defect.</p>
 */
class PdfLayoutContractRegressionTest {

    private static final float BODY_FONT_SIZE = 10f;

    private static final String BODY =
            "This paragraph is long enough to keep the page above the minimum text "
                    + "threshold of one hundred characters.";

    private static final String BODY_SECOND_LINE =
            "The second line keeps this fixture above the scan threshold.";

    // ------------------------------------------------------------------
    // R1 — footer band must not delete footnote content
    // ------------------------------------------------------------------

    @Test
    void keepsPerPageFootnotesOnASharedBaseline() throws IOException {
        byte[] pdf = pdfWithFootnotes();

        NormDoc doc = new PdfDocumentParser(true).parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/footnotes.pdf"),
                candidate(), SourceConfig.defaults());

        String text = allText(doc);
        assertThat(text)
                .as("per-page footnote at the shared bottom baseline was removed")
                .contains("Footnote one explains the database parameter")
                .contains("Footnote two explains the memory parameter")
                .contains("Footnote three explains the lock timeout")
                .contains("Footnote four explains the logging setup");
    }

    @Test
    void keepsShortFootnotesWithoutSentencePunctuation() throws IOException {
        byte[] pdf = pdfWithShortFootnotes();

        NormDoc doc = new PdfDocumentParser(true).parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/short-notes.pdf"),
                candidate(), SourceConfig.defaults());

        assertThat(allText(doc))
                .as("a short footnote without a closing period was treated as furniture")
                .contains("1 See guide A")
                .contains("2 See page 5")
                .contains("3 See note 7")
                .contains("4 See appendix 5")
                .contains("5 See clause 4")
                .contains("6 See rule 2");
    }

    // ------------------------------------------------------------------
    // R2 — the 100-character scan guard must also run in layout mode
    // ------------------------------------------------------------------

    @Test
    void rejectsNearEmptyPagesInLayoutMode() throws IOException {
        byte[] pdf = pdfWithSparsePages();

        assertThatThrownBy(() -> new PdfDocumentParser(true).parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/sparse.pdf"),
                candidate(), SourceConfig.defaults()))
                .as("layout mode indexed pages that the legacy path rejects as scanned")
                .isInstanceOf(MalformedDocumentException.class)
                .hasMessageContaining("no extractable text");
    }

    // ------------------------------------------------------------------
    // R3 — footer bands must use the CropBox height and origin
    // ------------------------------------------------------------------

    @Test
    void removesFooterOnPageWithSmallerCropBox() throws IOException {
        byte[] pdf = pdfWithCropBox();

        NormDoc doc = new PdfDocumentParser(true).parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/crop.pdf"),
                candidate(), SourceConfig.defaults());

        assertThat(allText(doc))
                .as("footer outside the MediaBox-derived band survived")
                .doesNotContain("Footer alpha")
                .doesNotContain("Footer beta")
                .doesNotContain("Footer gamma")
                .doesNotContain("Footer delta");
    }

    @Test
    void removesFooterOnCropBoxWithOffsetOrigin() throws IOException {
        byte[] pdf = pdfWithOffsetCropBox();

        NormDoc doc = new PdfDocumentParser(true).parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/crop-offset.pdf"),
                candidate(), SourceConfig.defaults());

        assertThat(allText(doc))
                .as("footer was measured against the MediaBox origin instead of the CropBox")
                .doesNotContain("Footer alpha")
                .doesNotContain("Footer beta")
                .doesNotContain("Footer gamma")
                .doesNotContain("Footer delta");
    }

    // ------------------------------------------------------------------
    // R5 — header repetition must not be diluted by text-less pages
    // (legacy path; the layout extractor never sees text-less pages)
    // ------------------------------------------------------------------

    @Test
    void detectsHeaderWhenBlankPagesOutnumberTextPages() throws IOException {
        byte[] pdf = pdfWithBlankPages();

        NormDoc doc = new PdfDocumentParser(false).parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/blank.pdf"),
                candidate(), SourceConfig.defaults());

        assertThat(allText(doc))
                .as("running header survived because blank pages diluted the count")
                .doesNotContain("ACME Confidential Header");
    }

    // ------------------------------------------------------------------
    // R6 — two independent uncaptioned tables on one page must stay apart
    // ------------------------------------------------------------------

    @Test
    void doesNotMergeTwoIndependentTablesOnTheSamePage() {
        PdfBlock first = new PdfBlock(PdfBlockKind.TABLE,
                "Name  Type  Value\nAlpha  int  1\nBeta  int  2", 1, 1);
        PdfBlock second = new PdfBlock(PdfBlockKind.TABLE,
                "Name  Type  Value\nGamma  int  3\nDelta  int  4", 1, 1);

        List<PdfBlock> merged = PdfTableMerger.merge(List.of(first, second));

        assertThat(merged)
                .as("two unrelated tables with equal column counts were merged")
                .hasSize(2);
        assertThat(merged.get(0).text()).contains("Alpha").doesNotContain("Gamma");
        assertThat(merged.get(1).text()).contains("Gamma").doesNotContain("Alpha");
    }

    // ------------------------------------------------------------------
    // R7 — a repeated four-row header must not leak into the data
    // ------------------------------------------------------------------

    @Test
    void dropsARepeatedFourRowHeaderOnPageContinuation() {
        String header = "C1  H1  U1\nC2  H2  U2\nC3  H3  U3\nC4  H4  U4";
        PdfBlock first = new PdfBlock(PdfBlockKind.TABLE,
                header + "\nD1  a  1\nD2  b  2", 1, 1);
        PdfBlock second = new PdfBlock(PdfBlockKind.TABLE,
                header + "\nD3  c  3", 2, 2);

        String text = PdfTableMerger.merge(List.of(first, second)).get(0).text();

        assertThat(countOccurrences(text, "C4  H4  U4"))
                .as("fourth header row was appended as a data row")
                .isEqualTo(1);
    }

    // ------------------------------------------------------------------
    // R9 — two adjacent bold headings must not be merged into one block
    // ------------------------------------------------------------------

    @Test
    void keepsTwoAdjacentBoldHeadingsSeparate() {
        PdfPage page = new PdfPage(1, List.of(
                line(BODY, 50, 100, 300, 10f, false),
                line(BODY, 50, 112, 300, 10f, false),
                line("Connecting to the database", 50, 130, 280, 10.5f, true),
                line("Prerequisites", 50, 144, 90, 10.5f, true)));

        List<PdfBlock> blocks = new PdfLayoutExtractor().classify(List.of(page));

        assertThat(blocks)
                .filteredOn(block -> block.kind() == PdfBlockKind.HEADING)
                .extracting(PdfBlock::text)
                .as("a wide heading swallowed the following short heading")
                .containsExactly("Connecting to the database", "Prerequisites");
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private static String bodyFor(int page) {
        return BODY + " Page " + page;
    }

    private static PdfLine line(String text, float x, float y, float width,
            float fontSize, boolean bold) {
        return new PdfLine(text, x, y, width, fontSize, bold, false, 1);
    }

    private static IngestCandidate candidate() {
        return new IngestCandidate("ext-1", "https://example.test/spec.pdf",
                "Fixture", "db2", "1.0", "en", "application/pdf");
    }

    private static String allText(NormDoc doc) {
        return doc.sections().stream()
                .flatMap(section -> section.blocks().stream())
                .map(NormBlock::text)
                .collect(Collectors.joining("\n"));
    }

    private static int countOccurrences(String text, String needle) {
        Matcher matcher = Pattern.compile(Pattern.quote(needle)).matcher(text);
        int count = 0;
        while (matcher.find()) {
            count++;
        }
        return count;
    }

    private static byte[] pdfWithFootnotes() throws IOException {
        String[] notes = {
            "1 Footnote one explains the database parameter.",
            "2 Footnote two explains the memory parameter.",
            "3 Footnote three explains the lock timeout.",
            "4 Footnote four explains the logging setup."
        };
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = font();
            for (int i = 0; i < notes.length; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    write(content, font, bodyFor(i + 1), 50, 700, BODY_FONT_SIZE);
                    write(content, font, BODY_SECOND_LINE, 50, 680, BODY_FONT_SIZE);
                    write(content, font, notes[i], 50, 40, BODY_FONT_SIZE);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithShortFootnotes() throws IOException {
        String[] notes = {
            "1 See guide A",
            "2 See page 5",
            "3 See note 7",
            "4 See appendix 5",
            "5 See clause 4",
            "6 See rule 2"
        };
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = font();
            for (int i = 0; i < notes.length; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    write(content, font, bodyFor(i + 1), 50, 700, BODY_FONT_SIZE);
                    write(content, font, BODY_SECOND_LINE, 50, 680, BODY_FONT_SIZE);
                    write(content, font, notes[i], 50, 40, BODY_FONT_SIZE);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithSparsePages() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = font();
            for (int i = 1; i <= 2; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    write(content, font, "Page " + i, 50, 800, 12f);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithCropBox() throws IOException {
        String[] footers = {"Footer alpha", "Footer beta", "Footer gamma", "Footer delta"};
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = font();
            for (int i = 0; i < footers.length; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                page.setCropBox(new PDRectangle(595, 700));
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    write(content, font, bodyFor(i + 1), 50, 400, BODY_FONT_SIZE);
                    write(content, font, BODY_SECOND_LINE, 50, 380, BODY_FONT_SIZE);
                    write(content, font, footers[i], 50, 20, BODY_FONT_SIZE);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithOffsetCropBox() throws IOException {
        String[] footers = {"Footer alpha", "Footer beta", "Footer gamma", "Footer delta"};
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = font();
            for (int i = 0; i < footers.length; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                page.setCropBox(new PDRectangle(0, 100, 595, 642));
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    write(content, font, bodyFor(i + 1), 50, 400, BODY_FONT_SIZE);
                    write(content, font, BODY_SECOND_LINE, 50, 380, BODY_FONT_SIZE);
                    write(content, font, footers[i], 50, 120, BODY_FONT_SIZE);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithBlankPages() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDType1Font font = font();
            for (int i = 0; i < 8; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                if (i >= 3) {
                    continue;
                }
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    write(content, font, "ACME Confidential Header", 50, 800, BODY_FONT_SIZE);
                    write(content, font, bodyFor(i + 1), 50, 700, BODY_FONT_SIZE);
                    write(content, font, BODY_SECOND_LINE, 50, 680, BODY_FONT_SIZE);
                }
            }
            return save(document);
        }
    }

    private static PDType1Font font() {
        return new PDType1Font(Standard14Fonts.FontName.HELVETICA);
    }

    private static void write(PDPageContentStream content, PDType1Font font, String text,
            float x, float y, float fontSize) throws IOException {
        content.beginText();
        content.setFont(font, fontSize);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
    }

    private static byte[] save(PDDocument document) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        document.save(out);
        return out.toByteArray();
    }
}
