package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.util.List;

import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.DocumentSummary;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.search.SearchFilterOptions;
import io.github.dkruempe.kb.search.SearchFilterService;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DocumentsPageControllerTest {

    private DocumentRepository documents;
    private SourceRepository sources;
    private SearchFilterService filters;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        documents = mock(DocumentRepository.class);
        sources = mock(SourceRepository.class);
        filters = mock(SearchFilterService.class);
        when(filters.options()).thenReturn(SearchFilterOptions.merge(
                List.of("db2-luw", "cics"), List.of("en"), List.of("IBM_INTERNAL")));
        when(sources.findAllSummaries()).thenReturn(List.of(
                new SourceSummary(1, SourceKind.PDF_DIR, "ibm-db2", "/docs/db2",
                        "IBM_INTERNAL", true, null, 3)));
        mockMvc = MockMvcBuilders.standaloneSetup(
                new DocumentsPageController(documents, sources, filters)).build();
    }

    @Test
    void listsActiveDocumentsWithFiltersPagingAndEscaping() throws Exception {
        List<DocumentSummary> rows = List.of(
                new DocumentSummary(7, "DB2 <script>alert(1)</script>", "file:/docs/db2/a.pdf",
                        "db2-luw", "11.5", "en", DocumentStatus.ACTIVE, 42, "ibm-db2"),
                new DocumentSummary(8, "DB2 tuning", "file:/docs/db2/b.pdf",
                        "db2-luw", "11.5", "en", DocumentStatus.ACTIVE, 12, "ibm-db2"));
        when(documents.countSummaries(any(), anyList(), any(), eq(DocumentStatus.ACTIVE)))
                .thenReturn(2L);
        when(documents.findSummaries(any(), anyList(), any(), eq(DocumentStatus.ACTIVE),
                eq(DocumentsPageController.PAGE_SIZE), eq(0))).thenReturn(rows);

        MvcResult response = mockMvc.perform(get("/documents")
                        .param("product", "db2")
                        .param("lang", "en")
                        .param("source", "ibm-db2"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains("<title>kb documents</title>");
        assertThat(html).contains(
                "<a class=\"nav-link is-active\" href=\"/documents\" aria-current=\"page\">Documents</a>");
        assertThat(html).contains("2 active documents");
        assertThat(html).contains("href=\"/document/7\"");
        assertThat(html).contains("href=\"/document/8\"");
        assertThat(html).contains("db2-luw 11.5");
        assertThat(html).contains("ibm-db2");
        assertThat(html).doesNotContain("<script>alert(1)");
        assertThat(html).contains("&lt;script&gt;alert(1)&lt;/script&gt;");
        assertThat(html).contains("<option value=\"db2\" selected>Db2 (both platforms)</option>");
        assertThat(html).contains("<option value=\"en\" selected>English</option>");
        assertThat(html).contains(
                "<option value=\"ibm-db2\" selected>ibm-db2</option>");
        assertThat(html).contains("Product: db2");
        assertThat(html).contains("Only ACTIVE documents are shown");

        verify(documents).countSummaries(eq("ibm-db2"),
                eq(List.of("db2-luw", "db2-zos")), eq("en"), eq(DocumentStatus.ACTIVE));
    }

    @Test
    void secondPageLinksForwardAndBackWithoutLosingFilters() throws Exception {
        when(documents.countSummaries(any(), anyList(), any(), eq(DocumentStatus.ACTIVE)))
                .thenReturn(30L);
        when(documents.findSummaries(any(), anyList(), any(), eq(DocumentStatus.ACTIVE),
                eq(DocumentsPageController.PAGE_SIZE), eq(25))).thenReturn(List.of(
                        new DocumentSummary(31, "Doc 31", null, "cics", null, "en",
                                DocumentStatus.ACTIVE, 3, "ibm-cics")));

        String html = mockMvc.perform(get("/documents")
                        .param("product", "cics")
                        .param("page", "2"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("Page 2 of 2");
        assertThat(html).contains("href=\"/documents?product=cics\"");
        assertThat(html).contains("aria-disabled=\"true\">Next");
        assertThat(html).contains("Page 2 of 2");
    }

    @Test
    void emptyResultOffersClearAndSearchActions() throws Exception {
        when(documents.countSummaries(any(), anyList(), any(), eq(DocumentStatus.ACTIVE)))
                .thenReturn(0L);

        String html = mockMvc.perform(get("/documents").param("lang", "de"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("No active documents match these filters.");
        assertThat(html).contains("href=\"/documents\">Clear filters</a>");
        assertThat(html).contains("href=\"/search\">Search instead</a>");
    }

    @Test
    void repositoryFailureRendersAStableErrorInsteadOfAStackTrace() throws Exception {
        when(documents.countSummaries(any(), anyList(), any(), eq(DocumentStatus.ACTIVE)))
                .thenThrow(new RuntimeException("derby offline"));

        String html = mockMvc.perform(get("/documents"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("Document list unavailable");
        assertThat(html).contains("KB_HOME/logs/kb.log");
        assertThat(html).doesNotContain("derby offline");
    }
}
