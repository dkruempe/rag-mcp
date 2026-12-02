package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDDestinationNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionURI;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.chunk.HeadingPaths;
import io.github.dkruempe.kb.ingest.chunk.StructureAwareChunker;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

class PdfOutlineParserTest {

    private static final float BODY_FONT_SIZE = 12f;

    private final PdfDocumentParser parser = new PdfDocumentParser();

    @Test
    void usesThreeLevelOutlineForHeadingPathsAndPageRanges() throws IOException {
        byte[] pdf = pdfWithOutline(
                "IBM Db2 V11.5: SQL Reference",
                pages("alpha", "beta", "gamma", "delta", "epsilon", "zeta"),
                (outline, pages) -> {
                    PDOutlineItem manual = item("SQL Reference", pages.get(0));
                    outline.addLast(manual);
                    PDOutlineItem statements = item("Statements", pages.get(0));
                    manual.addLast(statements);
                    statements.addLast(item("LOCK TABLE", pages.get(1)));
                    statements.addLast(item("LOCK ROWS", pages.get(2)));
                    manual.addLast(item("Messages", pages.get(4)));
                    outline.addLast(item("Appendix", pages.get(5)));
                });

        NormDoc doc = parse(pdf);

        assertThat(doc.sections())
                .extracting(NormSection::level, NormSection::heading, NormSection::anchor,
                        NormSection::pageFrom, NormSection::pageTo)
                .containsExactly(
                        tuple(2, "Statements", "outline-1", 1, 4),
                        tuple(3, "LOCK TABLE", "outline-2", 2, 2),
                        tuple(3, "LOCK ROWS", "outline-3", 3, 4),
                        tuple(2, "Messages", "outline-4", 5, 5),
                        tuple(1, "Appendix", "outline-5", 6, 6));

        // The level-1 title repeats the document title and is not repeated in the path.
        assertThat(HeadingPaths.compute(doc)).containsExactly(
                "IBM Db2 V11.5: SQL Reference > Statements",
                "IBM Db2 V11.5: SQL Reference > Statements > LOCK TABLE",
                "IBM Db2 V11.5: SQL Reference > Statements > LOCK ROWS",
                "IBM Db2 V11.5: SQL Reference > Messages",
                "IBM Db2 V11.5: SQL Reference > Appendix");

        assertThat(text(doc.sections().get(0))).contains("alpha");
        assertThat(text(doc.sections().get(1))).contains("beta");
        // Page 4 has no bookmark of its own and stays with the open subsection.
        assertThat(text(doc.sections().get(2))).contains("gamma").contains("delta");
        assertThat(text(doc.sections().get(3))).contains("epsilon");
        assertThat(text(doc.sections().get(4))).contains("zeta");
    }

    @Test
    void fallsBackToPageSectionsWithoutOutline() throws IOException {
        byte[] pdf = pdfWithOutline(null, pages("alpha", "beta"), (outline, pages) -> {
        });

        NormDoc doc = parse(pdf);

        assertThat(doc.sections())
                .extracting(NormSection::level, NormSection::heading, NormSection::anchor,
                        NormSection::pageFrom, NormSection::pageTo)
                .containsExactly(
                        tuple(1, "Page 1", "page-1", 1, 1),
                        tuple(1, "Page 2", "page-2", 2, 2));
    }

    @Test
    void keepsPageSectionsBeforeTheFirstBookmark() throws IOException {
        byte[] pdf = pdfWithOutline("Manual", pages("alpha", "beta", "gamma"),
                (outline, pages) -> outline.addLast(item("Chapter", pages.get(1))));

        NormDoc doc = parse(pdf);

        assertThat(doc.sections())
                .extracting(NormSection::heading, NormSection::pageFrom, NormSection::pageTo)
                .containsExactly(
                        tuple("Page 1", 1, 1),
                        tuple("Chapter", 2, 3));
        assertThat(HeadingPaths.compute(doc)).containsExactly(
                "Manual > Page 1",
                "Manual > Chapter");
    }

    @Test
    void skipsUnresolvableAndExternalDestinationsButKeepsTheirChildren() throws IOException {
        byte[] pdf = pdfWithOutline("Manual", pages("alpha", "beta", "gamma"), (outline, pages) -> {
            PDOutlineItem chapter = item("Chapter", pages.get(0));
            outline.addLast(chapter);

            PDOutlineItem broken = new PDOutlineItem();
            broken.setTitle("Broken Link");
            broken.setDestination(new PDNamedDestination("does-not-exist"));
            broken.addLast(item("Nested", pages.get(2)));
            chapter.addLast(broken);

            PDOutlineItem external = new PDOutlineItem();
            external.setTitle("External");
            PDActionURI uri = new PDActionURI();
            uri.setURI("https://example.test/manual");
            external.setAction(uri);
            chapter.addLast(external);

            chapter.addLast(item("Section", pages.get(1)));
        });

        NormDoc doc = parse(pdf);

        assertThat(doc.sections())
                .extracting(NormSection::level, NormSection::heading, NormSection::pageFrom)
                .containsExactly(
                        tuple(1, "Chapter", 1),
                        // Missing level 2 because "Broken Link" has no page: empty ancestor.
                        tuple(2, "", 3),
                        tuple(3, "Nested", 3),
                        tuple(2, "Section", 2));
        assertThat(doc.sections().get(1).blocks()).isEmpty();
        assertThat(text(doc.sections().get(2))).contains("gamma");
        assertThat(text(doc.sections().get(3))).contains("beta");
        assertThat(HeadingPaths.compute(doc).get(2)).isEqualTo("Manual > Chapter > Nested");
    }

    @Test
    void disambiguatesDuplicateTitlesByTheirPath() throws IOException {
        byte[] pdf = pdfWithOutline("Manual", pages("alpha", "beta", "gamma", "delta"),
                (outline, pages) -> {
                    PDOutlineItem alpha = item("Alpha", pages.get(0));
                    alpha.addLast(item("Notes", pages.get(0)));
                    outline.addLast(alpha);
                    PDOutlineItem beta = item("Beta", pages.get(1));
                    beta.addLast(item("Notes", pages.get(2)));
                    outline.addLast(beta);
                });

        NormDoc doc = parse(pdf);

        assertThat(HeadingPaths.compute(doc)).containsExactly(
                "Manual > Alpha",
                "Manual > Alpha > Notes",
                "Manual > Beta",
                "Manual > Beta > Notes");
        assertThat(doc.sections()).extracting(NormSection::anchor).doesNotHaveDuplicates();
    }

    @Test
    void emptyAncestorsAndScannedPagesProduceNoChunks() throws IOException {
        byte[] pdf = pdfWithOutline("Manual", pages("alpha", "beta", "gamma"), (outline, pages) -> {
            PDOutlineItem chapter = item("Chapter", pages.get(0));
            outline.addLast(chapter);
            PDOutlineItem broken = new PDOutlineItem();
            broken.setTitle("Broken Link");
            broken.setDestination(new PDNamedDestination("nope"));
            broken.addLast(item("Deep", pages.get(2)));
            chapter.addLast(broken);
        });

        NormDoc doc = parse(pdf);
        List<io.github.dkruempe.kb.ingest.ChunkDraft> chunks =
                new StructureAwareChunker(new KbProperties()).chunk(doc);

        // The empty level-2 ancestor keeps the stack but never emits a chunk.
        assertThat(chunks).extracting(io.github.dkruempe.kb.ingest.ChunkDraft::sectionOrdinal)
                .containsExactly(0, 2);
        assertThat(chunks).extracting(io.github.dkruempe.kb.ingest.ChunkDraft::headingPath)
                .containsExactly("Manual > Chapter", "Manual > Chapter > Deep");
    }

    @Test
    void keepsOutlineSectionsForScannedPagesWithoutBlocks() throws IOException {
        byte[] pdf = pdfWithOutline("Manual",
                List.of(pages("alpha").get(0), List.of("short")),
                (outline, pages) -> {
                    outline.addLast(item("Chapter", pages.get(0)));
                    outline.addLast(item("Appendix", pages.get(1)));
                });

        NormDoc doc = parse(pdf);

        assertThat(doc.sections())
                .extracting(NormSection::heading, NormSection::pageFrom, NormSection::pageTo)
                .containsExactly(
                        tuple("Chapter", 1, 1),
                        tuple("Appendix", 2, 2));
        assertThat(doc.sections().get(1).blocks()).isEmpty();
        assertThat(new StructureAwareChunker(new KbProperties()).chunk(doc)).hasSize(1);
    }

    @Test
    void normalizesOutlineTitles() {
        assertThat(PdfOutlineParser.normalizeTitle("  Chapter\u00A01  ....... 12 ")).isEqualTo("Chapter 1");
        assertThat(PdfOutlineParser.normalizeTitle("Introduction\u2026 7")).isEqualTo("Introduction");
        assertThat(PdfOutlineParser.normalizeTitle("Ｃｈａｐｔｅｒ Ｔｗｏ")).isEqualTo("Chapter Two");
        assertThat(PdfOutlineParser.normalizeTitle("  ")).isEmpty();
        assertThat(PdfOutlineParser.normalizeTitle("T".repeat(400)))
                .hasSize(PdfOutlineParser.MAX_TITLE_LENGTH);
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void boundsHostileLeaderRunTitlesWithoutBacktracking() {
        assertThat(PdfOutlineParser.normalizeTitle("Title " + ".".repeat(100_000)))
                .isEqualTo("Title");
    }

    @Test
    void resolvesGoToActionsWithNamedDestinations() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            PDPageFitDestination fit = new PDPageFitDestination();
            fit.setPage(page);
            PDDocumentNameDictionary names =
                    new PDDocumentNameDictionary(document.getDocumentCatalog());
            PDDestinationNameTreeNode destinations = new PDDestinationNameTreeNode();
            destinations.setNames(Map.of("chapter-one", fit));
            names.setDests(destinations);
            document.getDocumentCatalog().setNames(names);

            PDDocumentOutline outline = new PDDocumentOutline();
            document.getDocumentCatalog().setDocumentOutline(outline);
            PDOutlineItem chapter = new PDOutlineItem();
            chapter.setTitle("Chapter One");
            PDActionGoTo goTo = new PDActionGoTo();
            goTo.setDestination(new PDNamedDestination("chapter-one"));
            chapter.setAction(goTo);
            outline.addLast(chapter);

            assertThat(PdfOutlineParser.readEntries(document))
                    .containsExactly(new PdfOutlineParser.OutlineEntry(1, "Chapter One", 1));
        }
    }

    @Test
    @Timeout(value = 5, unit = TimeUnit.SECONDS)
    void stopsAtCyclicOutlineAndKeepsCollectedEntries() throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);

            PDDocumentOutline outline = new PDDocumentOutline();
            document.getDocumentCatalog().setDocumentOutline(outline);

            PDOutlineItem first = item("First", page);
            PDOutlineItem second = item("Second", page);
            COSDictionary firstDict = first.getCOSObject();
            COSDictionary secondDict = second.getCOSObject();
            firstDict.setItem(COSName.FIRST, secondDict);
            secondDict.setItem(COSName.PARENT, firstDict);
            // Cycle: Second is First's child and also points back to First.
            secondDict.setItem(COSName.NEXT, firstDict);
            outline.getCOSObject().setItem(COSName.FIRST, firstDict);

            List<PdfOutlineParser.OutlineEntry> entries =
                    PdfOutlineParser.readEntries(document);

            assertThat(entries)
                    .extracting(PdfOutlineParser.OutlineEntry::title)
                    .containsExactly("First", "Second");
        }
    }

    @Test
    void assignsPageRangesByPageNotByOutlineOrder() throws IOException {
        byte[] pdf = pdfWithOutline("Manual", pages("alpha", "beta", "gamma"), (outline, pages) -> {
            outline.addLast(item("Contents", pages.get(1)));
            outline.addLast(item("Notices", pages.get(0)));
            outline.addLast(item("Chapter", pages.get(2)));
        });

        NormDoc doc = parse(pdf);

        assertThat(doc.sections())
                .extracting(NormSection::heading, NormSection::pageFrom, NormSection::pageTo)
                .containsExactly(
                        tuple("Contents", 2, 2),
                        tuple("Notices", 1, 1),
                        tuple("Chapter", 3, 3));
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    @FunctionalInterface
    private interface OutlineBuilder {
        void build(PDDocumentOutline outline, List<PDPage> pages) throws IOException;
    }

    private NormDoc parse(byte[] pdf) {
        return parser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/manual.pdf"),
                new IngestCandidate("ext-1", "https://example.test/manual.pdf",
                        "Candidate", "prod", "1.0", "en", "application/pdf"),
                SourceConfig.defaults());
    }

    private static PDOutlineItem item(String title, PDPage page) {
        PDOutlineItem item = new PDOutlineItem();
        item.setTitle(title);
        item.setDestination(page);
        return item;
    }

    @SafeVarargs
    private static List<List<String>> pages(String... keywords) {
        List<List<String>> pages = new ArrayList<>(keywords.length);
        for (String keyword : keywords) {
            pages.add(List.of(
                    "Body text for a page mentions " + keyword + " and is long enough to be extracted.",
                    "Another line for " + keyword
                            + " adds more characters so the page passes the minimum threshold."));
        }
        return pages;
    }

    private static byte[] pdfWithOutline(
            String infoTitle, List<List<String>> pages, OutlineBuilder outlineBuilder)
            throws IOException {

        try (PDDocument document = new PDDocument()) {
            if (infoTitle != null) {
                document.getDocumentInformation().setTitle(infoTitle);
            }
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            List<PDPage> pageList = new ArrayList<>(pages.size());
            for (List<String> lines : pages) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                pageList.add(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    float y = 760;
                    for (String line : lines) {
                        content.beginText();
                        content.setFont(font, BODY_FONT_SIZE);
                        content.newLineAtOffset(50, y);
                        content.showText(line);
                        content.endText();
                        y -= 18;
                    }
                }
            }

            PDDocumentOutline outline = new PDDocumentOutline();
            document.getDocumentCatalog().setDocumentOutline(outline);
            outlineBuilder.build(outline, pageList);

            ByteArrayOutputStream out = new ByteArrayOutputStream();
            document.save(out);
            return out.toByteArray();
        }
    }

    private static String text(NormSection section) {
        return section.blocks().stream()
                .map(NormBlock::text)
                .reduce("", (left, right) -> left.isEmpty() ? right : left + "\n" + right);
    }

    @Test
    void splitsAPageAtTheLayoutHeading() {
        List<PdfOutlineParser.OutlineEntry> entries = List.of(
                new PdfOutlineParser.OutlineEntry(1, "Chapter A", 1),
                new PdfOutlineParser.OutlineEntry(1, "Chapter B", 2));
        List<List<NormBlock>> pages = List.of(
                List.of(new NormBlock.Prose("alpha")),
                List.of(new NormBlock.Prose("tail of A"),
                        new NormBlock.Heading("Chapter B"),
                        new NormBlock.Prose("beta")));

        List<NormSection> sections = PdfOutlineParser.toSections(entries, "Manual", 2, pages);

        assertThat(sections).hasSize(2);
        assertThat(sections.get(0).blocks()).extracting(NormBlock::text)
                .containsExactly("alpha", "tail of A");
        assertThat(sections.get(1).blocks()).extracting(NormBlock::text)
                .containsExactly("Chapter B", "beta");
    }

    @Test
    void splitsOnePageAcrossMultipleOutlineHeadings() {
        List<PdfOutlineParser.OutlineEntry> entries = List.of(
                new PdfOutlineParser.OutlineEntry(1, "Chapter A", 1),
                new PdfOutlineParser.OutlineEntry(2, "Section B", 1),
                new PdfOutlineParser.OutlineEntry(2, "Section C", 1));
        List<List<NormBlock>> pages = List.of(List.of(
                new NormBlock.Prose("intro"),
                new NormBlock.Heading("Chapter A"),
                new NormBlock.Prose("alpha"),
                new NormBlock.Heading("Section B"),
                new NormBlock.Prose("beta"),
                new NormBlock.Heading("Section C"),
                new NormBlock.Prose("gamma")));

        List<NormSection> sections = PdfOutlineParser.toSections(entries, "Manual", 1, pages);

        assertThat(sections).hasSize(3);
        assertThat(sections.get(0).blocks()).extracting(NormBlock::text)
                .containsExactly("Chapter A", "alpha");
        assertThat(sections.get(1).blocks()).extracting(NormBlock::text)
                .containsExactly("Section B", "beta");
        assertThat(sections.get(2).blocks()).extracting(NormBlock::text)
                .containsExactly("Section C", "gamma");
    }

    @Test
    void keepsTextBeforeTheFirstHeadingWithThePreviousSection() {
        List<PdfOutlineParser.OutlineEntry> entries = List.of(
                new PdfOutlineParser.OutlineEntry(1, "Chapter A", 1),
                new PdfOutlineParser.OutlineEntry(2, "Section B", 2),
                new PdfOutlineParser.OutlineEntry(2, "Section C", 2));
        List<List<NormBlock>> pages = List.of(
                List.of(new NormBlock.Prose("alpha")),
                List.of(new NormBlock.Prose("tail of A"),
                        new NormBlock.Heading("Section B"),
                        new NormBlock.Prose("beta"),
                        new NormBlock.Heading("Section C"),
                        new NormBlock.Prose("gamma")));

        List<NormSection> sections = PdfOutlineParser.toSections(entries, "Manual", 2, pages);

        assertThat(sections.get(0).blocks()).extracting(NormBlock::text)
                .containsExactly("alpha", "tail of A");
        assertThat(sections.get(1).blocks()).extracting(NormBlock::text)
                .containsExactly("Section B", "beta");
        assertThat(sections.get(2).blocks()).extracting(NormBlock::text)
                .containsExactly("Section C", "gamma");
    }

    @Test
    void splitsAtProseBlockWhenTheLayoutMissedTheHeading() {
        List<PdfOutlineParser.OutlineEntry> entries = List.of(
                new PdfOutlineParser.OutlineEntry(1, "Chapter A", 1),
                new PdfOutlineParser.OutlineEntry(2, "RETURN IMMEDIATE", 2));
        List<List<NormBlock>> pages = List.of(
                List.of(new NormBlock.Prose("alpha")),
                List.of(new NormBlock.Prose("tail of A"),
                        new NormBlock.Prose("RETURN IMMEDIATE Sometimes you need to run tasks "
                                + "in succession at a terminal."),
                        new NormBlock.Prose("The new task passes data.")));

        List<NormSection> sections = PdfOutlineParser.toSections(entries, "Manual", 2, pages);

        assertThat(sections).hasSize(2);
        assertThat(sections.get(0).blocks()).extracting(NormBlock::text)
                .containsExactly("alpha", "tail of A");
        assertThat(sections.get(1).blocks()).extracting(NormBlock::text)
                .containsExactly(
                        "RETURN IMMEDIATE Sometimes you need to run tasks in succession at a terminal.",
                        "The new task passes data.");
    }

    @Test
    void doesNotSplitAtAShortProsePrefixOfTheOutlineHeading() {
        List<PdfOutlineParser.OutlineEntry> entries = List.of(
                new PdfOutlineParser.OutlineEntry(1, "Chapter A", 1),
                new PdfOutlineParser.OutlineEntry(2, "RETURN IMMEDIATE", 2));
        List<List<NormBlock>> pages = List.of(
                List.of(new NormBlock.Prose("alpha")),
                List.of(new NormBlock.Prose("tail of A"),
                        new NormBlock.Prose("RETURN"),
                        new NormBlock.Prose("The rest of the page.")));

        List<NormSection> sections = PdfOutlineParser.toSections(entries, "Manual", 2, pages);

        assertThat(sections).hasSize(2);
        assertThat(sections.get(0).blocks()).extracting(NormBlock::text)
                .containsExactly("alpha");
        assertThat(sections.get(1).blocks()).extracting(NormBlock::text)
                .containsExactly("tail of A", "RETURN", "The rest of the page.");
    }

    @Test
    void fallsBackToWholePageWhenNoLayoutHeadingMatches() {
        List<PdfOutlineParser.OutlineEntry> entries = List.of(
                new PdfOutlineParser.OutlineEntry(1, "Chapter A", 1),
                new PdfOutlineParser.OutlineEntry(1, "Chapter B", 2));
        List<List<NormBlock>> pages = List.of(
                List.of(new NormBlock.Prose("alpha")),
                List.of(new NormBlock.Prose("beta")));

        List<NormSection> sections = PdfOutlineParser.toSections(entries, "Manual", 2, pages);

        assertThat(sections.get(1).blocks()).extracting(NormBlock::text)
                .containsExactly("beta");
    }
}
