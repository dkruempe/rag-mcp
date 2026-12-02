package io.github.dkruempe.kb.ingest.parse;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import io.github.dkruempe.kb.domain.norm.InlineSpans;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.ChunkDraft;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.ingest.chunk.HeadingPaths;
import io.github.dkruempe.kb.ingest.chunk.StructureAwareChunker;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.util.Hashes;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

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
    void candidateMetadataOverridesSourceConfig() throws IOException {
        byte[] pdf = pdfWithTitle(null, List.of(bodyLines("gamma")));
        SourceConfig config = new io.github.dkruempe.kb.ingest.SourceConfigCodec(new com.fasterxml.jackson.databind.ObjectMapper())
                .parse("{\"product\":\"zos\",\"version\":\"3.1\",\"lang\":\"en\"}");

        NormDoc doc = parser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/meta.pdf"),
                candidate("Candidate PDF"),
                config);

        assertThat(doc.product()).isEqualTo("db2");
        assertThat(doc.productVersion()).isEqualTo("1.0");
        assertThat(doc.lang()).isEqualTo("de");
    }

    @Test
    void fallsBackToCandidateTitleAndCandidateMetadata() throws IOException {
        byte[] pdf = pdfWithTitle(null, List.of(bodyLines("gamma")));

        NormDoc doc = parser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/no-title.pdf"),
                candidate("Candidate PDF"),
                null);

        assertThat(doc.title()).isEqualTo("Candidate PDF");
        assertThat(doc.product()).isEqualTo("db2");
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
    void removesRunningHeadersAndFootersInLayoutMode() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        byte[] pdf = pdfWithRunningHeaderFooterAndHeadings(List.of(
                "Alpha Section", "Beta Section", "Gamma Section"));

        NormDoc doc = layoutParser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/layout-report.pdf"),
                candidate("Report"),
                SourceConfig.defaults());

        assertThat(doc.sections()).hasSize(3);
        for (NormSection section : doc.sections()) {
            assertThat(blocksText(section))
                    .doesNotContain("ACME Manual")
                    .doesNotContain("Confidential");
        }
        assertThat(doc.sections()).flatExtracting(NormSection::blocks)
                .filteredOn(block -> block instanceof NormBlock.Heading)
                .extracting(NormBlock::text)
                .containsExactly("Alpha Section", "Beta Section", "Gamma Section");
        assertThat(blocksText(doc.sections().get(0)))
                .contains("alpha body text")
                .contains("first paragraph of the report");
        assertThat(blocksText(doc.sections().get(1))).contains("beta body text");
        assertThat(blocksText(doc.sections().get(2))).contains("gamma body text");
    }

    @Test
    void removesNumberedAlternatingFootersInLayoutMode() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        byte[] pdf = pdfWithNumberedAlternatingFooters(10);

        NormDoc doc = layoutParser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/alternating-report.pdf"),
                candidate("Report"),
                SourceConfig.defaults());

        assertThat(doc.sections()).hasSize(10);
        for (NormSection section : doc.sections()) {
            assertThat(blocksText(section))
                    .doesNotContain("ACME Manual")
                    .doesNotContain("Chapter ");
        }
        assertThat(doc.sections()).flatExtracting(NormSection::blocks)
                .filteredOn(block -> block instanceof NormBlock.Heading)
                .extracting(NormBlock::text)
                .containsExactly("Section 1", "Section 2", "Section 3", "Section 4",
                        "Section 5", "Section 6", "Section 7", "Section 8",
                        "Section 9", "Section 10");
        assertThat(blocksText(doc.sections().get(0)))
                .contains("Body text for section 1 stays in the section.");
        assertThat(blocksText(doc.sections().get(9)))
                .contains("Body text for section 10 stays in the section.");
    }

    @Test
    void mapsLayoutCatalogueEntryIntoTheSection() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        byte[] pdf = pdfWithCatalogueEntry();

        NormDoc doc = layoutParser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/codes.pdf"),
                candidate("Codes"),
                SourceConfig.defaults());

        NormSection entrySection = doc.sections().stream()
                .filter(section -> section.heading().equals("-917 BIND PACKAGE FAILED"))
                .findFirst()
                .orElseThrow();
        assertThat(entrySection.level()).isEqualTo(2);
        assertThat(entrySection.blocks())
                .anySatisfy(block -> assertThat(block)
                        .isInstanceOf(NormBlock.CatalogEntry.class)
                        .extracting(NormBlock::text)
                        .isEqualTo("-917 BIND PACKAGE FAILED"));
        assertThat(blocksText(entrySection))
                .contains("The bind fails and the package is not created.");
        // The parent is kept as an empty placeholder so the page stays in the path.
        assertThat(doc.sections())
                .anySatisfy(section -> assertThat(section.heading()).isEqualTo("Page 1"));
    }

    @Test
    void splitsCatalogEntriesIntoOneSectionPerEntry() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        byte[] pdf = pdfWithCatalogEntriesAndChapter();

        NormDoc doc = layoutParser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/codes.pdf"),
                candidate("Codes"),
                SourceConfig.defaults());

        NormSection chapter = section(doc, "Chapter 2. Error Codes");
        NormSection bind = section(doc, "-917 BIND PACKAGE FAILED");
        NormSection resource = section(doc, "-904 RESOURCE UNAVAILABLE");

        assertThat(chapter.level()).isEqualTo(1);
        assertThat(bind.level()).isEqualTo(2);
        assertThat(resource.level()).isEqualTo(2);
        assertThat(bind.anchor()).isEqualTo(chapter.anchor() + "-entry-1");
        assertThat(resource.anchor()).isEqualTo(chapter.anchor() + "-entry-2");

        assertThat(bind.pageFrom()).isEqualTo(1);
        assertThat(bind.pageTo()).isEqualTo(1);
        assertThat(bind.blocks()).isNotEmpty();
        assertThat(bind.blockPages()).hasSameSizeAs(bind.blocks());
        assertThat(resource.blockPages()).hasSameSizeAs(resource.blocks());

        assertThat(bind.blocks().get(0))
                .isInstanceOf(NormBlock.CatalogEntry.class)
                .extracting(NormBlock::text)
                .isEqualTo("-917 BIND PACKAGE FAILED");
        assertThat(resource.blocks().get(0))
                .isInstanceOf(NormBlock.CatalogEntry.class)
                .extracting(NormBlock::text)
                .isEqualTo("-904 RESOURCE UNAVAILABLE");

        assertThat(blocksText(bind))
                .contains("The bind fails")
                .doesNotContain("-904 RESOURCE UNAVAILABLE");
        assertThat(blocksText(resource))
                .contains("The requested resource")
                .doesNotContain("-917 BIND PACKAGE FAILED");

        assertThat(HeadingPaths.compute(doc)).contains(
                "Codes > Chapter 2. Error Codes > -917 BIND PACKAGE FAILED",
                "Codes > Chapter 2. Error Codes > -904 RESOURCE UNAVAILABLE");

        List<ChunkDraft> chunks = new StructureAwareChunker(new KbProperties()).chunk(doc);
        assertThat(chunks)
                .filteredOn(chunk -> chunk.text().contains("The bind fails"))
                .singleElement()
                .satisfies(chunk -> assertThat(chunk.headingPath())
                        .isEqualTo("Codes > Chapter 2. Error Codes > -917 BIND PACKAGE FAILED"));
    }

    @Test
    void removesLastUpdatedRunningFooterInLayoutMode() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        byte[] pdf = pdfWithLastUpdatedFooter();

        NormDoc doc = layoutParser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/codes.pdf"),
                candidate("Codes"),
                SourceConfig.defaults());

        assertThat(blocksText(doc.sections().get(0)))
                .doesNotContain("Last updated")
                .doesNotContain("Db2 12 for z/OS: Codes")
                .contains("The body text stays in the section");
    }

    @Test
    void removesLeadingPageNumberFootersInLayoutMode() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        byte[] pdf = pdfWithLeadingPageNumberFooters(6);

        NormDoc doc = layoutParser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/leading-footer.pdf"),
                candidate("Report"),
                SourceConfig.defaults());

        assertThat(doc.sections()).hasSize(6);
        for (NormSection section : doc.sections()) {
            assertThat(blocksText(section))
                    .as("a leading-page-number running footer survived the band")
                    .doesNotContain("Acme Manual");
        }
    }

    @Test
    void keepsRecurringTableRowsInBottomMarginWhileRemovingFooter() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        byte[] pdf = pdfWithTablesInBottomMarginAndFooter(6);

        NormDoc doc = layoutParser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/table-report.pdf"),
                candidate("Memory Report"),
                SourceConfig.defaults());

        assertThat(doc.sections()).hasSize(6);
        for (NormSection section : doc.sections()) {
            assertThat(blocksText(section))
                    .doesNotContain("ACME Manual")
                    .doesNotContain("ACME Confidential");
            assertThat(blocksText(section))
                    .contains("Parameter")
                    .contains("Value")
                    .contains("Default")
                    .contains("MaxMemory")
                    .contains("CacheSize")
                    .contains("PageSize")
                    .contains("StackSize");
            assertThat(section.blocks())
                    .filteredOn(block -> block instanceof NormBlock.Table)
                    .isNotEmpty();
            assertThat(section.blocks())
                    .filteredOn(block -> block instanceof NormBlock.Table)
                    .anySatisfy(block -> assertThat(block.text())
                            .containsPattern("(?m)^\\|\\s*StackSize\\s*\\|\\s*4096\\s*\\|\\s*B\\s*\\|$"));
        }

        assertThat(doc.sections()).flatExtracting(NormSection::blocks)
                .filteredOn(block -> block instanceof NormBlock.Heading)
                .extracting(NormBlock::text)
                .containsExactly(
                        "Section 1: Memory Settings",
                        "Section 2: Memory Settings",
                        "Section 3: Memory Settings",
                        "Section 4: Memory Settings",
                        "Section 5: Memory Settings",
                        "Section 6: Memory Settings");
    }

    @Test
    void parsesMultiPageTableAsOneBlockAndOneTableChunk() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        byte[] pdf = pdfWithMultiPageTable();

        NormDoc doc = layoutParser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/table.pdf"),
                candidate("Memory Report"),
                SourceConfig.defaults());

        List<NormBlock> tables = doc.sections().stream()
                .flatMap(section -> section.blocks().stream())
                .filter(NormBlock.Table.class::isInstance)
                .toList();
        assertThat(tables).hasSize(1);
        String tableText = tables.get(0).text();
        assertThat(tableText)
                .contains("MaxMemory")
                .contains("CacheSize")
                .contains("PageSize")
                .contains("StackSize")
                .doesNotContain("deliberately");
        assertThat(doc.sections().stream()
                .flatMap(section -> section.blocks().stream())
                .filter(NormBlock.Prose.class::isInstance)
                .map(NormBlock::text))
                .anySatisfy(text -> assertThat(text).contains("deliberately long enough"));
        assertThat(tableText.lines().filter(line -> line.contains("Parameter")).count())
                .isEqualTo(1);

        NormSection firstSection = doc.sections().get(0);
        assertThat(firstSection.heading()).isEqualTo("Page 1");
        assertThat(firstSection.pageFrom()).isEqualTo(1);
        assertThat(firstSection.pageTo()).isEqualTo(2);

        List<ChunkDraft> chunks = new StructureAwareChunker(new KbProperties()).chunk(doc);
        assertThat(chunks).filteredOn(chunk -> chunk.kind() == ChunkKind.TABLE)
                .singleElement()
                .satisfies(chunk -> {
                    assertThat(chunk.text()).contains("MaxMemory").contains("StackSize");
                    assertThat(chunk.pageFrom()).isEqualTo(1);
                    assertThat(chunk.pageTo()).isEqualTo(2);
                    // Four table rows plus the Markdown header separator.
                    assertThat(chunk.lineEnd() - chunk.lineStart() + 1).isEqualTo(6);
                });
    }

    @Test
    void assignsTextAfterBlankPagesToTheCorrectOutlineSection() throws IOException {
        Path realPdf = Path.of("data/ibm/db2/db2_config_param_115.pdf");
        assumeTrue(Files.isRegularFile(realPdf), "IBM Db2 configuration parameters PDF not available");

        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        NormDoc doc = layoutParser.parse(
                new RawDocument(Files.readAllBytes(realPdf), "application/pdf", realPdf.toString()),
                null,
                SourceConfig.defaults());

        NormSection applheapsz = doc.sections().stream()
                .filter(section -> section.heading().startsWith("applheapsz - Application heap size"))
                .findFirst()
                .orElseThrow();
        assertThat(applheapsz.blocks()).isNotEmpty();
        assertThat(blocksText(applheapsz)).contains("The applheapsz configuration parameter");
    }

    @Test
    void attachesPhysicalPagesToEveryBlockOfASectionSpanningPages() throws IOException {
        byte[] pdf = pdfWithOutline("Manual",
                List.of(outlineBodyLines("alpha"), outlineBodyLines("beta"),
                        outlineBodyLines("gamma")),
                (outline, pages) -> {
                    PDOutlineItem chapter = new PDOutlineItem();
                    chapter.setTitle("Chapter");
                    chapter.setDestination(pages.get(0));
                    outline.addLast(chapter);
                });

        NormDoc doc = parser.parse(
                new RawDocument(pdf, "application/pdf", "https://example.test/manual.pdf"),
                candidate("Manual"),
                SourceConfig.defaults());

        NormSection chapter = doc.sections().stream()
                .filter(section -> "Chapter".equals(section.heading()))
                .findFirst()
                .orElseThrow();

        assertThat(chapter.pageFrom()).isEqualTo(1);
        assertThat(chapter.pageTo()).isEqualTo(3);
        assertThat(chapter.blocks()).hasSize(3);
        assertThat(chapter.blockPages()).containsExactly(
                new NormSection.BlockPage(1, 1),
                new NormSection.BlockPage(2, 2),
                new NormSection.BlockPage(3, 3));

        List<ChunkDraft> chunks = new StructureAwareChunker(new KbProperties()).chunk(doc);
        assertThat(chunks).filteredOn(chunk -> chunk.sectionOrdinal() == 0)
                .isNotEmpty()
                .allMatch(chunk -> chunk.pageFrom() == 1 && chunk.pageTo() == 3);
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

    @Test
    void pdfSpansDoNotChangeChunkTextOrHash() throws IOException {
        PdfDocumentParser layoutParser = new PdfDocumentParser(true);
        NormDoc doc = layoutParser.parse(
                new RawDocument(pdfWithStyledRuns(), "application/pdf",
                        "https://example.test/styled.pdf"),
                candidate("Styled PDF"),
                SourceConfig.defaults());
        StructureAwareChunker chunker = new StructureAwareChunker(new KbProperties());

        List<ChunkDraft> styled = chunker.chunk(doc);
        List<ChunkDraft> plain = chunker.chunk(withoutSpans(doc));

        assertThat(styled).isNotEmpty();
        assertThat(styled).extracting(ChunkDraft::text)
                .containsExactlyElementsOf(plain.stream().map(ChunkDraft::text).toList());
        for (int i = 0; i < styled.size(); i++) {
            assertThat(chunkHash(styled.get(i), doc.product()))
                    .isEqualTo(chunkHash(plain.get(i), doc.product()));
        }
        assertThat(styled).anySatisfy(chunk -> {
            assertThat(chunk.spans()).anyMatch(InlineSpan::styled);
            assertThat(InlineSpans.text(chunk.spans())).isEqualTo(chunk.text());
        });
    }

    // ------------------------------------------------------------------
    // Fixtures
    // ------------------------------------------------------------------

    private IngestCandidate candidate(String title) {
        return new IngestCandidate("ext-1", "https://example.test/spec.pdf",
                title, "db2", "1.0", "de", "application/pdf");
    }

    private static List<String> bodyLines(String keyword) {
        return List.of(
                "Body text for a page mentions " + keyword + " and is long enough to be extracted.",
                "Another line adds more characters so the page passes the minimum threshold.");
    }

    /** Both lines vary, so header/footer detection never treats one as running text. */
    private static List<String> outlineBodyLines(String keyword) {
        return List.of(
                "Body text for a page mentions " + keyword + " and is long enough to be extracted.",
                "Another line for " + keyword
                        + " adds more characters so the page passes the minimum threshold.");
    }

    private static byte[] pdfWithLastUpdatedFooter() throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Codes");
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                drawLine(content, font,
                        "The body text stays in the section and is long enough to be extracted.",
                        50, 760);
                drawLine(content, font,
                        "A second body line keeps the page above the minimum character threshold.",
                        50, 742);
                drawLine(content, font,
                        "A third body line makes the section unambiguous after footer removal.",
                        50, 724);
                drawLine(content, font,
                        "230  Db2 12 for z/OS: Codes (Last updated: 2026-03-31)", 50, 40);
            }
            return save(document);
        }
    }

    private static byte[] pdfWithCatalogueEntry() throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Codes");
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font body = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                drawLine(content, bold, "-917 BIND PACKAGE FAILED", 50, 760);
                drawLine(content, body,
                        "The bind fails and the package is not created. This line is long enough.",
                        50, 730);
                drawLine(content, body,
                        "Another body line keeps the page above the minimum character threshold.",
                        50, 712);
            }
            return save(document);
        }
    }

    private static byte[] pdfWithCatalogEntriesAndChapter() throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Codes");
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDType1Font bold = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            PDType1Font body = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                drawLine(content, bold, "Chapter 2. Error Codes", 50, 780, 16f);
                drawLine(content, bold, "-917 BIND PACKAGE FAILED", 50, 740);
                drawLine(content, body,
                        "The bind fails and the package is not created. Retry later.",
                        50, 722);
                drawLine(content, body,
                        "A second body line keeps the entry above the minimum text threshold.",
                        50, 704);
                drawLine(content, bold, "-904 RESOURCE UNAVAILABLE", 50, 670);
                drawLine(content, body,
                        "The requested resource is not available. This line is long enough.",
                        50, 652);
                drawLine(content, body,
                        "A second body line keeps this entry above the minimum threshold.",
                        50, 634);
            }

            PDDocumentOutline outline = new PDDocumentOutline();
            document.getDocumentCatalog().setDocumentOutline(outline);
            PDOutlineItem chapter = new PDOutlineItem();
            chapter.setTitle("Chapter 2. Error Codes");
            chapter.setDestination(page);
            outline.addLast(chapter);

            return save(document);
        }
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

    private interface OutlineBuilder {
        void build(PDDocumentOutline outline, List<PDPage> pages) throws IOException;
    }

    private static byte[] pdfWithOutline(String infoTitle, List<List<String>> pages,
            OutlineBuilder outlineBuilder) throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle(infoTitle);
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            List<PDPage> pageList = new ArrayList<>(pages.size());
            for (List<String> lines : pages) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                pageList.add(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    float y = 760;
                    for (String line : lines) {
                        drawLine(content, font, line, 50, y);
                        y -= 18;
                    }
                }
            }

            PDDocumentOutline outline = new PDDocumentOutline();
            document.getDocumentCatalog().setDocumentOutline(outline);
            outlineBuilder.build(outline, pageList);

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

    private static byte[] pdfWithRunningHeaderFooterAndHeadings(List<String> headings) throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Report");
            PDType1Font bodyFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font headingFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            for (int i = 0; i < headings.size(); i++) {
                String keyword = headings.get(i).split(" ")[0].toLowerCase(java.util.Locale.ROOT);
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    drawLine(content, bodyFont, "ACME Manual", 50, 800);
                    drawLine(content, headingFont, headings.get(i), 50, 740, 16f);
                    drawLine(content, bodyFont, keyword + " body text belongs to this section.", 50, 710);
                    drawLine(content, bodyFont, "This is the first paragraph of the report.", 50, 692);
                    drawLine(content, bodyFont, keyword + " second paragraph stays intact.", 50, 674);
                    drawLine(content, bodyFont, "Confidential", 50, 40);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithNumberedAlternatingFooters(int pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Report");
            PDType1Font bodyFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font headingFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            for (int i = 0; i < pages; i++) {
                int printedPage = 480 + i;
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    drawLine(content, headingFont, "Section " + (i + 1), 50, 740, 16f);
                    drawLine(content, bodyFont,
                            "Body text for section " + (i + 1) + " stays in the section.", 50, 710);
                    drawLine(content, bodyFont,
                            "This additional sentence keeps the page above the minimum text threshold.",
                            50, 692);
                    String footer = i % 3 == 0
                            ? "ACME Manual  " + printedPage
                            : "Chapter " + (i + 1) + ". Review Notes  " + printedPage;
                    drawLine(content, bodyFont, footer, 50, 40);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithLeadingPageNumberFooters(int pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Report");
            PDType1Font bodyFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font headingFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            String[] chapters = {"Alpha", "Beta", "Gamma", "Delta", "Epsilon", "Zeta"};
            for (int i = 0; i < pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    drawLine(content, headingFont, "Section " + (i + 1), 50, 740, 16f);
                    drawLine(content, bodyFont,
                            "Body text for section " + (i + 1) + " stays in the section.", 50, 710);
                    drawLine(content, bodyFont,
                            "This additional sentence keeps the page above the minimum text threshold.",
                            50, 692);
                    drawLine(content, bodyFont,
                            (480 + i) + "  Acme Manual Chapter " + chapters[i] + " Overview Notes",
                            50, 40);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithMultiPageTable() throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Memory Report");
            PDType1Font font = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            for (int page = 1; page <= 2; page++) {
                PDPage pdfPage = new PDPage(PDRectangle.A4);
                document.addPage(pdfPage);
                try (PDPageContentStream content = new PDPageContentStream(document, pdfPage)) {
                    if (page == 1) {
                        drawLine(content, font,
                                "This introductory paragraph is deliberately long enough to stay prose and to keep the page above the minimum text threshold for extraction.",
                                50, 790);
                    }
                    drawLine(content, font, page == 1
                            ? "Table 1. Memory Settings"
                            : "Table 1. Memory Settings (continued)", 50, 760);
                    drawLine(content, font, "Parameter", 50, 720);
                    drawLine(content, font, "Value", 220, 720);
                    drawLine(content, font, "Default", 380, 720);
                    if (page == 1) {
                        drawLine(content, font, "MaxMemory", 50, 702);
                        drawLine(content, font, "1024", 220, 702);
                        drawLine(content, font, "MB", 380, 702);
                        drawLine(content, font, "CacheSize", 50, 684);
                        drawLine(content, font, "512", 220, 684);
                        drawLine(content, font, "KB", 380, 684);
                    } else {
                        drawLine(content, font, "PageSize", 50, 702);
                        drawLine(content, font, "2048", 220, 702);
                        drawLine(content, font, "B", 380, 702);
                        drawLine(content, font, "StackSize", 50, 684);
                        drawLine(content, font, "4096", 220, 684);
                        drawLine(content, font, "B", 380, 684);
                        drawLine(content, font,
                                "This trailing paragraph also stays prose and keeps the page above the minimum text threshold for extraction.",
                                50, 640);
                    }
                }
            }
            return save(document);
        }
    }

    /**
     * Six pages whose tables end in the bottom 15% of the page. The last three
     * table rows share the same baselines on every page, while only the footer
     * line itself is running text. A footer band detector that keys on y alone
     * would drop these rows.
     */
    private static byte[] pdfWithTablesInBottomMarginAndFooter(int pages) throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Memory Report");
            PDType1Font bodyFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA);
            PDType1Font headingFont = new PDType1Font(Standard14Fonts.FontName.HELVETICA_BOLD);
            for (int i = 1; i <= pages; i++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    drawLine(content, bodyFont, "ACME Manual", 50, 800);
                    drawLine(content, headingFont, "Section " + i + ": Memory Settings", 50, 740, 16f);
                    drawLine(content, bodyFont,
                            "This paragraph introduces the memory settings of section " + i + ".",
                            50, 710);
                    drawLine(content, bodyFont,
                            "It is long enough to keep the page above the minimum text threshold.",
                            50, 692);

                    drawLine(content, bodyFont, "Parameter", 50, 170);
                    drawLine(content, bodyFont, "Value", 220, 170);
                    drawLine(content, bodyFont, "Default", 380, 170);

                    drawLine(content, bodyFont, "MaxMemory", 50, 140);
                    drawLine(content, bodyFont, "1024", 220, 140);
                    drawLine(content, bodyFont, "MB", 380, 140);

                    drawLine(content, bodyFont, "CacheSize", 50, 120);
                    drawLine(content, bodyFont, "512", 220, 120);
                    drawLine(content, bodyFont, "KB", 380, 120);

                    drawLine(content, bodyFont, "PageSize", 50, 100);
                    drawLine(content, bodyFont, "2048", 220, 100);
                    drawLine(content, bodyFont, "B", 380, 100);

                    drawLine(content, bodyFont, "StackSize", 50, 80);
                    drawLine(content, bodyFont, "4096", 220, 80);
                    drawLine(content, bodyFont, "B", 380, 80);

                    drawLine(content, bodyFont, "ACME Confidential  " + (100 + i), 50, 40);
                }
            }
            return save(document);
        }
    }

    private static byte[] pdfWithStyledRuns() throws IOException {
        try (PDDocument document = new PDDocument()) {
            document.getDocumentInformation().setTitle("Styled");
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                float size = 10f;
                float y = 740f;
                float x = 50f;
                x = drawRun(content, Standard14Fonts.FontName.HELVETICA, size, x, y,
                        "The bind process reads the package and validates it. ");
                x = drawRun(content, Standard14Fonts.FontName.HELVETICA_BOLD, size, x, y,
                        "A failed bind returns an error. ");
                x = drawRun(content, Standard14Fonts.FontName.HELVETICA_OBLIQUE, size, x, y,
                        "Retry after correction. ");
                drawRun(content, Standard14Fonts.FontName.COURIER, size, x, y,
                        "SQLCODE -917 marks the failure.");
                drawLine(content, new PDType1Font(Standard14Fonts.FontName.HELVETICA),
                        "This additional sentence keeps the page above the character threshold.",
                        50, 720);
            }
            return save(document);
        }
    }

    private static float drawRun(PDPageContentStream content,
            Standard14Fonts.FontName fontName, float fontSize, float x, float y, String text)
            throws IOException {
        PDType1Font font = new PDType1Font(fontName);
        content.beginText();
        content.setFont(font, fontSize);
        content.newLineAtOffset(x, y);
        content.showText(text);
        content.endText();
        return x + font.getStringWidth(text) / 1000f * fontSize;
    }

    private static NormDoc withoutSpans(NormDoc doc) {
        List<NormSection> sections = new ArrayList<>(doc.sections().size());
        for (NormSection section : doc.sections()) {
            List<NormBlock> blocks = section.blocks().stream()
                    .map(PdfDocumentParserTest::withoutSpans)
                    .toList();
            sections.add(new NormSection(section.level(), section.heading(), section.anchor(),
                    section.pageFrom(), section.pageTo(), blocks, section.blockPages(),
                    section.blockSources()));
        }
        return new NormDoc(doc.externalId(), doc.uri(), doc.title(), doc.product(),
                doc.productVersion(), doc.lang(), doc.licenseTag(), doc.mime(), sections);
    }

    private static NormBlock withoutSpans(NormBlock block) {
        if (block instanceof NormBlock.Prose prose) {
            return new NormBlock.Prose(prose.text());
        }
        if (block instanceof NormBlock.Heading heading) {
            return new NormBlock.Heading(heading.text());
        }
        if (block instanceof NormBlock.CatalogEntry entry) {
            return new NormBlock.CatalogEntry(entry.text());
        }
        if (block instanceof NormBlock.Code code) {
            return new NormBlock.Code(code.text(), code.language());
        }
        return block;
    }

    private static String chunkHash(ChunkDraft chunk, String product) {
        return Hashes.sha256Hex(chunk.text() + "\n" + chunk.headingPath() + "\n" + product);
    }

    private static void drawLine(PDPageContentStream content, PDType1Font font,
                                 String text, float x, float y) throws IOException {
        drawLine(content, font, text, x, y, BODY_FONT_SIZE);
    }

    private static void drawLine(PDPageContentStream content, PDType1Font font,
                                 String text, float x, float y, float fontSize) throws IOException {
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

    private static NormSection section(NormDoc doc, String heading) {
        return doc.sections().stream()
                .filter(section -> heading.equals(section.heading()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("no section with heading: " + heading));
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
