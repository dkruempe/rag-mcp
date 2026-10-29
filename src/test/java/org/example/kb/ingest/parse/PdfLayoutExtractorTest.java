package org.example.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class PdfLayoutExtractorTest {

    private final PdfLayoutExtractor extractor = new PdfLayoutExtractor();

    @Test
    void splitsTwoColumnPageIntoReadingOrder() throws IOException {
        byte[] pdf = pdf(page -> {
            // Left column continues on baselines where the right column is empty.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 760,
                    "LEFT first line of the previous error.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 742,
                    "LEFT second line of the previous error.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 724,
                    "LEFT third line of the previous error.");
            // Right column has its own lines further down.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 320, 700,
                    "RIGHT first line of the next error.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 320, 682,
                    "RIGHT second line of the next error.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 320, 664,
                    "RIGHT third line of the next error.");
            // Both columns share baselines here; the old extractor merged them.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 620,
                    "LEFT merged line one.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 320, 620,
                    "SQLCODE -803 AN INSERTED OR UPDATED VALUE");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 602,
                    "LEFT merged line two.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 320, 602,
                    "IS INVALID BECAUSE THE INDEX");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 584,
                    "LEFT merged line three.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 320, 584,
                    "CONSTRAINS COLUMNS OF THE TABLE");
        });

        List<PdfLine> lines = extractor.extract(pdf).get(0).lines();

        assertThat(lines).extracting(PdfLine::text).containsExactly(
                "LEFT first line of the previous error.",
                "LEFT second line of the previous error.",
                "LEFT third line of the previous error.",
                "LEFT merged line one.",
                "LEFT merged line two.",
                "LEFT merged line three.",
                "RIGHT first line of the next error.",
                "RIGHT second line of the next error.",
                "RIGHT third line of the next error.",
                "SQLCODE -803 AN INSERTED OR UPDATED VALUE",
                "IS INVALID BECAUSE THE INDEX",
                "CONSTRAINS COLUMNS OF THE TABLE");
        assertThat(lines).allSatisfy(line -> assertThat(line.text())
                .doesNotContain("LEFT merged line one. SQLCODE"));
    }

    @Test
    void keepsMultiLineBoldSqlcodeMessageOutOfHeadings() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 720,
                    "-803            AN INSERTED OR UPDATED VALUE");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 80, 702,
                    "IS INVALID BECAUSE THE INDEX");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 80, 684,
                    "CONSTRAINS COLUMNS OF THE TABLE");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 640,
                    "Regular explanation text follows the message.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.HEADING);
        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.TABLE);
        assertThat(blocks.get(0).text())
                .contains("-803")
                .contains("IS INVALID BECAUSE THE INDEX")
                .contains("CONSTRAINS COLUMNS OF THE TABLE");
    }

    @Test
    void recognisesTableAndKeepsFollowingProseProse() throws IOException {
        byte[] pdf = pdf(page -> {
            // Three aligned columns, deliberately different text lengths.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "Name");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720, "Value");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 720, "Unit");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "Alpha");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 702, "1");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 702, "kg");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "Longer Name");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 684, "100");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 684, "m");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666, "Third");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 666, "42");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 666, "s");

            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 620,
                    "The first line of prose follows the table and must stay outside it.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 602,
                    "This second line still belongs to the same paragraph.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).extracting(PdfBlock::kind).containsSubsequence(
                PdfBlockKind.TABLE, PdfBlockKind.PROSE);
        PdfBlock table = blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.TABLE)
                .findFirst()
                .orElseThrow();
        assertThat(table.text())
                .contains("Longer Name")
                .contains("100")
                .contains("Third");
        assertThat(table.pageFrom()).isEqualTo(1);
        assertThat(table.pageTo()).isEqualTo(1);

        int tableIndex = blocks.indexOf(table);
        assertThat(blocks.get(tableIndex + 1).kind()).isEqualTo(PdfBlockKind.PROSE);
        assertThat(blocks.get(tableIndex + 1).text())
                .contains("prose follows the table")
                .doesNotContain("Longer Name");
    }

    @Test
    void mergesTableAcrossPageBreakAndRemovesRepeatedHeaderAndContinuedCaption() throws IOException {
        byte[] pdf = pdf(
                page -> {
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 760,
                            "Table 7. Options");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "Name");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720, "Value");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 720, "Unit");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "Alpha");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 702, "1");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 702, "kg");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "Beta");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 684, "2");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 684, "m");
                },
                page -> {
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 760,
                            "Table 7. Options (continued)");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "Name");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720, "Value");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 720, "Unit");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "Gamma");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 702, "3");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 702, "s");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "Delta");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 684, "4");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 380, 684, "s");
                });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).filteredOn(block -> block.kind() == PdfBlockKind.TABLE).hasSize(1);
        PdfBlock table = blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.TABLE)
                .findFirst()
                .orElseThrow();
        assertThat(table.pageFrom()).isEqualTo(1);
        assertThat(table.pageTo()).isEqualTo(2);
        assertThat(table.text())
                .contains("Alpha")
                .contains("Gamma")
                .doesNotContain("continued");
        assertThat(table.text().lines().filter(line -> line.contains("Name")).count())
                .isEqualTo(1);
        assertThat(blocks).filteredOn(block -> block.kind() == PdfBlockKind.CAPTION)
                .extracting(PdfBlock::text)
                .containsExactly("Table 7. Options");
    }

    @Test
    void keepsUncertainRaggedPdfTextOutOfTables() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720,
                    "The first line mentions alpha and beta but is ordinary prose.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702,
                    "The second line also stays prose and has no columns at all.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.TABLE);
    }

    @Test
    void keepsMonospacedCodeAsOneBlock() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720,
                    "The following query demonstrates the code block:");
            text(page, Standard14Fonts.FontName.COURIER, 9, 64, 690, "SELECT id, name");
            text(page, Standard14Fonts.FontName.COURIER, 9, 64, 678, "  FROM employee");
            text(page, Standard14Fonts.FontName.COURIER, 9, 64, 666, " WHERE id > 10;");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).filteredOn(block -> block.kind() == PdfBlockKind.CODE).hasSize(1);
        PdfBlock code = blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.CODE)
                .findFirst()
                .orElseThrow();
        assertThat(code.text())
                .contains("SELECT id, name")
                .contains("FROM employee")
                .contains("WHERE id > 10;")
                .contains("\n");
    }

    @Test
    void mergesWrappedLargeBoldHeading() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 16, 50, 720,
                    "A Very Long Multi Line Heading That Wraps Across");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 16, 50, 702,
                    "Two Visual Lines");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 660,
                    "Body text after the heading establishes the body font size and the text column width "
                            + "for the fixture.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).filteredOn(block -> block.kind() == PdfBlockKind.HEADING).hasSize(1);
        PdfBlock heading = blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.HEADING)
                .findFirst()
                .orElseThrow();
        assertThat(heading.text()).isEqualTo(
                "A Very Long Multi Line Heading That Wraps Across Two Visual Lines");
        assertThat(blocks).extracting(PdfBlock::kind)
                .containsExactly(PdfBlockKind.HEADING, PdfBlockKind.PROSE);
    }

    @Test
    void groupsListItemsAndTheirIndentedContinuations() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720,
                    "\u2022 First item that starts here");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 62, 708,
                    "and continues on an indented line.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "2. Second item");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666, "\u2022 Third item");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 620,
                    "Plain prose after the list stays outside the list block.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).filteredOn(block -> block.kind() == PdfBlockKind.LIST).hasSize(1);
        PdfBlock list = blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.LIST)
                .findFirst()
                .orElseThrow();
        assertThat(list.text())
                .contains("- First item that starts here and continues on an indented line.")
                .contains("- Second item")
                .contains("- Third item")
                .doesNotContain("Plain prose");
        assertThat(blocks.get(blocks.indexOf(list) + 1).kind()).isEqualTo(PdfBlockKind.PROSE);
    }

    @Test
    void joinsWrappedProseAndSplitsAtParagraphGap() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 12, 50, 720,
                    "The quick brown fox jumps over the lazy dog and");
            text(page, Standard14Fonts.FontName.HELVETICA, 12, 50, 702,
                    "continues on the next visual line of the paragraph.");
            text(page, Standard14Fonts.FontName.HELVETICA, 12, 50, 654,
                    "A new paragraph begins after a clearly larger vertical gap.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).filteredOn(block -> block.kind() == PdfBlockKind.PROSE).hasSize(2);
        assertThat(blocks.get(0).text())
                .isEqualTo("The quick brown fox jumps over the lazy dog and "
                        + "continues on the next visual line of the paragraph.")
                .doesNotContain("\n");
        assertThat(blocks.get(1).text())
                .isEqualTo("A new paragraph begins after a clearly larger vertical gap.");
    }

    @Test
    void keepsPageNumbersAndVerticalPositions() throws IOException {
        byte[] pdf = pdf(
                page -> {
                    text(page, Standard14Fonts.FontName.HELVETICA, 12, 60, 700, "Page one first line");
                    text(page, Standard14Fonts.FontName.HELVETICA, 12, 60, 682, "Page one second line");
                },
                page -> text(page, Standard14Fonts.FontName.HELVETICA, 12, 60, 720, "Page two line"));

        List<PdfPage> pages = extractor.extract(pdf);

        assertThat(pages).hasSize(2);
        assertThat(pages).extracting(PdfPage::page).containsExactly(1, 2);
        assertThat(pages.get(0).lines()).hasSize(2);
        assertThat(pages.get(0).lines()).allSatisfy(line -> {
            assertThat(line.page()).isEqualTo(1);
            assertThat(line.x()).isBetween(58f, 62f);
            assertThat(line.y()).isGreaterThan(0f);
        });
        PdfLine first = pages.get(0).lines().get(0);
        PdfLine second = pages.get(0).lines().get(1);
        assertThat(second.y()).isGreaterThan(first.y());
        assertThat(first.text()).isEqualTo("Page one first line");
        assertThat(pages.get(1).lines()).allSatisfy(line -> assertThat(line.page()).isEqualTo(2));
    }

    @Test
    void keepsPageNumbersWhenPdfBoxSkipsBlankPages() throws IOException {
        byte[] pdf;
        try (PDDocument document = new PDDocument()) {
            PDPage first = new PDPage(PDRectangle.A4);
            document.addPage(first);
            try (PDPageContentStream content = new PDPageContentStream(document, first)) {
                text(content, Standard14Fonts.FontName.HELVETICA, 12, 60, 700, "First page text");
            }
            document.addPage(new PDPage(PDRectangle.A4));
            PDPage third = new PDPage(PDRectangle.A4);
            document.addPage(third);
            try (PDPageContentStream content = new PDPageContentStream(document, third)) {
                text(content, Standard14Fonts.FontName.HELVETICA, 12, 60, 700, "Third page text");
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            pdf = out.toByteArray();
        }

        List<PdfPage> pages = extractor.extract(pdf);

        assertThat(pages).extracting(PdfPage::page).containsExactly(1, 3);
        assertThat(pages.get(0).lines()).anyMatch(line -> line.text().contains("First page"));
        assertThat(pages.get(1).lines()).anyMatch(line -> line.text().contains("Third page"));
    }

    @Test
    void keepsIndentedRightColumnParagraphOutOfTheLeftColumn() throws IOException {
        // Reproduces the page-477 pattern: the right column indents most of its
        // paragraphs to x=343.2, while bullets and one paragraph start at x=312.
        // Picking the most frequent start (343.2) splits "The environmental ..."
        // into "The en" + "vironmental ..." and detaches part of the line from
        // the left column's flow.
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 760,
                    "The requested operation is not performed. An");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 742,
                    "SQLCODE -911, -913, or -923 is issued, and/or");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 724,
                    "message DSNT501I is issued.");

            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 706,
                    "\u2022 SVC dump (or system dump), taken to SYS1.DUMPxx");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 688,
                    "\u2022 A listing of the SYS1.LOGREC data set, obtained by");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 670,
                    "\u2022 Listing of the IRLM procedure.");

            // The right column continues "environmental" at its indent. The
            // glyph boundary sits exactly on the indent, so a gutter placed at
            // the indent detaches "The en" without any glyph crossing the cut.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 652, "The en");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 343.2f, 652,
                    "vironmental descriptor manager (EDM) function");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 343.2f, 634,
                    "of the data manager subcomponent did not have");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 343.2f, 616,
                    "enough storage in its pool or data space to");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 343.2f, 598,
                    "retrieve the object. The object is either");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 343.2f, 580,
                    "a database descriptor (DBD) or a skeleton");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 343.2f, 562,
                    "cursor table (SKCT).");

            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 520,
                    "LEFT merged line one.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 343.2f, 520,
                    "RIGHT merged line one.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 502,
                    "LEFT merged line two.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 343.2f, 502,
                    "RIGHT merged line two.");
        });

        List<PdfLine> lines = extractor.extract(pdf).get(0).lines();
        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(lines).extracting(PdfLine::text)
                .contains("The environmental descriptor manager (EDM) function")
                .contains("\u2022 SVC dump (or system dump), taken to SYS1.DUMPxx")
                .noneMatch(text -> text.startsWith("vironmental"))
                .noneMatch(text -> text.equals("The en"))
                .noneMatch(text -> text.equals("\u2022 SVC"));
        assertThat(blocks).extracting(PdfBlock::text)
                .noneMatch(text -> text.contains("The en "))
                .anyMatch(text -> text.contains(
                        "The environmental descriptor manager (EDM) function"));
    }

    @Test
    void keepsIndentedRightColumnParagraphOnRealCodesbookPage() throws IOException {
        Path realPdf = Path.of("data/ibm/zos/db2z_12_codesbook.pdf");
        assumeTrue(Files.isRegularFile(realPdf),
                "Db2 z/OS codes book PDF not available");

        // Page 477 fused "An" from the left column with "The en" from the
        // right column; chunk 378854 contained "An The en SQLCODE -911 ...".
        List<PdfPage> pages;
        try (PDDocument document = Loader.loadPDF(realPdf.toFile())) {
            pages = extractor.extract(document, 477, 477);
        }

        assertThat(pages).hasSize(1);
        List<PdfLine> lines = pages.get(0).lines();
        assertThat(lines).extracting(PdfLine::text)
                .anyMatch(text -> text.contains(
                        "The environmental descriptor manager (EDM) function"))
                .noneMatch(text -> text.startsWith("vironmental"))
                .noneMatch(text -> text.equals("The en"));

        List<PdfBlock> blocks = extractor.classify(pages);
        assertThat(blocks).extracting(PdfBlock::text)
                .noneMatch(text -> text.contains("An The en"))
                .anyMatch(text -> text.contains(
                        "The environmental descriptor manager (EDM) function"));
    }

    @Test
    void extractsLockTablePageFromRealPdf() throws IOException {
        Path realPdf = Path.of("data/ibm/db2/db2_sql_reference_115.pdf");
        assumeTrue(Files.isRegularFile(realPdf), "IBM Db2 SQL Reference PDF not available");

        // The LOCK TABLE section starts on PDF page 1764 in this edition.
        List<PdfPage> pages;
        try (PDDocument document = Loader.loadPDF(realPdf.toFile())) {
            pages = extractor.extract(document, 1764, 1764);
        }

        assertThat(pages).hasSize(1);
        assertThat(pages.get(0).page()).isEqualTo(1764);
        assertThat(pages.get(0).lines()).isNotEmpty();

        List<PdfBlock> blocks = extractor.classify(pages);
        assertThat(blocks).isNotEmpty();
        assertThat(blocks).anyMatch(block -> block.kind() == PdfBlockKind.HEADING
                && block.text().contains("LOCK TABLE"));
        assertThat(blocks).anyMatch(block -> block.kind() == PdfBlockKind.CODE
                || block.kind() == PdfBlockKind.TABLE);
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    @FunctionalInterface
    private interface PagePainter {
        void paint(PDPageContentStream content) throws IOException;
    }

    private static byte[] pdf(PagePainter... painters) throws IOException {
        try (PDDocument document = new PDDocument()) {
            for (PagePainter painter : painters) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    painter.paint(content);
                }
            }
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private static void text(PDPageContentStream content, Standard14Fonts.FontName fontName,
                             float fontSize, float x, float y, String value) throws IOException {
        PDType1Font font = new PDType1Font(fontName);
        content.beginText();
        content.setFont(font, fontSize);
        content.newLineAtOffset(x, y);
        content.showText(value);
        content.endText();
    }
}
