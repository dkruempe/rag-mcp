package org.example.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Optional;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * The viewer embeds one page at a time and must stay usable without
 * JavaScript. Tests therefore assert real {@code ?page=N} URLs, the iframe and
 * the escaped document title, not just the script hooks.
 */
class DocumentPdfViewerControllerTest {

    private DocumentRepository documents;
    private ChunkRepository chunks;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        documents = mock(DocumentRepository.class);
        chunks = mock(ChunkRepository.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new DocumentPdfViewerController(documents, chunks))
                .build();
    }

    @Test
    void rendersPageOneByDefaultWithIframeToolbarAndEscapedTitle() throws Exception {
        stubDocument(pdfDocument(1, "CICS <script>alert('title')</script> Guide"));
        when(chunks.maxPageByDocId(1L)).thenReturn(42);

        String html = html(get("/document/1/pdf/view"));

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains("<title>CICS &lt;script&gt;alert(&#39;title&#39;)"
                + "&lt;/script&gt; Guide &middot; PDF page 1 &middot; kb</title>");
        assertThat(html).contains("<h1>CICS &lt;script&gt;alert(&#39;title&#39;)"
                + "&lt;/script&gt; Guide</h1>");
        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/assets/app.css\">");
        assertThat(html).contains("<script defer src=\"/assets/app.js\"></script>");

        assertThat(html).contains("<div class=\"pdf-viewer\" data-pdf-viewer data-page=\"1\""
                + " data-page-count=\"42\""
                + " data-page-template=\"/document/1/pdf/page/{page}\""
                + " data-view-template=\"/document/1/pdf/view?page={page}\">");
        assertThat(html).contains("<div class=\"pdf-toolbar\" role=\"group\""
                + " aria-label=\"PDF page navigation\">");
        assertThat(html).contains("<iframe class=\"pdf-page-frame\""
                + " src=\"/document/1/pdf/page/1\" title=\"PDF page 1\" loading=\"eager\">"
                + "</iframe>");
        assertThat(html).contains("Document <code>1</code>");
        assertThat(html).contains("Page 1 of 42");
        assertThat(html).contains("href=\"/document/1/pdf\" target=\"_blank\""
                + " rel=\"noopener\">Open original PDF</a>");
        assertThat(html).contains("href=\"/document/1\">Back to document</a>");

        // No inline handlers or scripts beyond the shared deferred asset.
        assertThat(html).doesNotContain("onclick=");
        assertThat(html).doesNotContain("onload=");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(countOccurrences(html, "<script")).isEqualTo(1);
    }

    @Test
    void firstPageDisablesPreviousAndLinksNextWithoutJavaScript() throws Exception {
        stubDocument(pdfDocument(1, "Manual"));
        when(chunks.maxPageByDocId(1L)).thenReturn(42);

        String html = html(get("/document/1/pdf/view?page=1"));

        assertThat(html).contains("<a class=\"btn pdf-nav\" data-pdf-prev"
                + " aria-disabled=\"true\">&larr; Previous page</a>");
        assertThat(html).contains("<a class=\"btn pdf-nav\" data-pdf-next"
                + " href=\"/document/1/pdf/view?page=2\">Next page &rarr;</a>");
        assertThat(html).doesNotContain("/pdf/view?page=0");
    }

    @Test
    void middlePageLinksBothDirectionsAndEchoesThePage() throws Exception {
        stubDocument(pdfDocument(1, "Manual"));
        when(chunks.maxPageByDocId(1L)).thenReturn(42);

        String html = html(get("/document/1/pdf/view?page=5"));

        assertThat(html).contains("data-page=\"5\"");
        assertThat(html).contains("src=\"/document/1/pdf/page/5\"");
        assertThat(html).contains("value=\"5\"");
        assertThat(html).contains("max=\"42\"");
        assertThat(html).contains("Page 5 of 42");
        assertThat(html).contains("<a class=\"btn pdf-nav\" data-pdf-prev"
                + " href=\"/document/1/pdf/view?page=4\">&larr; Previous page</a>");
        assertThat(html).contains("<a class=\"btn pdf-nav\" data-pdf-next"
                + " href=\"/document/1/pdf/view?page=6\">Next page &rarr;</a>");
    }

    @Test
    void lastPageDisablesNext() throws Exception {
        stubDocument(pdfDocument(1, "Manual"));
        when(chunks.maxPageByDocId(1L)).thenReturn(42);

        String html = html(get("/document/1/pdf/view?page=42"));

        assertThat(html).contains("Page 42 of 42");
        assertThat(html).contains("<a class=\"btn pdf-nav\" data-pdf-next"
                + " aria-disabled=\"true\">Next page &rarr;</a>");
        assertThat(html).contains("<a class=\"btn pdf-nav\" data-pdf-prev"
                + " href=\"/document/1/pdf/view?page=41\">&larr; Previous page</a>");
        assertThat(html).doesNotContain("/pdf/view?page=43");
    }

    @Test
    void pageBeyondTheEndClampsToTheLastKnownPage() throws Exception {
        stubDocument(pdfDocument(1, "Manual"));
        when(chunks.maxPageByDocId(1L)).thenReturn(42);

        String html = html(get("/document/1/pdf/view?page=999"));

        assertThat(html).contains("data-page=\"42\"");
        assertThat(html).contains("src=\"/document/1/pdf/page/42\"");
        assertThat(html).contains("Page 42 of 42");
    }

    @Test
    void invalidPageIsNotFound() throws Exception {
        stubDocument(pdfDocument(1, "Manual"));
        when(chunks.maxPageByDocId(1L)).thenReturn(42);

        mockMvc.perform(get("/document/1/pdf/view").param("page", "0"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/document/1/pdf/view").param("page", "-3"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/document/1/pdf/view").param("page", "two"))
                .andExpect(status().isNotFound());
    }

    @Test
    void missingPageMetadataFallsBackToPageOneAndUnboundedNavigation() throws Exception {
        stubDocument(pdfDocument(1, "Manual"));
        when(chunks.maxPageByDocId(1L)).thenReturn(null);

        String html = html(get("/document/1/pdf/view"));

        assertThat(html).contains("data-page=\"1\" data-page-count=\"\"");
        assertThat(html).contains("Page 1</span>");
        assertThat(html).contains("<a class=\"btn pdf-nav\" data-pdf-next"
                + " href=\"/document/1/pdf/view?page=2\">Next page &rarr;</a>");
        assertThat(html).doesNotContain("max=");
    }

    @Test
    void unknownDocumentIsNotFound() throws Exception {
        when(documents.findById(999L)).thenReturn(Optional.empty());

        mockMvc.perform(get("/document/999/pdf/view"))
                .andExpect(status().isNotFound())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andExpect(content().string(org.hamcrest.Matchers
                        .containsString("Document not found")));
    }

    @Test
    void invalidDocumentIdIsNotFoundWithoutRepositoryAccess() throws Exception {
        mockMvc.perform(get("/document/not-a-number/pdf/view"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/document/0/pdf/view"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(documents, chunks);
    }

    @Test
    void documentWithoutPdfOriginalIsNotFound() throws Exception {
        stubDocument(textDocument(1));
        stubDocument(document(2, null, "application/pdf", "https://example.test/doc/2.pdf"));

        mockMvc.perform(get("/document/1/pdf/view")).andExpect(status().isNotFound());
        mockMvc.perform(get("/document/2/pdf/view")).andExpect(status().isNotFound());
    }

    private String html(
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request)
            throws Exception {
        MvcResult response = mockMvc.perform(request)
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.TEXT_HTML))
                .andReturn();
        return response.getResponse().getContentAsString(StandardCharsets.UTF_8);
    }

    private void stubDocument(DocumentRecord document) {
        when(documents.findById(document.id())).thenReturn(Optional.of(document));
    }

    private static int countOccurrences(String value, String needle) {
        int count = 0;
        int index = value.indexOf(needle);
        while (index >= 0) {
            count++;
            index = value.indexOf(needle, index + needle.length());
        }
        return count;
    }

    private static DocumentRecord pdfDocument(long id, String title) {
        return document(id, "/raw/" + id + ".pdf", "application/pdf",
                "https://example.test/doc/" + id + ".pdf", title);
    }

    private static DocumentRecord textDocument(long id) {
        return document(id, "/raw/" + id + ".md", "text/markdown",
                "https://example.test/doc/" + id, "Markdown");
    }

    private static DocumentRecord document(long id, String rawPath, String mime, String uri) {
        return document(id, rawPath, mime, uri, "Manual");
    }

    private static DocumentRecord document(long id, String rawPath, String mime, String uri,
            String title) {
        Instant now = Instant.parse("2026-10-24T09:00:00Z");
        return new DocumentRecord(id, 7, "external-" + id, uri, title, "cics", "6.1", "en", mime,
                "IBM_INTERNAL", "hash", "etag", "2026-10-24T09:00:00Z", rawPath, 3,
                DocumentStatus.ACTIVE, now, now);
    }
}
