package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.DocumentService.ChunkFocus;
import io.github.dkruempe.kb.search.DocumentService.DocumentDetail;
import io.github.dkruempe.kb.search.DocumentService.SectionDetail;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DocumentPageControllerTest {

    private DocumentService documentService;
    private MockMvc mockMvc;
    private DocumentRecord document;
    private SectionDetail firstSection;
    private SectionDetail secondSection;

    @BeforeEach
    void setUp() {
        documentService = mock(DocumentService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new DocumentPageController(documentService)).build();

        document = new DocumentRecord(1, 7, "external-1", "https://example.test/doc/1",
                "CICS <script>alert('title')</script> Guide", "cics", "6.1", "en", "text/html",
                "IBM_INTERNAL", "hash", "etag", "2026-10-24T09:00:00Z", "/raw/1.md", 3,
                DocumentStatus.ACTIVE, Instant.parse("2026-10-24T09:00:00Z"),
                Instant.parse("2026-10-24T10:00:00Z"));

        SectionRecord first = new SectionRecord(10, 1, null, 1, 1,
                "Setup <script>alert('heading')</script>", "setup", 1, 2);
        SectionRecord second = new SectionRecord(11, 1, 10L, 2, 2, "Advanced", "advanced", 3, 4);
        ChunkRecord firstChunk = new ChunkRecord(100, 1, 10L, 1,
                "FIRST_BODY_TEXT <script>alert('body')</script>\nsecond line", 12, "h1",
                ChunkKind.PROSE, 10, 12);
        ChunkRecord secondChunk = new ChunkRecord(101, 1, 11L, 2, "SECOND_BODY_TEXT", 8, "h2",
                ChunkKind.CODE, 20, 22);
        firstSection = new SectionDetail(first, List.of(firstChunk));
        secondSection = new SectionDetail(second, List.of(secondChunk));
    }

    @Test
    void resolvesADeepLinkBeyondTheDefaultBudget() throws Exception {
        when(documentService.sectionForLines(1L, 20, 22)).thenReturn(Optional.of(2));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(document, List.of(firstSection))));
        when(documentService.get(eq(1L), eq(2), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(document, List.of(secondSection))));

        MvcResult response = mockMvc.perform(get("/document/1").param("lines", "L20-L22"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("SECOND_BODY_TEXT");
        assertThat(html).contains("id=\"L20-L22\"");
        assertThat(html).doesNotContain("FIRST_BODY_TEXT");
        assertThat(html).contains("href=\"#L10-L12\"");
    }

    @Test
    void rendersACitedChunkBeyondTheBudgetAndHighlightsIt() throws Exception {
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, secondSection));
        ChunkRecord target = secondSection.chunks().get(0);
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(outline));
        when(documentService.getChunkFocus(1L, 101L, 2000))
                .thenReturn(Optional.of(new ChunkFocus(document, secondSection, target)));

        MvcResult response = mockMvc.perform(get("/document/1").param("chunk", "101"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("SECOND_BODY_TEXT");
        assertThat(html).doesNotContain("FIRST_BODY_TEXT");
        assertThat(html).contains("class=\"chunk is-cited\" id=\"L20-L22\" data-chunk-id=\"101\"");
        assertThat(html).contains("<span class=\"chunk-anchor\" id=\"chunk-101\"></span>");
    }

    @Test
    void explicitChunkWinsOverSectionAndLines() throws Exception {
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, secondSection));
        ChunkRecord target = secondSection.chunks().get(0);
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(outline));
        when(documentService.getChunkFocus(1L, 101L, 2000))
                .thenReturn(Optional.of(new ChunkFocus(document, secondSection, target)));

        MvcResult response = mockMvc.perform(get("/document/1")
                        .param("chunk", "101")
                        .param("section", "1")
                        .param("lines", "L10-L12"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("SECOND_BODY_TEXT");
        assertThat(html).doesNotContain("FIRST_BODY_TEXT");
    }

    @Test
    void unknownChunkFallsBackWithout404() throws Exception {
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, secondSection));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(outline));
        when(documentService.getChunkFocus(1L, 999L, 2000)).thenReturn(Optional.empty());

        MvcResult response = mockMvc.perform(get("/document/1").param("chunk", "999"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("FIRST_BODY_TEXT");
        assertThat(html).contains("SECOND_BODY_TEXT");
        assertThat(html).doesNotContain("is-cited");
    }

    @Test
    void sectionlessCitedChunkRendersAStandalonePassage() throws Exception {
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, secondSection));
        ChunkRecord standalone = new ChunkRecord(102, 1, null, 3,
                "STANDALONE <script>alert('body')</script>", 8, "h3", ChunkKind.PROSE, 40, 42);
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(outline));
        when(documentService.getChunkFocus(1L, 102L, 2000))
                .thenReturn(Optional.of(new ChunkFocus(document, null, standalone)));

        MvcResult response = mockMvc.perform(get("/document/1").param("chunk", "102"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("class=\"card section-card standalone-chunk\"");
        assertThat(html).contains("<h2 id=\"cited-passage-title\">Cited passage</h2>");
        assertThat(html).contains("STANDALONE &lt;script&gt;alert(&#39;body&#39;)&lt;/script&gt;");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).contains("is-cited");
        assertThat(html).doesNotContain("FIRST_BODY_TEXT");
        assertThat(html).doesNotContain("SECOND_BODY_TEXT");
    }

    @Test
    void legacyLinesLinkResolvesTheChunkAndHighlightsIt() throws Exception {
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, secondSection));
        ChunkRecord target = secondSection.chunks().get(0);
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(outline));
        when(documentService.chunkForLines(1L, 20, 22)).thenReturn(Optional.of(target));
        when(documentService.getChunkFocus(1L, 101L, 2000))
                .thenReturn(Optional.of(new ChunkFocus(document, secondSection, target)));

        MvcResult response = mockMvc.perform(get("/document/1").param("lines", "L20-L22"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("SECOND_BODY_TEXT");
        assertThat(html).contains("class=\"chunk is-cited\" id=\"L20-L22\" data-chunk-id=\"101\"");
        assertThat(html).contains("id=\"chunk-101\"");
    }

    @Test
    void rendersListChunksAsListItems() throws Exception {
        SectionRecord listSection = new SectionRecord(12, 1, null, 3, 3, "List", "list", 5, 6);
        ChunkRecord listChunk = new ChunkRecord(102, 1, 12L, 3,
                "- First <b>item</b>\n- Second item", 12, "h3", ChunkKind.LIST, 30, 32);
        SectionDetail detail = new SectionDetail(listSection, List.of(listChunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<ul class=\"chunk-list\">");
        assertThat(html).contains("<li>First &lt;b&gt;item&lt;/b&gt;</li>");
        assertThat(html).contains("<li>Second item</li>");
    }

    @Test
    void rendersOriginalPdfLinks() throws Exception {
        DocumentDetail detail = new DocumentDetail(pdfDocument(), List.of(firstSection, secondSection));
        when(documentService.get(eq(1L), isNull(), eq(2000))).thenReturn(Optional.of(detail));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("href=\"/document/1/pdf\"");
        assertThat(html).contains("Open original PDF");
        assertThat(html).contains("href=\"/document/1/pdf/view?page=1\"");
        assertThat(html).contains("href=\"/document/1/pdf/view?page=3\"");
        assertThat(html).contains("PDF page 1");
    }

    @Test
    void rendersAChunkLevelPdfPageLink() throws Exception {
        SectionRecord pdfSection = new SectionRecord(12, 1, null, 3, 3, "Pdf", "pdf", 40, 42);
        ChunkRecord pdfChunk = new ChunkRecord(102, 1, 12L, 3, "PDF_BODY", 12, "h3",
                ChunkKind.PROSE, 30, 32, 41, 42);
        SectionDetail detail = new SectionDetail(pdfSection, List.of(pdfChunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains(">PDF p. 41</a>");
        assertThat(html).contains("href=\"/document/1/pdf/view?page=41\"");
    }

    @Test
    void rendersReaderShellHeaderOutlineSectionsAndCitations() throws Exception {
        DocumentDetail detail = new DocumentDetail(document, List.of(firstSection, secondSection));
        when(documentService.get(eq(1L), isNull(), eq(2000))).thenReturn(Optional.of(detail));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains(
                "<title>CICS &lt;script&gt;alert(&#39;title&#39;)&lt;/script&gt; Guide &middot; kb</title>");
        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/assets/app.css\">");
        assertThat(html).contains("<script defer src=\"/assets/app.js\"></script>");
        assertThat(html).doesNotContain("<style>");
        assertThat(html).contains("<header class=\"site-header\">");
        assertThat(html).doesNotContain("aria-current=\"page\"");
        assertThat(html).contains("<footer class=\"site-footer\">");

        assertThat(html).contains("<header class=\"card doc-header\">");
        assertThat(html).contains("<p class=\"eyebrow\">Document <code>1</code></p>");
        assertThat(html).contains("<h1>CICS &lt;script&gt;alert(&#39;title&#39;)&lt;/script&gt; Guide</h1>");
        assertThat(html).contains("<p class=\"doc-byline\">cics 6.1</p>");
        assertThat(html).contains("<span class=\"meta-label\">Language</span>en</span>");
        assertThat(html).contains(
                "<span class=\"meta-label\">License</span><code>IBM_INTERNAL</code></span>");
        assertThat(html).contains("<span class=\"meta-label\">Status</span>"
                + "<span class=\"badge badge-neutral\">ACTIVE</span>");
        assertThat(html).contains("<p class=\"doc-uri\"><span class=\"meta-label\">URI</span>"
                + "<code>https://example.test/doc/1</code></p>");
        assertThat(html).contains("data-copy=\"/document/1\"");
        assertThat(html).contains("Copy document link");
        assertThat(html).contains("href=\"/search\">Back to search</a>");

        assertThat(html).contains("<aside class=\"doc-outline\"");
        assertThat(html).contains("<nav class=\"outline-card\" aria-label=\"Document outline\">");
        assertThat(html).contains("<h2 id=\"outline-title\">Outline</h2>");
        assertThat(html).contains("href=\"#L10-L12\"");
        assertThat(html).contains("href=\"#L20-L22\"");
        assertThat(html).contains("pages 1-2 &middot; lines 10-12");
        assertThat(html).contains("pages 3-4 &middot; lines 20-22");
        assertThat(html).contains("Setup &lt;script&gt;alert(&#39;heading&#39;)&lt;/script&gt;");
        assertThat(html).doesNotContain("<script>alert");

        assertThat(html).contains("<div class=\"doc-layout\">");
        assertThat(html).contains("<article class=\"card section-card\" aria-labelledby=\"section-1\">");
        assertThat(html).contains("<h2 id=\"section-1\">"
                + "Setup &lt;script&gt;alert(&#39;heading&#39;)&lt;/script&gt;</h2>");
        assertThat(html).contains("<span class=\"badge badge-neutral\">pages 1-2</span>");
        assertThat(html).contains("level 1 &middot; lines 10-12 &middot; anchor setup");
        assertThat(html).contains("level 2 &middot; lines 20-22 &middot; anchor advanced");

        assertThat(html).contains("<div class=\"chunk\" id=\"L10-L12\" data-chunk-id=\"100\">");
        assertThat(html).contains("<div class=\"chunk\" id=\"L20-L22\" data-chunk-id=\"101\">");
        assertThat(html).contains("<code>L10-L12</code>");
        assertThat(html).contains("[1:L10-L12]");
        assertThat(html).contains("[1:L20-L22]");
        assertThat(html).contains("data-copy=\"[1:L10-L12]\"");
        assertThat(html).contains("data-copy=\"[1:L20-L22]\"");
        assertThat(html).contains("<p class=\"prose\">FIRST_BODY_TEXT "
                + "&lt;script&gt;alert(&#39;body&#39;)&lt;/script&gt;\nsecond line</p>");
        assertThat(html).contains(
                "<pre class=\"code-block\"><code>SECOND_BODY_TEXT</code></pre>");
        assertThat(html).contains("<span class=\"chunk-kind\">code</span>");

        assertThat(html).contains("?section=2&amp;max_tokens=2000#L20-L22");
        assertThat(html).contains("?section=1&amp;max_tokens=2000#L10-L12");
        assertThat(html).contains("&larr; Previous section");
        assertThat(html).contains("Next section &rarr;");
        assertThat(html).contains("<nav class=\"doc-footer-nav\" aria-label=\"Document navigation\">");
        assertThat(html).contains("<nav class=\"breadcrumbs\" aria-label=\"Breadcrumb\">");
        assertThat(html).contains("<span class=\"breadcrumb-current\">Document 1</span>");
        assertThat(html).contains("doc-summary-label\">Sections</span>");
        assertThat(html).contains("doc-summary-label\">Chunks</span>");
        assertThat(html).contains("class=\"section-top\" href=\"#main\"");
    }

    @Test
    void rendersMarkdownTableChunksAsHtmlTables() throws Exception {
        SectionRecord tableSection = new SectionRecord(12, 1, null, 3, 3, "Table", "table", 5, 6);
        ChunkRecord tableChunk = new ChunkRecord(102, 1, 12L, 3,
                "| Name | Value |\n| --- | --- |\n| A | 1 |", 12, "h3",
                ChunkKind.TABLE, 30, 32);
        SectionDetail detail = new SectionDetail(tableSection, List.of(tableChunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<div class=\"table-wrap\">");
        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>Name</th>");
        assertThat(html).contains("<th>Value</th>");
        assertThat(html).contains("<td>A</td>");
        assertThat(html).contains("<td>1</td>");
        assertThat(html).doesNotContain("<p class=\"prose\">| Name | Value |");
    }

    @Test
    void rendersTablesEmbeddedInProseChunks() throws Exception {
        SectionRecord tableSection = new SectionRecord(12, 1, null, 3, 3, "Table", "table", 5, 6);
        ChunkRecord chunk = new ChunkRecord(102, 1, 12L, 3,
                "Intro before the table.\n\n| Name | Value |\n| --- | --- |\n| A | 1 |\n\nOutro after.",
                20, "h3", ChunkKind.PROSE, 30, 36);
        SectionDetail detail = new SectionDetail(tableSection, List.of(chunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<p class=\"prose\">Intro before the table.</p>");
        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<td>A</td>");
        assertThat(html).contains("<p class=\"prose\">Outro after.</p>");
    }

    @Test
    void rendersPdfColumnTablesAsPreformattedText() throws Exception {
        SectionRecord tableSection = new SectionRecord(12, 1, null, 3, 3, "Table", "table", 5, 6);
        ChunkRecord tableChunk = new ChunkRecord(102, 1, 12L, 3,
                "NAME        VALUE\nA           1", 12, "h3",
                ChunkKind.TABLE, 30, 32);
        SectionDetail detail = new SectionDetail(tableSection, List.of(tableChunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<pre class=\"table-block\">NAME        VALUE");
    }

    @Test
    void rendersPdfColumnTablesAsTablesWhenHeaderIsClear() throws Exception {
        SectionRecord tableSection = new SectionRecord(12, 1, null, 3, 3, "Table", "table", 5, 6);
        ChunkRecord tableChunk = new ChunkRecord(102, 1, 12L, 3,
                "Set #       Set name                        Supported\n"
                        + "245        Test for request-to-send received                        Yes\n"
                        + "246        Data mapping                        No", 12, "h3",
                ChunkKind.TABLE, 30, 32);
        SectionDetail detail = new SectionDetail(tableSection, List.of(tableChunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<table class=\"data-table\">");
        assertThat(html).contains("<th>Set #</th>");
        assertThat(html).contains("<th>Set name</th>");
        assertThat(html).contains("<td>245</td>");
        assertThat(html).contains("<td>Test for request-to-send received</td>");
        assertThat(html).contains("<td>Yes</td>");
        assertThat(html).doesNotContain("<pre class=\"table-block\">");
    }

    @Test
    void selectedSectionRendersItsBodyAndPrevNextWithClampedBudget() throws Exception {
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, secondSection));
        DocumentDetail selected = new DocumentDetail(document, List.of(secondSection));
        when(documentService.get(eq(1L), isNull(), eq(100))).thenReturn(Optional.of(outline));
        when(documentService.get(eq(1L), eq(2), eq(100))).thenReturn(Optional.of(selected));

        MvcResult response = mockMvc.perform(get("/document/1")
                        .param("section", "2")
                        .param("max_tokens", "1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("SECOND_BODY_TEXT");
        assertThat(html).doesNotContain("FIRST_BODY_TEXT");
        assertThat(html).contains("id=\"L20-L22\"");
        assertThat(html).contains("?section=1&amp;max_tokens=100#L10-L12");
        assertThat(html).contains("href=\"#L10-L12\"");
        assertThat(html).contains("aria-labelledby=\"section-2\"");
    }

    @Test
    void missingSelectedSectionKeepsTheOutlineAndOffersFullDocument() throws Exception {
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, secondSection));
        when(documentService.get(eq(1L), isNull(), eq(2000))).thenReturn(Optional.of(outline));
        when(documentService.get(eq(1L), eq(9), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(document, List.of())));

        MvcResult response = mockMvc.perform(get("/document/1").param("section", "9"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("Section not found");
        assertThat(html).contains("Section 9 was not found in this document.");
        assertThat(html).contains("href=\"/document/1?max_tokens=2000\"");
        assertThat(html).contains("href=\"#L10-L12\"");
    }

    @Test
    void fullDocumentViewSkipsChunklessParentSections() throws Exception {
        SectionRecord parent = new SectionRecord(9, 1, null, 3, 1, "Chapter 1", "chapter-1", 1, 9);
        SectionDetail chunkless = new SectionDetail(parent, List.of());
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, chunkless, secondSection));
        when(documentService.get(eq(1L), isNull(), eq(2000))).thenReturn(Optional.of(outline));

        String html = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("FIRST_BODY_TEXT");
        assertThat(html).contains("SECOND_BODY_TEXT");
        assertThat(html).doesNotContain("aria-labelledby=\"section-3\"");
        assertThat(html).doesNotContain("No chunks are indexed for this section");
        assertThat(html).doesNotContain("token budget");
    }

    @Test
    void selectedChunklessSectionExplainsMissingChunksWithoutBlamingTheBudget() throws Exception {
        SectionRecord parent = new SectionRecord(9, 1, null, 3, 1, "Chapter 1", "chapter-1", 1, 9);
        SectionDetail chunkless = new SectionDetail(parent, List.of());
        DocumentDetail outline = new DocumentDetail(document, List.of(firstSection, chunkless));
        when(documentService.get(eq(1L), isNull(), eq(2000))).thenReturn(Optional.of(outline));
        when(documentService.get(eq(1L), eq(3), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(document, List.of(chunkless))));

        String html = mockMvc.perform(get("/document/1").param("section", "3"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("aria-labelledby=\"section-3\"");
        assertThat(html).contains("No chunks are indexed for this section.");
        assertThat(html).doesNotContain("token budget");
    }

    @Test
    void documentWithoutAnyChunksSaysSoOnce() throws Exception {
        SectionRecord parent = new SectionRecord(9, 1, null, 3, 1, "Chapter 1", "chapter-1", 1, 9);
        SectionDetail chunkless = new SectionDetail(parent, List.of());
        DocumentDetail outline = new DocumentDetail(document, List.of(chunkless));
        when(documentService.get(eq(1L), isNull(), eq(2000))).thenReturn(Optional.of(outline));

        String html = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("No chunks are indexed for this document.");
        assertThat(html).doesNotContain("token budget");
    }

    @Test
    void rendersStoredPresentationAndSourceLineLinkInTheReader() throws Exception {
        SectionRecord section = new SectionRecord(12, 1, null, 3, 3, "Source", "source", 5, 6);
        ChunkRecord chunk = new ChunkRecord(103, 1, 12L, 3, "RAW_TEXT", 12, "h3",
                ChunkKind.PROSE, 30, 32, null, null, 42, 44,
                "<div class=\"chunk-presentation\">RENDERED_READER</div>");
        SectionDetail detail = new SectionDetail(section, List.of(chunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<div class=\"chunk-presentation\">RENDERED_READER</div>");
        assertThat(html).doesNotContain("RAW_TEXT");
        assertThat(html).doesNotContain("<p class=\"prose\">RAW_TEXT");
        assertThat(html).contains(
                "<a class=\"source-page-link\" href=\"/document/1/source?line=42#L42\"");
        assertThat(html).contains(">Source L42-L44</a>");
    }

    @Test
    void rendersFiguresForChunkPagesAndOmitsOtherPagesAndDuplicateBlobs() throws Exception {
        DocumentAssetRepository assets = mock(DocumentAssetRepository.class);
        when(assets.findByDocId(1L)).thenReturn(List.of(
                new DocumentAsset(1L, "pdf/page-2/image-0.png", "blob/a", "image/png", 10),
                new DocumentAsset(1L, "pdf/page-2/image-1.png", "blob/a", "image/png", 10),
                new DocumentAsset(1L, "pdf/page-9/image-0.png", "blob/b", "image/png", 10)));
        MockMvc withAssets = MockMvcBuilders
                .standaloneSetup(new DocumentPageController(documentService, assets)).build();
        SectionRecord section = new SectionRecord(12, 1, null, 3, 3, "Figures", "figures", 2, 2);
        ChunkRecord chunk = new ChunkRecord(104, 1, 12L, 3, "Figure text", 8, "h4",
                ChunkKind.PROSE, 30, 32, 2, 2);
        SectionDetail detail = new SectionDetail(section, List.of(chunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        String html = withAssets.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<div class=\"chunk-figures\">");
        assertThat(html).contains("<figure class=\"chunk-figure\">");
        assertThat(html).contains("loading=\"lazy\"");
        assertThat(html).contains("src=\"/document/1/asset?path=pdf%2Fpage-2%2Fimage-0.png\"");
        assertThat(html).contains("<figcaption>p. 2</figcaption>");
        assertThat(html).doesNotContain("pdf%2Fpage-2%2Fimage-1.png");
        assertThat(html).doesNotContain("pdf%2Fpage-9%2Fimage-0.png");
        assertThat(html).doesNotContain("p. 9");
    }

    @Test
    void rendersDetectedDiagramsInlineUnderTheChunk() throws Exception {
        DocumentAssetRepository assets = mock(DocumentAssetRepository.class);
        when(assets.findByDocId(1L)).thenReturn(List.of(
                new DocumentAsset(1L, "pdf/diagram/page-2/0.png", "blob/diag", "image/png", 10),
                new DocumentAsset(1L, "pdf/diagram/page-9/0.png", "blob/other", "image/png", 10)));
        MockMvc withAssets = MockMvcBuilders
                .standaloneSetup(new DocumentPageController(documentService, assets)).build();
        SectionRecord section = new SectionRecord(12, 1, null, 3, 3, "Figures", "figures", 2, 2);
        ChunkRecord chunk = new ChunkRecord(105, 1, 12L, 3, "Diagram text", 8, "h4",
                ChunkKind.PROSE, 30, 32, 2, 2);
        SectionDetail detail = new SectionDetail(section, List.of(chunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        String html = withAssets.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<div class=\"chunk-diagrams\">");
        assertThat(html).contains("<figure class=\"diagram-figure\">");
        assertThat(html).contains("loading=\"lazy\"");
        assertThat(html).contains(
                "src=\"/document/1/asset?path=pdf%2Fdiagram%2Fpage-2%2F0.png\"");
        assertThat(html).contains("<figcaption>p. 2</figcaption>");
        assertThat(html).doesNotContain("pdf%2Fdiagram%2Fpage-9%2F0.png");
        assertThat(html).doesNotContain("<div class=\"chunk-figures\">");
    }

    @Test
    void assignsDiagramTextToTheOwningChunkAndPlacesItAfterTheSyntaxBlock() throws Exception {
        DocumentAssetRepository assets = mock(DocumentAssetRepository.class);
        when(assets.findByDocId(1L)).thenReturn(List.of(
                new DocumentAsset(1L, "pdf/diagram/page-2/0.png", "blob/diag", "image/png", 10,
                        "Format\nCONTINUE")));
        MockMvc withAssets = MockMvcBuilders
                .standaloneSetup(new DocumentPageController(documentService, assets)).build();
        SectionRecord section = new SectionRecord(12, 1, null, 3, 3, "Figures", "figures", 2, 2);
        ChunkRecord first = new ChunkRecord(105, 1, 12L, 3,
                "The COMPUTE statement assigns a value.", 8, "h4",
                ChunkKind.PROSE, 30, 32, 2, 2, null, null,
                "<pre class=\"code-block syntax-block\"><code>COMPUTE</code></pre>"
                        + "<p>After the format.</p>");
        ChunkRecord second = new ChunkRecord(106, 1, 12L, 4,
                "The CONTINUE statement is a no operation statement. CONTINUE", 8, "h4",
                ChunkKind.PROSE, 33, 35, 2, 2);
        SectionDetail detail = new SectionDetail(section, List.of(first, second));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        String html = withAssets.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).containsOnlyOnce("<div class=\"chunk-diagrams\">");
        String firstChunk = html.substring(html.indexOf("data-chunk-id=\"105\""),
                html.indexOf("data-chunk-id=\"106\""));
        String secondChunk = html.substring(html.indexOf("data-chunk-id=\"106\""));
        assertThat(firstChunk).doesNotContain("diagram-figure");
        assertThat(secondChunk).contains("diagram-figure");
    }

    @Test
    void hidesADiagramWhoseChunkIsNotRendered() throws Exception {
        DocumentAssetRepository assets = mock(DocumentAssetRepository.class);
        when(assets.findByDocId(1L)).thenReturn(List.of(
                new DocumentAsset(1L, "pdf/diagram/page-2/1.png", "blob/diag", "image/png", 10,
                        "Format\nCONTINUE")));
        MockMvc withAssets = MockMvcBuilders
                .standaloneSetup(new DocumentPageController(documentService, assets)).build();
        SectionRecord section = new SectionRecord(12, 1, null, 3, 3, "Figures", "figures", 2, 2);
        ChunkRecord compute = new ChunkRecord(105, 1, 12L, 3,
                "The COMPUTE statement assigns a value.", 8, "h4",
                ChunkKind.PROSE, 30, 32, 2, 2);
        SectionDetail detail = new SectionDetail(section, List.of(compute));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        String html = withAssets.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).doesNotContain("chunk-diagrams");
    }

    @Test
    void insertsTheDiagramAfterTheSyntaxBlock() throws Exception {
        DocumentAssetRepository assets = mock(DocumentAssetRepository.class);
        when(assets.findByDocId(1L)).thenReturn(List.of(
                new DocumentAsset(1L, "pdf/diagram/page-2/0.png", "blob/diag", "image/png", 10,
                        "COMPUTE")));
        MockMvc withAssets = MockMvcBuilders
                .standaloneSetup(new DocumentPageController(documentService, assets)).build();
        SectionRecord section = new SectionRecord(12, 1, null, 3, 3, "Figures", "figures", 2, 2);
        ChunkRecord chunk = new ChunkRecord(105, 1, 12L, 3,
                "The COMPUTE statement assigns a value. COMPUTE", 8, "h4",
                ChunkKind.PROSE, 30, 32, 2, 2, null, null,
                "<pre class=\"code-block syntax-block\"><code>COMPUTE</code></pre>"
                        + "<p>After the format.</p>");
        SectionDetail detail = new SectionDetail(section, List.of(chunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        String html = withAssets.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        int syntaxEnd = html.indexOf("</pre>");
        int diagram = html.indexOf("<div class=\"chunk-diagrams\">");
        int afterFormat = html.indexOf("<p>After the format.</p>");
        assertThat(html).contains(
                "<pre class=\"code-block syntax-block visually-hidden\">");
        assertThat(syntaxEnd).isGreaterThanOrEqualTo(0);
        assertThat(diagram).isGreaterThan(syntaxEnd);
        assertThat(diagram).isLessThan(afterFormat);
    }

    @Test
    void unrelatedFigurePageLeavesTheChunkWithoutAGallery() throws Exception {
        DocumentAssetRepository assets = mock(DocumentAssetRepository.class);
        when(assets.findByDocId(1L)).thenReturn(List.of(
                new DocumentAsset(1L, "pdf/page-9/image-0.png", "blob/b", "image/png", 10)));
        MockMvc withAssets = MockMvcBuilders
                .standaloneSetup(new DocumentPageController(documentService, assets)).build();
        SectionRecord section = new SectionRecord(12, 1, null, 3, 3, "Figures", "figures", 2, 2);
        ChunkRecord chunk = new ChunkRecord(104, 1, 12L, 3, "No figures here", 8, "h4",
                ChunkKind.PROSE, 30, 32, 2, 2);
        SectionDetail detail = new SectionDetail(section, List.of(chunk));
        when(documentService.get(eq(1L), isNull(), eq(2000)))
                .thenReturn(Optional.of(new DocumentDetail(pdfDocument(), List.of(detail))));

        String html = withAssets.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).doesNotContain("chunk-figures");
    }

    @Test
    void returnsTheSharedNotFoundPage() throws Exception {
        when(documentService.get(eq(99L), isNull(), eq(2000))).thenReturn(Optional.empty());

        MvcResult response = mockMvc.perform(get("/document/99"))
                .andExpect(status().isNotFound())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains("<title>kb document not found</title>");
        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/assets/app.css\">");
        assertThat(html).contains("<script defer src=\"/assets/app.js\"></script>");
        assertThat(html).doesNotContain("<style>");
        assertThat(html).contains("<header class=\"site-header\">");
        assertThat(html).doesNotContain("aria-current=\"page\"");
        assertThat(html).contains("Document not found");
        assertThat(html).contains("No document with id <code>99</code>");
        assertThat(html).contains("href=\"/search\"");
        assertThat(html).contains("href=\"/\"");

        MvcResult invalid = mockMvc.perform(get("/document/not-a-number"))
                .andExpect(status().isNotFound())
                .andReturn();
        String invalidHtml = invalid.getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(invalidHtml).contains("No document with id <code>not-a-number</code>");
        assertThat(invalidHtml).contains("href=\"/search\"");
    }

    private static DocumentRecord pdfDocument() {
        return new DocumentRecord(1, 7, "external-1", "https://example.test/doc/1.pdf",
                "CICS <script>alert('title')</script> Guide", "cics", "6.1", "en",
                "application/pdf", "IBM_INTERNAL", "hash", "etag", "2026-10-24T09:00:00Z",
                "ab/hash", 3, DocumentStatus.ACTIVE,
                Instant.parse("2026-10-24T09:00:00Z"),
                Instant.parse("2026-10-24T10:00:00Z"));
    }
}
