package org.example.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;

import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.search.SearchService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SearchPageControllerTest {

    private SearchService searchService;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        searchService = mock(SearchService.class);
        mockMvc = MockMvcBuilders.standaloneSetup(new SearchPageController(searchService)).build();
    }

    @Test
    void rendersSharedShellAndPreservesEveryFilter() throws Exception {
        SearchHit hit = new SearchHit(10, 1, "CICS Guide", "https://example.test/cics",
                "cics", "6.1", "PUBLIC_WEB", "IBM_INTERNAL", "en", "Setup", 0.91,
                "A CICS startup passage.", 10, 12, 412, 415);
        when(searchService.search(any(SearchRequest.class))).thenReturn(new SearchResult(
                "cics start", "cics start transaction", List.of(hit), 12, 1, true, "hybrid",
                Instant.parse("2026-10-25T10:00:00Z")));

        MvcResult response = mockMvc.perform(get("/search")
                        .param("q", "cics start")
                        .param("mode", "hybrid")
                        .param("product", "cics")
                        .param("lang", "en")
                        .param("license_tag", "IBM_INTERNAL")
                        .param("top_k", "4"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains("<title>kb search</title>");
        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/assets/app.css\">");
        assertThat(html).contains("<script defer src=\"/assets/app.js\"></script>");
        assertThat(html).doesNotContain("<style>");
        assertThat(html).contains("<header class=\"site-header\">");
        assertThat(html).contains(
                "<a class=\"nav-link is-active\" href=\"/search\" aria-current=\"page\">Search</a>");
        assertThat(html).contains("<h1 id=\"search-title\">Search the knowledge base</h1>");
        assertThat(html).contains(
                "<form class=\"search-form\" method=\"get\" action=\"/search\" role=\"search\">");
        assertThat(html).contains("id=\"search-q\"");
        assertThat(html).contains("value=\"cics start\"");
        assertThat(html).contains("id=\"filter-product\"");
        assertThat(html).contains(
                "<div class=\"filter-toolbar\" role=\"group\" aria-label=\"Search filters\">");
        assertThat(html).contains("name=\"product\" value=\"cics\"");
        assertThat(html).contains("name=\"lang\" value=\"en\"");
        assertThat(html).contains("name=\"license_tag\" value=\"IBM_INTERNAL\"");
        assertThat(html).contains("<option value=\"hybrid\" selected>Hybrid</option>");
        assertThat(html).contains("name=\"top_k\" min=\"1\" max=\"20\" value=\"4\"");
        assertThat(html).contains("href=\"/search\">Reset filters</a>");

        assertThat(html).contains("<h2 id=\"query-title\">Query transparency</h2>");
        assertThat(html).contains("<dt>Original query</dt>");
        assertThat(html).contains("<dt>Expanded query</dt>");
        assertThat(html).contains("<code>cics start transaction</code>");
        assertThat(html).contains("<dt>Mode used</dt>");
        assertThat(html).contains("<dt>Total matches</dt>");
        assertThat(html).contains("<dd>12</dd>");
        assertThat(html).contains("<dt>Returned</dt>");
        assertThat(html).contains("<dt>Truncated</dt>");
        assertThat(html).contains("<dd>yes</dd>");
        assertThat(html).contains("<dt>Retrieval time</dt>");
        assertThat(html).contains("2026-10-25T10:00:00Z");
        assertThat(html).contains("More matches exist than were returned.");
        assertThat(html).contains("lines 10-12 &middot; S. 412-415");
        assertThat(html).contains("href=\"/document/1/pdf/view?page=412\"");
        assertThat(html).contains("Open PDF page 412");
        assertThat(html).contains("target=\"_blank\" rel=\"noopener\"");

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captor.capture());
        assertThat(captor.getValue().topK()).isEqualTo(4);
        assertThat(captor.getValue().mode()).isEqualTo("hybrid");
        assertThat(captor.getValue().product()).isEqualTo("cics");
        assertThat(captor.getValue().lang()).isEqualTo("en");
        assertThat(captor.getValue().licenseTag()).isEqualTo("IBM_INTERNAL");
        assertThat(captor.getValue().maxSnippetTokens()).isEqualTo(300);
    }

    @Test
    void groupsHitsByDocumentWithRanksCitationsAndEscapedValues() throws Exception {
        SearchHit first = new SearchHit(10, 1, "CICS <script>alert('title')</script>",
                "https://example.test/cics", "cics", "6.1", "PUBLIC_WEB", "IBM_INTERNAL", "en",
                "Setup <script>alert('heading')</script>", 0.91,
                "Use <script>alert('snippet')</script> carefully.", 10, 12);
        SearchHit second = new SearchHit(11, 1, "CICS <script>alert('title')</script>",
                "https://example.test/cics", "cics", "6.1", "PUBLIC_WEB", "IBM_INTERNAL", "en",
                "Advanced", 0.81, "A second chunk in the same document.", 20, 22);
        SearchHit third = new SearchHit(12, 2, "DB2 Guide", "https://example.test/db2",
                "db2", "11.5", "PUBLIC_WEB", "APACHE2", "en", "Install", 0.71,
                "A chunk in another document.", 1, 4);
        SearchResult result = new SearchResult("cics <script>", "cics <script> expansion",
                List.of(first, second, third), 3, 3, false, "hybrid",
                Instant.parse("2026-10-25T10:00:00Z"));
        when(searchService.search(any(SearchRequest.class))).thenReturn(result);

        MvcResult response = mockMvc.perform(get("/search").param("q", "cics <script>"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("CICS &lt;script&gt;alert(&#39;title&#39;)&lt;/script&gt;");
        assertThat(html).contains(
                "Setup &lt;script&gt;alert(&#39;heading&#39;)&lt;/script&gt;");
        assertThat(html).contains(
                "Use &lt;script&gt;alert(&#39;snippet&#39;)&lt;/script&gt; carefully.");
        assertThat(html).doesNotContain("<script>alert");

        assertThat(html).contains("id=\"doc-1-title\"");
        assertThat(html).contains("id=\"doc-2-title\"");
        assertThat(html).contains("Document <code>1</code>");
        assertThat(html).contains("Document <code>2</code>");
        assertThat(html).contains("cics 6.1");
        assertThat(html).contains("db2 11.5");
        assertThat(html).contains("3 hits &middot; 2 documents");

        assertThat(html).contains("title=\"Rank 1\">#1</span>");
        assertThat(html).contains("title=\"Rank 2\">#2</span>");
        assertThat(html).contains("title=\"Rank 3\">#3</span>");
        assertThat(html).contains("score 0.91");
        assertThat(html).contains("lines 10-12");
        // Page ranges are optional: hits without page metadata show no "S." badge.
        assertThat(html).doesNotContain("S. ");

        assertThat(html).contains("[1:L10-L12]");
        assertThat(html).contains("[1:L20-L22]");
        assertThat(html).contains("[2:L1-L4]");
        assertThat(html).contains("data-copy=\"[1:L10-L12]\"");
        assertThat(html).contains("data-copy=\"[1:L20-L22]\"");
        assertThat(html).contains("data-copy=\"[2:L1-L4]\"");

        assertThat(html).contains("href=\"/document/1?chunk=10&amp;lines=L10-L12#chunk-10\"");
        assertThat(html).contains("href=\"/document/1?chunk=11&amp;lines=L20-L22#chunk-11\"");
        assertThat(html).contains("href=\"/document/2?chunk=12&amp;lines=L1-L4#chunk-12\"");
        assertThat(html).contains("Open exact lines");
        assertThat(html).doesNotContain("Open PDF page ");

        int firstDocument = html.indexOf("id=\"doc-1-title\"");
        int secondDocument = html.indexOf("id=\"doc-2-title\"");
        assertThat(firstDocument).isGreaterThanOrEqualTo(0);
        assertThat(secondDocument).isGreaterThan(firstDocument);
        assertThat(html.indexOf("href=\"/document/1?chunk=10&amp;lines=L10-L12#chunk-10\""))
                .isLessThan(html
                        .indexOf("href=\"/document/1?chunk=11&amp;lines=L20-L22#chunk-11\""));
    }

    @Test
    void rendersZeroHitStateWithActionableHintsAndClampsTopK() throws Exception {
        when(searchService.search(any(SearchRequest.class))).thenReturn(
                new SearchResult("nothing", "nothing", List.of(), 0, 0, false, "keyword",
                        Instant.parse("2026-10-25T10:00:00Z")));

        MvcResult response = mockMvc.perform(get("/search")
                        .param("q", "nothing")
                        .param("top_k", "999"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("No hits");
        assertThat(html).contains("No matches for");
        assertThat(html).contains("<code>total_matches=0</code>");
        assertThat(html).contains("Change the <strong>product</strong>");
        assertThat(html).contains("<strong>language</strong>");
        assertThat(html).contains("<strong>license tag</strong>");
        assertThat(html).contains("<code>mode=keyword</code>");
        assertThat(html).contains("Broaden the query");
        assertThat(html).contains("name=\"top_k\" min=\"1\" max=\"20\" value=\"20\"");
        assertThat(html).contains("Start a new search");

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captor.capture());
        assertThat(captor.getValue().topK()).isEqualTo(20);
    }

    @Test
    void blankQueryShowsFormAndStartStateWithoutSearching() throws Exception {
        MvcResult response = mockMvc.perform(get("/search").param("q", "   "))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains(
                "<form class=\"search-form\" method=\"get\" action=\"/search\" role=\"search\">");
        assertThat(html).contains("Enter a query to search the knowledge base.");
        assertThat(html).contains("id=\"search-q\"");
        assertThat(html).contains("value=\"   \"");
        assertThat(html).contains("Getting started");
        verify(searchService, never()).search(any(SearchRequest.class));
    }

    @Test
    void searchFailureKeepsTheFormUsableAndEscapesTheError() throws Exception {
        when(searchService.search(any(SearchRequest.class)))
                .thenThrow(new RuntimeException("index <offline>"));

        MvcResult response = mockMvc.perform(get("/search").param("q", "cics"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains(
                "<form class=\"search-form\" method=\"get\" action=\"/search\" role=\"search\">");
        assertThat(html).contains("value=\"cics\"");
        assertThat(html).contains("role=\"alert\"");
        assertThat(html).contains("Search failed");
        assertThat(html).contains("index &lt;offline&gt;");
        assertThat(html).contains("<code>mode=keyword</code>");
        assertThat(html).doesNotContain("index <offline>");
        assertThat(html).contains("Search the knowledge base");
    }
}
