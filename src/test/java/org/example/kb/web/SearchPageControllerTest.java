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
    void groupsHitsByDocumentAndEscapesDynamicValues() throws Exception {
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

        MvcResult response = mockMvc.perform(get("/search")
                        .param("q", "cics <script>")
                        .param("product", "cics")
                        .param("top_k", "4"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<title>kb search</title>");
        assertThat(html).contains("original_query");
        assertThat(html).contains("expanded_query");
        assertThat(html).contains("mode_used");
        assertThat(html).contains("total_matches");
        assertThat(html).contains("&lt;script&gt;alert(&#39;title&#39;)&lt;/script&gt;");
        assertThat(html).contains("&lt;script&gt;alert(&#39;snippet&#39;)&lt;/script&gt;");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).contains("1 &middot; CICS &lt;script&gt;");
        assertThat(html).contains("2 &middot; DB2 Guide");
        assertThat(html).contains("[1:L10-L12]");
        assertThat(html).contains("[1:L20-L22]");
        assertThat(html).contains("[2:L1-L4]");
        assertThat(html).contains("href=\"/document/1?lines=L10-L12#L10-L12\"");
        assertThat(html).contains("href=\"/document/1?lines=L20-L22#L20-L22\"");
        assertThat(html).contains("href=\"/document/2?lines=L1-L4#L1-L4\"");
        assertThat(html).contains("cics 6.1");
        assertThat(html).contains("Setup &lt;script&gt;");

        int firstDocument = html.indexOf("1 &middot; CICS");
        int secondDocument = html.indexOf("2 &middot; DB2 Guide");
        assertThat(firstDocument).isGreaterThanOrEqualTo(0);
        assertThat(secondDocument).isGreaterThan(firstDocument);
        assertThat(html.indexOf("href=\"/document/1?lines=L10-L12#L10-L12\""))
                .isLessThan(html.indexOf("href=\"/document/1?lines=L20-L22#L20-L22\""));

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captor.capture());
        assertThat(captor.getValue().topK()).isEqualTo(4);
        assertThat(captor.getValue().mode()).isEqualTo("hybrid");
        assertThat(captor.getValue().product()).isEqualTo("cics");
        assertThat(captor.getValue().maxSnippetTokens()).isEqualTo(300);
    }

    @Test
    void rendersZeroHitStateAndClampsTopK() throws Exception {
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
        assertThat(html).contains("total_matches=0");
        assertThat(html).contains("Try a different product or filter");
        assertThat(html).contains("mode=keyword");
        assertThat(html).contains("name=\"top_k\" min=\"1\" max=\"20\" value=\"20\"");

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captor.capture());
        assertThat(captor.getValue().topK()).isEqualTo(20);
    }

    @Test
    void blankQueryShowsEmptyFormWithoutSearching() throws Exception {
        MvcResult response = mockMvc.perform(get("/search").param("q", "   "))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<form method=\"get\" action=\"/search\">");
        assertThat(html).contains("Enter a query to search the knowledge base.");
        assertThat(html).contains("name=\"q\" value=\"   \"");
        verify(searchService, never()).search(any(SearchRequest.class));
    }
}
