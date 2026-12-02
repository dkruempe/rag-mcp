package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import io.github.dkruempe.kb.domain.norm.InlineSpans;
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
        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).text())
                .contains("-803")
                .contains("IS INVALID BECAUSE THE INDEX")
                .contains("CONSTRAINS COLUMNS OF THE TABLE");
    }

    @Test
    void keepsSingleLineCatalogueEntryTitleWhole() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 720,
                    "-917            BIND PACKAGE FAILED");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 690,
                    "The bind fails and the package is not created.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).text()).isEqualTo("-917 BIND PACKAGE FAILED");
        assertThat(blocks.get(1).kind()).isEqualTo(PdfBlockKind.PROSE);
        assertThat(blocks.get(1).text())
                .isEqualTo("The bind fails and the package is not created.");
    }

    @Test
    void keepsSixLineCatalogueEntryTitleWhole() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 760,
                    "-803            AN INSERTED OR UPDATED VALUE");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 748,
                    "IS INVALID BECAUSE THE INDEX");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 736,
                    "IN INDEX SPACE indexspace-name");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 724,
                    "CONSTRAINS COLUMNS OF THE");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 712,
                    "TABLE SO NO TWO ROWS CAN");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 700,
                    "CONTAIN DUPLICATE VALUES");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 12, 50, 670,
                    "Explanation");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 640,
                    "The table is the object of the insert or update.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).text())
                .isEqualTo("-803 AN INSERTED OR UPDATED VALUE IS INVALID BECAUSE THE INDEX "
                        + "IN INDEX SPACE indexspace-name CONSTRAINS COLUMNS OF THE TABLE SO NO "
                        + "TWO ROWS CAN CONTAIN DUPLICATE VALUES")
                .doesNotContain("\n");
        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.TABLE);
    }

    @Test
    void keepsCatalogueTitleStartingWithLowercasePlaceholders() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 720,
                    "-396            object-type object-name");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 708,
                    "ATTEMPTED TO EXECUTE AN SQL");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 696,
                    "STATEMENT DURING FINAL CALL");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 660,
                    "A user-defined function invoked the statement.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).text())
                .isEqualTo("-396 object-type object-name ATTEMPTED TO EXECUTE AN SQL "
                        + "STATEMENT DURING FINAL CALL");
    }

    @Test
    void keepsSentenceCaseCatalogueTitleAcrossLines() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 720,
                    "-20276          The XML namespace prefix xml-");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 708,
                    "namespace-prefix is not valid.");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 696,
                    "Reason code = reason-code");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 12, 50, 660,
                    "Explanation");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 630,
                    "The XML namespace prefix violates the constraint.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).text())
                .isEqualTo("-20276 The XML namespace prefix xml- namespace-prefix is not valid. "
                        + "Reason code = reason-code");
    }

    @Test
    void mergesCatalogueTitleAcrossAPageBreak() throws IOException {
        byte[] pdf = pdf(
                page -> {
                    text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 720,
                            "-115           A PREDICATE IS INVALID");
                    text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 708,
                            "BECAUSE THE COMPARISON");
                    text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 696,
                            "OPERATOR operator IS FOLLOWED");
                    text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 684,
                            "BY A PARENTHESIZED LIST OR");
                },
                page -> {
                    text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 760,
                            "BY ANY OR ALL WITHOUT A");
                    text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 748,
                            "SUBQUERY");
                    text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 12, 50, 710,
                            "Explanation");
                    text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 680,
                            "A simple comparison must not be followed by a list of items.");
                });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).text())
                .contains("BY A PARENTHESIZED LIST OR")
                .contains("BY ANY OR ALL WITHOUT A SUBQUERY");
        assertThat(blocks.get(0).pageFrom()).isEqualTo(1);
        assertThat(blocks.get(0).pageTo()).isEqualTo(2);
    }

    @Test
    void keepsBoldProseRunWithoutCodePrefixOutOfCatalogueEntries() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 720,
                    "A BOLD MESSAGE THAT IS NOT A CODE ENTRY");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 708,
                    "AND CONTINUES ON ANOTHER BOLD LINE");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 90, 696,
                    "WITHOUT A NEGATIVE SQL CODE");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 660,
                    "Regular explanation text follows the message.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.PROSE);
        assertThat(blocks.get(0).text())
                .contains("A BOLD MESSAGE THAT IS NOT A CODE ENTRY")
                .contains("WITHOUT A NEGATIVE SQL CODE");
    }

    @Test
    void keepsBoldCodeTableRowsOutOfCatalogueEntries() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 720, "Code");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 220, 720, "Meaning");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 380, 720, "Class");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 702,
                    "-801 COLUMN");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 220, 702,
                    "UNDEFINED");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 380, 702, "42");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 684,
                    "-802 COLUMN");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 220, 684,
                    "AMBIGUOUS");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 380, 684, "42");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.TABLE);
        assertThat(blocks.get(0).text()).contains("-801").contains("-802");
    }

    @Test
    void keepsTwoColumnBoldCodeTableOutOfCatalogueEntries() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 720,
                    "-801 COLUMN");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 220, 720, "UNDEFINED");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 702,
                    "-802 COLUMN");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 220, 702, "UNDEFINED");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 50, 684,
                    "-803 COLUMN");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 220, 684, "UNDEFINED");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).kind()).isEqualTo(PdfBlockKind.TABLE);
        assertThat(blocks.get(0).text())
                .contains("-801")
                .contains("-802")
                .contains("-803");
    }

    @Test
    void rejectsCatalogueEntryStartLineBeyondTheTitleCap() {
        String overlong = "-917 " + "A".repeat(410);
        PdfPage page = new PdfPage(1, List.of(
                new PdfLine(overlong, 50, 720, 300, 10f, true, false, 1),
                new PdfLine("Regular body text follows the overlong bold title line.",
                        50, 690, 300, 10f, false, false, 1)));

        List<PdfBlock> blocks = extractor.classify(List.of(page));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.CATALOG_ENTRY);
        assertThat(blocks.get(0).text()).contains("-917").contains("AAA");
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
    void mergesWrappedHeadingWithTwoWordSecondLine() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 16, 50, 720,
                    "A Long Section Title That Ends With");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 16, 50, 702,
                    "Setup Guide");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 660,
                    "Body text after the heading establishes the body font size and the text column width "
                            + "for the fixture.");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).filteredOn(block -> block.kind() == PdfBlockKind.HEADING)
                .singleElement()
                .extracting(PdfBlock::text)
                .isEqualTo("A Long Section Title That Ends With Setup Guide");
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
        Path realPdf = dataRoot().resolve("zos/db2z_12_codesbook.pdf");
        requirePdf(realPdf);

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
    void keepsJustifiedErrorCodeColumnsAndFooterOutOfTheGutter() throws IOException {
        // Reproduces page 142 of the z/OS codes book: two error entries share
        // baselines, the left column is justified close to the gutter, one
        // right-column glyph starts at 311.99 instead of 312, and the running
        // footer reaches into the gutter band at x=306..310.
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 760,
                    "SQLSTATE");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 742,
                    "-501 THE CURSOR IDENTIFIED IN A FETCH OR");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 54, 724,
                    "CLOSE STATEMENT IS NOT OPEN");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 736,
                    "-502 THE CURSOR IDENTIFIED IN AN");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 312, 718,
                    "OPEN STATEMENT IS ALREADY OPEN");

            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 54, 706,
                    "Explanation");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 688,
                    "The application program attempted either to fetch");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 670,
                    "using a cursor or to close a cursor at a time when");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 700,
                    "Explanation");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 682,
                    "The application program attempted to execute an");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 664,
                    "OPEN statement for a cursor that was already open.");

            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 54, 652,
                    "System action");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 634,
                    "The statement cannot be processed.");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 312, 646,
                    "System action");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 628,
                    "The statement cannot be processed. No data was updated.");

            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 54, 616,
                    "Programmer response");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 598,
                    "Correct the logic of the application program to");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 580,
                    "ensure that it does not attempt to execute an");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 562,
                    "OPEN statement for a cursor that is already open.");
            text(page, Standard14Fonts.FontName.HELVETICA_BOLD, 10, 312, 610,
                    "Programmer response");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 592,
                    "Correct the application program so that the column");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 580,
                    "is identified in the FOR UPDATE clause.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 562,
                    "No data was updated in the object table.");

            // Right-column-only rows for the next entry; one line starts a
            // hundredth of a point left of the gutter (PDFBox rounding).
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 502,
                    "-503 THE TABLE IDENTIFIED IN THE UPDATE");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 484,
                    "OR DELETE STATEMENT IS NOT THE SAME TABLE");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 312, 448,
                    "Explanation");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 311.99f, 472,
                    "-904 RESOURCE UNAVAILABLE");

            // Running footer; its ink reaches x=306..310, inside the gutter.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 54, 40,
                    "132  Db2 12 for z/OS: Codes (Last updated: 2026-03-31)");
        });

        List<PdfLine> lines = extractor.extract(pdf).get(0).lines();
        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(lines).extracting(PdfLine::text)
                .contains("System action")
                .contains("-503 THE TABLE IDENTIFIED IN THE UPDATE")
                .noneMatch(text -> text.matches(".*[a-z] (?:System action|Programmer response"
                        + "|Explanation).*"))
                .noneMatch(text -> text.contains("does not attempt to execute an is identified"));
        assertThat(blocks).extracting(PdfBlock::text)
                .noneMatch(text -> text.matches("(?s).*[a-z] (?:System action|Programmer response"
                        + "|Explanation).*"))
                .noneMatch(text -> text.contains("does not attempt to execute an is identified"))
                .anyMatch(text -> text.contains(
                        "ensure that it does not attempt to execute an OPEN statement "
                                + "for a cursor that is already open."))
                .anyMatch(text -> text.contains(
                        "Correct the application program so that the column is identified "
                                + "in the FOR UPDATE clause."));
    }

    @Test
    void readsDenseTwoColumnPageWithNarrowGutterColumnWise() throws IOException {
        // Page 223 of the z/OS codes book justifies the left column to within
        // 5 pt of the right column and puts a two-glyph code label in that
        // gutter. The old 6 pt gate rejected the page and read it row by row,
        // which produced "An ARRAY SQLTYPE ... SQLDA. • The collection-id ...".
        String[] leftLines = {
                "The value of the 7th byte of SQLDAID is not",
                "consistent with the data types contained in the",
                "SQLDA. The SQLDA contains a LOB type host",
                "SQLDA. The SQLDA contains a LOB type host variable",
        };
        PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
        float longest = font.getStringWidth(leftLines[3]) / 1000f * 10f;
        float rightX = 50f + longest + 5f;
        float labelX = rightX - 5f - font.getStringWidth("02") / 1000f * 10f;

        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 760, leftLines[0]);
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 742, leftLines[1]);
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 724, leftLines[2]);
            // Only this line reaches into the narrow gutter; the others stop
            // well before it, which is the column evidence the gates need.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 706, leftLines[3]);
            // Two-glyph code label: it ends where the long left line ends and
            // sits on its own baseline, like the label on the real page.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, labelX, 634, "02");

            text(page, Standard14Fonts.FontName.HELVETICA, 10, rightX, 688,
                    "RIGHT first line of the next error.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, rightX, 670,
                    "RIGHT second line of the next error.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, rightX, 652,
                    "RIGHT third line of the next error.");

            // Shared baselines: the old extractor fused these pairs.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 620,
                    "LEFT merged line one.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, rightX, 620,
                    "RIGHT merged line one.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 602,
                    "LEFT merged line two.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, rightX, 602,
                    "RIGHT merged line two.");
        });

        List<PdfLine> lines = extractor.extract(pdf).get(0).lines();

        assertThat(lines).extracting(PdfLine::text).containsExactly(
                leftLines[0],
                leftLines[1],
                leftLines[2],
                leftLines[3],
                "02",
                "LEFT merged line one.",
                "LEFT merged line two.",
                "RIGHT first line of the next error.",
                "RIGHT second line of the next error.",
                "RIGHT third line of the next error.",
                "RIGHT merged line one.",
                "RIGHT merged line two.");
        assertThat(lines).allSatisfy(line -> assertThat(line.text())
                .satisfies(text -> assertThat(text.contains("LEFT") && text.contains("RIGHT"))
                        .as("fused row: %s", text)
                        .isFalse()));
    }

    @Test
    void splitsJustifiedErrorCodeColumnsOnRealCodesbookPage() throws IOException {
        Path realPdf = dataRoot().resolve("zos/db2z_12_codesbook.pdf");
        requirePdf(realPdf);

        // Page 142 produced chunk 413844 (normalized lines 6272-6301):
        // "Correct the logic ... to ensure System action that it does not ...".
        // The three labels Explanation / System action / Programmer response are
        // rows inside each page column, not table columns.
        List<PdfPage> pages;
        try (PDDocument document = Loader.loadPDF(realPdf.toFile())) {
            pages = extractor.extract(document, 142, 142);
        }

        assertThat(pages).hasSize(1);
        List<PdfBlock> blocks = extractor.classify(pages);
        assertThat(blocks).extracting(PdfBlock::text)
                .noneMatch(text -> text.matches("(?s).*[a-z] System action.*"))
                .noneMatch(text -> text.contains("ensure System action"))
                .noneMatch(text -> text.contains("Explanation The statement"))
                .anyMatch(text -> text.contains(
                        "The application program attempted to execute an OPEN statement "
                                + "for a cursor that was already open."))
                .anyMatch(text -> text.contains("The statement cannot be processed."));
        assertThat(pages.get(0).lines()).extracting(PdfLine::text)
                .anyMatch(text -> text.contains("-502")
                        && text.contains("THE CURSOR IDENTIFIED IN AN"));
    }

    @Test
    void extractsLockTablePageFromRealPdf() throws IOException {
        Path realPdf = dataRoot().resolve("db2/db2_sql_reference_115.pdf");
        requirePdf(realPdf);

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

    @Test
    void recognisesItalicFontNames() {
        assertThat(PdfLayoutExtractor.isItalicFont("TimesNewRomanPS-ItalicMT")).isTrue();
        assertThat(PdfLayoutExtractor.isItalicFont("Helvetica-Oblique")).isTrue();
        assertThat(PdfLayoutExtractor.isItalicFont("Arial-BoldItalicMT")).isTrue();
        assertThat(PdfLayoutExtractor.isItalicFont("Helvetica")).isFalse();
        assertThat(PdfLayoutExtractor.isItalicFont("Courier-Bold")).isFalse();
        assertThat(PdfLayoutExtractor.isItalicFont(null)).isFalse();
    }

    @Test
    void capturesBoldItalicAndMonospacedRunsInLineOrder() throws IOException {
        byte[] pdf = pdf(page -> {
            float size = 10f;
            float x = 50f;
            x = run(page, Standard14Fonts.FontName.HELVETICA, size, x, 720f, "Normal ");
            x = run(page, Standard14Fonts.FontName.HELVETICA_BOLD, size, x, 720f, "bold ");
            x = run(page, Standard14Fonts.FontName.HELVETICA_OBLIQUE, size, x, 720f,
                    "italic ");
            run(page, Standard14Fonts.FontName.COURIER, size, x, 720f, "code");
        });

        PdfLine line = extractor.extract(pdf).get(0).lines().get(0);

        assertThat(line.text()).isEqualTo("Normal bold italic code");
        assertThat(InlineSpans.text(line.spans())).isEqualTo(line.text());
        assertThat(line.bold()).isFalse();
        assertThat(line.italic()).isFalse();
        assertThat(line.monospaced()).isFalse();
        assertThat(line.spans())
                .anyMatch(span -> span.bold() && span.text().contains("bold"))
                .anyMatch(span -> span.italic() && span.text().contains("italic"))
                .anyMatch(span -> span.monospaced() && span.text().contains("code"));

        PdfBlock prose = extractor.extractBlocks(pdf).stream()
                .filter(block -> block.kind() == PdfBlockKind.PROSE)
                .findFirst()
                .orElseThrow();
        assertThat(prose.text()).isEqualTo("Normal bold italic code");
        assertThat(InlineSpans.text(prose.spans())).isEqualTo(prose.text());
        assertThat(prose.spans())
                .anyMatch(span -> span.bold() && span.text().contains("bold"))
                .anyMatch(span -> span.italic() && span.text().contains("italic"))
                .anyMatch(span -> span.monospaced() && span.text().contains("code"));
        assertThat(prose.spans()).anyMatch(InlineSpan::styled);
    }

    @Test
    void splitsNarrowLeftSidebarFromMainProseColumn() throws IOException {
        String[] mainProse = {
                "The normal end parameter indicates what to do with the data set.",
                "The JCL disposition decides what happens when the current job step ends.",
                "Several concurrent jobs can share access while they are running on the system.",
                "Each job step can request the data sets and programs that it needs.",
                "The disposition decides whether the data set is kept or deleted.",
        };
        byte[] pdf = pdf(page -> {
            // Baseline-only sidebar labels establish the shared left edge.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 580, "Job step:");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 562, "The JCL");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 544, "control");
            // Fused rows: sidebar label and main text share a baseline, the
            // exact page-271 defect shape.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 700, "Job step:");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 700, mainProse[0]);
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 680, "The JCL");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 680, mainProse[1]);
            // Main-column-only prose lines.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 650, mainProse[2]);
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 632, mainProse[3]);
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 614, mainProse[4]);
        });

        List<PdfLine> lines = extractor.extract(pdf).get(0).lines();
        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(lines).extracting(PdfLine::text)
                .contains("Job step:", "The JCL", "control")
                .anyMatch(text -> text.startsWith("The normal end parameter indicates"))
                .noneMatch(text -> text.contains("Job step: The normal end parameter"));
        assertThat(blocks).extracting(PdfBlock::text)
                .noneMatch(text -> text.contains("Job step:")
                        && text.contains("The normal end parameter"));
    }

    @Test
    void keepsSingleColumnWithLeftHeadingOutOfSideColumnSplit() throws IOException {
        byte[] pdf = pdf(page -> {
            // A short heading and footer start left of the main column but are
            // not a sidebar: they do not form a column of their own.
            text(page, Standard14Fonts.FontName.HELVETICA, 12, 50, 760,
                    "6.3 Data set disposition");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 740, "247");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 700,
                    "The normal end parameter indicates what to do with the data set.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 682,
                    "The JCL disposition decides what happens when the current job step ends.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 664,
                    "Several concurrent jobs can share access while they are running.");
        });

        List<PdfLine> lines = extractor.extract(pdf).get(0).lines();

        assertThat(lines).extracting(PdfLine::text).containsExactly(
                "6.3 Data set disposition",
                "247",
                "The normal end parameter indicates what to do with the data set.",
                "The JCL disposition decides what happens when the current job step ends.",
                "Several concurrent jobs can share access while they are running.");
    }

    @Test
    void keepsTrueSideGutterWhenMainColumnHasIndentedParagraph() throws IOException {
        byte[] pdf = pdf(page -> {
            // Sidebar labels. "operations" ends 3.3 pt before the true gutter
            // at x=120, below the primary 4 pt gate.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 560, "Job step:");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 542, "The JCL");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 524, "operations");
            // Fused rows supply the full-width band evidence.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 700, "Job step:");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 700,
                    "The normal end parameter indicates what to do with the data set.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 680, "The JCL");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 680,
                    "The JCL disposition decides what happens when the job step ends.");
            // Page-80 shape: the first paragraph is indented 6 pt into the
            // main column. Picking that indent as the gutter cuts the first
            // glyph off every line that still starts at x=120.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 126, 650,
                    "Attention: Prior to the current storage addressing scheme z/OS used");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 632,
                    "The system administrators can assign dedicated processors to specific LPARs.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 614,
                    "Each job step can request the data sets and programs that it needs.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 596,
                    "The job scheduler can start the next step when this one finishes.");
        });

        List<PdfLine> lines = extractor.extract(pdf).get(0).lines();

        assertThat(lines).extracting(PdfLine::text)
                .contains("operations")
                .anyMatch(text -> text.startsWith("The normal end parameter"))
                .anyMatch(text -> text.startsWith("The system administrators can assign"))
                .anyMatch(text -> text.startsWith("Attention: Prior"))
                .noneMatch(text -> text.equals("T"))
                .noneMatch(text -> text.startsWith("he system administrators"));
    }

    @Test
    void keepsFullWidthHeadingWholeOnSideColumnPage() throws IOException {
        byte[] pdf = pdf(page -> {
            // Full-width heading starts at the page margin, left of the
            // sidebar edge (x=70), and reaches across the gutter (x=120).
            // Its word gap sits left of the gutter, so no glyph crosses it.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 68, 760, "Section");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 760,
                    "heading continues across");
            // Sidebar labels.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 560, "Job step:");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 542, "The JCL");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 524, "control");
            // Fused rows and main prose.
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 700, "Job step:");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 700,
                    "The normal end parameter indicates what to do with the data set.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 70, 680, "The JCL");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 680,
                    "The JCL disposition decides what happens when the job step ends.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 650,
                    "Several concurrent jobs can share access while they are running.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 632,
                    "Each job step can request the data sets and programs that it needs.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 120, 614,
                    "The job scheduler can start the next step when this one finishes.");
        });

        List<PdfLine> lines = extractor.extract(pdf).get(0).lines();

        assertThat(lines).extracting(PdfLine::text)
                .contains("Job step:")
                .anyMatch(text -> text.startsWith("The normal end parameter"))
                .anyMatch(text -> text.contains("Section")
                        && text.contains("heading continues across"))
                .noneMatch(text -> text.equals("Section"));
    }

    @Test
    void splitsSideColumnOnRealZosBasicsPage271() throws IOException {
        Path realPdf = dataRoot().resolve("zos/zos_basics.pdf");
        requirePdf(realPdf);

        List<PdfPage> pages;
        try (PDDocument document = Loader.loadPDF(realPdf.toFile())) {
            pages = extractor.extract(document, 271, 271);
        }
        assertThat(pages).hasSize(1);
        List<PdfLine> lines = pages.get(0).lines();
        List<String> texts = lines.stream().map(PdfLine::text).toList();

        assertThat(texts)
                .as("sidebar label must be its own line")
                .contains("Job step:", "The JCL");
        assertThat(texts)
                .as("main column must start on its own line")
                .anyMatch(text -> text.startsWith("The normal end parameter"));
        String normalized = TextNormalizer.normalizeProse(String.join(" ", texts));
        assertThat(normalized)
                .doesNotContain("(the The JCL");
        assertThat(texts)
                .noneMatch(text -> text.matches("Job step:\\s+The normal end parameter.*"));

        assertThat(extractor.classify(pages)).extracting(PdfBlock::text)
                .noneMatch(text -> text.contains("Job step: The normal end parameter"))
                .noneMatch(text -> text.contains("(the The JCL"));
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private static final String DEFAULT_DATA_DIR = "data/ibm";

    private static Path dataRoot() {
        String configured = System.getProperty("kb.audit.data-dir");
        return Path.of(configured == null || configured.isBlank()
                ? DEFAULT_DATA_DIR
                : configured.strip());
    }

    /**
     * Skips in the normal suite but fails when the opt-in audit flag is set:
     * a missing corpus must not silently downgrade the audit to a green skip.
     */
    private static void requirePdf(Path pdf) {
        if (Boolean.parseBoolean(System.getProperty("kb.audit.pdf", "false"))) {
            assertThat(Files.isRegularFile(pdf))
                    .as("PDF not available: %s (set -Dkb.audit.data-dir)", pdf)
                    .isTrue();
        } else {
            assumeTrue(Files.isRegularFile(pdf), "PDF not available: " + pdf);
        }
    }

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

    /** Draws one run and returns the x position where the next run can start. */
    private static float run(PDPageContentStream content, Standard14Fonts.FontName fontName,
                             float fontSize, float x, float y, String value) throws IOException {
        PDType1Font font = new PDType1Font(fontName);
        content.beginText();
        content.setFont(font, fontSize);
        content.newLineAtOffset(x, y);
        content.showText(value);
        content.endText();
        return x + font.getStringWidth(value) / 1000f * fontSize;
    }

    @Test
    void recognisesTwoColumnKeyValueTableFromExactCellGeometry() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "FCT");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720, "NO");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "FCQRONLY");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 702, "YES");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "FEPI");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 684, "NO");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666, "INTTR");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 666, "ON");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        PdfBlock table = blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.TABLE)
                .findFirst()
                .orElseThrow(() -> new AssertionError("two-column table not recognised: " + blocks));
        assertThat(table.text())
                .contains("FCT")
                .contains("FCQRONLY")
                .contains("YES")
                .contains("INTTR");
    }

    @Test
    void recognisesTwoColumnTableWithLooseRowPitch() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "PAGEHT");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720, "x of PAGESIZE(x,y)");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 617, "PAGEWD");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 617, "y of PAGESIZE(x,y)");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 514, "DEFPAGEHT");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 514, "x of PAGESIZE(x,y)");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 411, "DEFPAGEWD");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 411, "y of PAGESIZE(x,y)");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).anySatisfy(block -> {
            if (block.kind() != PdfBlockKind.TABLE) {
                return;
            }
            assertThat(block.text())
                    .contains("PAGEHT")
                    .contains("DEFPAGEWD")
                    .contains("PAGESIZE");
        });
    }

    @Test
    void recognisesSymbolMatrixWithGlyphSpaceSeparator() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "B-AND  X");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "B-NOT  X");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "B-OR  X");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666, "B-XOR  X");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 648, "BASED  X");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 630, "BASIS  X");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).anySatisfy(block -> {
            if (block.kind() != PdfBlockKind.TABLE) {
                return;
            }
            assertThat(block.text())
                    .contains("B-AND")
                    .contains("BASIS");
        });
    }

    @Test
    void joinsCellsWrappedOntoTheNextVisualRow() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720,
                    "FCM_TQ_SEND_WAITS_TOTA");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 260, 720,
                    "xs:nonNegativeInteg");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "L");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 260, 702, "er");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684,
                    "POST_THRESHOLD_SORTS");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 260, 684, "xs:long");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666,
                    "POST_THRESHOLD_HASH_GRPBYS");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 260, 666, "xs:long");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        PdfBlock table = blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.TABLE)
                .findFirst()
                .orElseThrow(() -> new AssertionError("wrapped table not recognised: " + blocks));
        assertThat(table.text())
                .contains("FCM_TQ_SEND_WAITS_TOTAL")
                .contains("xs:nonNegativeInteger")
                .doesNotContain("| L | er |");
    }

    @Test
    void ignoresRunningFooterAtTheEndOfATwoColumnTable() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "Field Name");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720, "Data Type");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "SQLDBDID");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 702, "CHAR(8)");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "SQLDBCCP");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 684, "INTEGER");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666, "SQLDBCSS");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 666, "INTEGER");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 648, "SQLDBSGP");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 648, "INTEGER");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 600, "494");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 600,
                    "IBM Db2 V11.5: APIs");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).anySatisfy(block -> {
            if (block.kind() != PdfBlockKind.TABLE) {
                return;
            }
            assertThat(block.text())
                    .contains("SQLDBDID")
                    .contains("SQLDBSGP")
                    .doesNotContain("IBM Db2 V11.5");
        });
    }

    @Test
    void recognisesSymbolTableWithDistinctMarkers() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "*");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 200, 720, "Asterisk");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "/");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 200, 702, "Slant (forward slash)");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "=");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 200, 684, "Equal sign");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666, "$");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 200, 666, "Currency sign");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).anySatisfy(block -> {
            if (block.kind() != PdfBlockKind.TABLE) {
                return;
            }
            assertThat(block.text())
                    .contains("Asterisk")
                    .contains("Currency sign");
        });
    }

    @Test
    void keepsBulletListWithMarkerCellOutOfTwoColumnTables() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "-");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 100, 720,
                    "Ensuring reliability");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "-");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 100, 702,
                    "Decreasing development and operational lifecycles");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "-");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 100, 684,
                    "Making the IT environment more simple");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666, "-");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 100, 666,
                    "Being more cost effective");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.TABLE);
    }

    @Test
    void doesNotSwallowTwoColumnTableAfterLeadingProseLine() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 740,
                    "The following table lists the available parameters.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720, "FCT");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720, "NO");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702, "FCQRONLY");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 702, "YES");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684, "FEPI");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 684, "NO");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666, "INTTR");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 666, "ON");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        PdfBlock table = blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.TABLE)
                .findFirst()
                .orElseThrow(() -> new AssertionError("table swallowed by prose: " + blocks));
        assertThat(table.text()).contains("FCT").contains("FCQRONLY").contains("INTTR");
        assertThat(blocks.stream()
                .filter(block -> block.kind() == PdfBlockKind.PROSE)
                .map(PdfBlock::text))
                .noneMatch(text -> text.contains("FCQRONLY"));
    }

    @Test
    void keepsTwoColumnProseOutOfTables() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720,
                    "This first column contains a long prose sentence that is not a label");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 300, 720,
                    "and this right column also contains a long prose sentence");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702,
                    "The second line keeps explaining the previous paragraph in detail");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 300, 702,
                    "with more words that clearly belong to running text");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684,
                    "A third line of prose is still not a table row at all");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 300, 684,
                    "and the same applies to the right hand sentence");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666,
                    "Finally the fourth line continues the same argument here");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 300, 666,
                    "without any key value structure whatsoever");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.TABLE);
    }

    @Test
    void keepsTwoColumnProseFragmentsOutOfTables() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720,
                    "Alternatively, use the CONFDATA");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 300, 720,
                    "for diagnostics, use CICS dump");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702,
                    "system initialization parameter,");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 300, 702,
                    "formatting or another method to");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684,
                    "which might provide sufficient");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 300, 684,
                    "ensure that you send decrypted");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666,
                    "diagnostic information to IBM");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 300, 666,
                    "support for further analysis");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.TABLE);
    }

    @Test
    void keepsIndexRunsOutOfTwoColumnTables() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720,
                    "chaining 260");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720,
                    "exception handling 505");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702,
                    "channel 9");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 702,
                    "errors and exceptions 503");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684,
                    "debugging 629");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 684,
                    "debugging programs 501");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666,
                    "page overflow 424");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 666,
                    "page routing operations 440");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.TABLE);
    }

    @Test
    void keepsIndexWithEntryAndPageColumnOutOfTables() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 720,
                    "PUT ROUTINE 397");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 720, "542");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 702,
                    "QUERY CLIENT 398");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 702, "543");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 684,
                    "QUIESCE 399");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 684, "544");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 666,
                    "RECOVER 400");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 220, 666, "545");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).noneMatch(block -> block.kind() == PdfBlockKind.TABLE);
    }

    @Test
    void recognisesRealCicsTwoColumnParameterTable() throws IOException {
        Path pdfPath = dataRoot().resolve("cics/configuring_pdf.pdf");
        requirePdf(pdfPath);

        List<PdfPage> pages;
        try (PDDocument document = Loader.loadPDF(pdfPath.toFile())) {
            pages = extractor.extract(document, 124, 124);
        }
        List<PdfBlock> blocks = extractor.classify(pages);

        assertThat(blocks).anySatisfy(block -> {
            if (block.kind() != PdfBlockKind.TABLE) {
                return;
            }
            assertThat(block.text())
                    .contains("FCT")
                    .contains("FCQRONLY")
                    .contains("FEPI");
        });
    }

    @Test
    void classifiesSmallFontCobolSyntaxRowsAsSyntaxBlock() throws IOException {
        byte[] pdf = pdf(page -> {
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 760,
                    "The COMPUTE statement assigns the value of an arithmetic expression.");
            text(page, Standard14Fonts.FontName.HELVETICA, 10, 50, 742,
                    "With the COMPUTE statement, arithmetic operations can be combined.");
            text(page, Standard14Fonts.FontName.HELVETICA, 8, 104, 700,
                    "COMPUTE        identifier-1 = arithmetic-expression");
            text(page, Standard14Fonts.FontName.HELVETICA, 8, 104, 650,
                    "SIZE ERROR    imperative-statement-1");
            text(page, Standard14Fonts.FontName.HELVETICA, 8, 104, 614,
                    "END-COMPUTE");
        });

        List<PdfBlock> blocks = extractor.classify(extractor.extract(pdf));

        assertThat(blocks).anySatisfy(block -> {
            if (block.kind() != PdfBlockKind.SYNTAX) {
                return;
            }
            assertThat(block.text())
                    .contains("COMPUTE")
                    .contains("\nSIZE ERROR")
                    .contains("\nEND-COMPUTE");
        });
        assertThat(blocks).anyMatch(block -> block.kind() == PdfBlockKind.SYNTAX);
    }
}
