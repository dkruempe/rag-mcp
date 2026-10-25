package org.example.kb.web;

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

import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.SectionRecord;
import org.example.kb.search.DocumentService;
import org.example.kb.search.DocumentService.DocumentDetail;
import org.example.kb.search.DocumentService.SectionDetail;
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
                "FIRST_BODY_TEXT <script>alert('body')</script>", 12, "h1", ChunkKind.PROSE, 10, 12);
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
    }

    @Test
    void rendersMetadataOutlineAnchorsCitationsAndPrevNext() throws Exception {
        DocumentDetail detail = new DocumentDetail(document, List.of(firstSection, secondSection));
        when(documentService.get(eq(1L), isNull(), eq(2000))).thenReturn(Optional.of(detail));

        MvcResult response = mockMvc.perform(get("/document/1"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<title>kb document</title>");
        assertThat(html).contains("CICS &lt;script&gt;alert(&#39;title&#39;)&lt;/script&gt; Guide");
        assertThat(html).contains("<dt>Product</dt><dd>cics</dd>");
        assertThat(html).contains("<dt>Product version</dt><dd>6.1</dd>");
        assertThat(html).contains("<dt>Language</dt><dd>en</dd>");
        assertThat(html).contains("<dt>License</dt><dd>IBM_INTERNAL</dd>");
        assertThat(html).contains("<dt>Status</dt><dd>ACTIVE</dd>");
        assertThat(html).contains("<dt>URI</dt><dd>https://example.test/doc/1</dd>");
        assertThat(html).contains("Setup &lt;script&gt;alert(&#39;heading&#39;)&lt;/script&gt;");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).contains("href=\"#L10-L12\"");
        assertThat(html).contains("href=\"#L20-L22\"");
        assertThat(html).contains("section 1 &middot; level 1 &middot; pages 1-2");
        assertThat(html).contains("section 2 &middot; level 2 &middot; pages 3-4");
        assertThat(html).contains("<a id=\"L10-L12\"></a>");
        assertThat(html).contains("<a id=\"L20-L22\"></a>");
        assertThat(html).contains("[1:L10-L12]");
        assertThat(html).contains("[1:L20-L22]");
        assertThat(html).contains("FIRST_BODY_TEXT &lt;script&gt;");
        assertThat(html).contains("SECOND_BODY_TEXT");
        assertThat(html).contains("?section=2&amp;max_tokens=2000#L20-L22");
        assertThat(html).contains("?section=1&amp;max_tokens=2000#L10-L12");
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
        assertThat(html).contains("<a id=\"L20-L22\"></a>");
        assertThat(html).contains("?section=1&amp;max_tokens=100#L10-L12");
        assertThat(html).contains("max_tokens=&lt;n&gt;");
        assertThat(html).contains("href=\"#L10-L12\"");
    }

    @Test
    void returnsPlain404WhenDocumentDoesNotExist() throws Exception {
        when(documentService.get(eq(99L), isNull(), eq(2000))).thenReturn(Optional.empty());

        MvcResult response = mockMvc.perform(get("/document/99"))
                .andExpect(status().isNotFound())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<title>kb document not found</title>");
        assertThat(html).contains("Document not found");
        assertThat(html).contains("No document with id <code>99</code>");
        assertThat(html).contains("href=\"/search\"");

        MvcResult invalid = mockMvc.perform(get("/document/not-a-number"))
                .andExpect(status().isNotFound())
                .andReturn();
        assertThat(invalid.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .contains("No document with id <code>not-a-number</code>");
    }
}
