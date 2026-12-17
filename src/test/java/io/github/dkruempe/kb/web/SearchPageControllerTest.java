package io.github.dkruempe.kb.web;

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
import java.util.Map;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.domain.SearchTimings;
import io.github.dkruempe.kb.search.SearchFilterOptions;
import io.github.dkruempe.kb.search.SearchFilterService;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class SearchPageControllerTest {

    private SearchService searchService;
    private SearchFilterService filterService;
    private ChunkRepository chunks;
    private DocumentAssetRepository assets;
    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        searchService = mock(SearchService.class);
        filterService = mock(SearchFilterService.class);
        chunks = mock(ChunkRepository.class);
        assets = mock(DocumentAssetRepository.class);
        when(filterService.options()).thenReturn(SearchFilterOptions.merge(
                List.of("cics", "db2", "internal"), List.of("en", "de"),
                List.of("IBM_INTERNAL", "PUBLIC_WEB")));
        mockMvc = MockMvcBuilders
                .standaloneSetup(new SearchPageController(searchService, filterService, chunks,
                        assets))
                .build();
    }

    @Test
    void rendersSharedShellAndPreservesEveryFilter() throws Exception {
        SearchHit hit = new SearchHit(10, 1, "CICS Guide", "https://example.test/cics",
                "cics", "6.1", "PUBLIC_WEB", "IBM_INTERNAL", "en", "Setup", 0.91,
                "A CICS startup passage.", 10, 12, 412, 415);
        when(searchService.search(any(SearchRequest.class))).thenReturn(new SearchResult(
                "cics start", "cics start transaction", List.of(hit), 12, 1, true, 0, "hybrid",
                Instant.parse("2026-10-25T10:00:00Z"), 12, 0.9, true, "ok", "term",
                false, 0.9, "term", new SearchTimings(42, null, null, null, null, null, null,
                        null, null, 1)));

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
        assertThat(html).contains("<select id=\"filter-product\" name=\"product\">");
        assertThat(html).contains("<select id=\"filter-lang\" name=\"lang\">");
        assertThat(html).contains("<select id=\"filter-license_tag\" name=\"license_tag\">");
        assertThat(html).contains("<option value=\"cics\" selected>CICS</option>");
        assertThat(html).contains("<option value=\"en\" selected>English</option>");
        assertThat(html).contains("<option value=\"IBM_INTERNAL\" selected>IBM_INTERNAL</option>");
        assertThat(html).contains(
                "<option value=\"hybrid\" selected>Hybrid</option>");
        assertThat(html).contains("name=\"top_k\" min=\"1\" max=\"20\" value=\"4\"");
        assertThat(html).contains("href=\"/search?q=cics+start\">Reset filters</a>");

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
        assertThat(html).contains("<dd>42 ms</dd>");
        assertThat(html).contains("More matches exist than were returned.");
        assertThat(html).contains("lines 10-12 &middot; S. 412-415");
        assertThat(html).contains("href=\"/document/1/pdf/view?page=412\"");
        assertThat(html).contains("Open PDF page 412");
        assertThat(html).contains("target=\"_blank\" rel=\"noopener\"");
        assertThat(html).contains(
                "<a class=\"result-doc-action result-doc-pdf\" href=\"/document/1/pdf/view?page=412\"");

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
    void acceptsDeepModeAndPreservesItInTheFilter() throws Exception {
        when(searchService.search(any(SearchRequest.class))).thenReturn(new SearchResult(
                "lock table", "lock table", List.of(), 0, 0, false, "hybrid",
                Instant.parse("2026-10-25T10:00:00Z")));

        MvcResult response = mockMvc.perform(get("/search")
                        .param("q", "lock table")
                        .param("mode", "deep"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<option value=\"deep\" selected>Deep</option>");
        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captor.capture());
        assertThat(captor.getValue().mode()).isEqualTo("deep");
    }

    @Test
    void rendersExcelLikeFilterDropdownsWithDefaultsAndAnyOptions() throws Exception {
        MvcResult response = mockMvc.perform(get("/search"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<option value=\"\">Any product</option>");
        assertThat(html).contains("<option value=\"\">Any language</option>");
        assertThat(html).contains("<option value=\"\">Any license</option>");

        // Built-in products appear even when the database metadata is sparse.
        assertThat(html).contains("<option value=\"spring-boot\">Spring Boot</option>");
        assertThat(html).contains("<option value=\"spring-batch\">Spring Batch</option>");
        assertThat(html).contains("<option value=\"db2\">Db2</option>");
        assertThat(html).contains("<option value=\"cics\">CICS</option>");
        assertThat(html).contains("<option value=\"cobol\">COBOL</option>");
        assertThat(html).contains("<option value=\"zos\">z/OS</option>");
        assertThat(html).contains("<option value=\"internal\">Internal</option>");
        assertThat(html).contains("<option value=\"en\">English</option>");
        assertThat(html).contains("<option value=\"de\">Deutsch</option>");

        // Database-only values are merged in and keep their raw value as label.
        assertThat(html).contains("<option value=\"IBM_INTERNAL\">IBM_INTERNAL</option>");
        assertThat(html).contains("<option value=\"PUBLIC_WEB\">PUBLIC_WEB</option>");

        int products = html.indexOf("id=\"filter-product\"");
        int languages = html.indexOf("id=\"filter-lang\"");
        assertThat(html.substring(products, languages))
                .containsSubsequence("value=\"cics\"", "value=\"db2\"",
                        "value=\"internal\"", "value=\"spring-batch\"", "value=\"spring-boot\"");
        assertThat(html).doesNotContain("<input id=\"filter-product\"");
        verify(filterService).options();
    }

    @Test
    void keepsSelectedFilterValueThatIsMissingFromTheOptionList() throws Exception {
        when(filterService.options()).thenReturn(SearchFilterOptions.merge(
                List.of("cics"), List.of("en"), List.of("IBM_COPYRIGHT")));

        MvcResult response = mockMvc.perform(get("/search")
                        .param("q", "legacy")
                        .param("product", "legacy-product")
                        .param("lang", "fr")
                        .param("license_tag", "OLD_LICENSE"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains(
                "<option value=\"legacy-product\" selected>legacy-product</option>");
        assertThat(html).contains("<option value=\"fr\" selected>fr</option>");
        assertThat(html).contains("<option value=\"OLD_LICENSE\" selected>OLD_LICENSE</option>");
        assertThat(html).contains("<option value=\"\">Any product</option>");
        assertThat(html).contains("<option value=\"spring-batch\">Spring Batch</option>");
        assertThat(html).doesNotContain("<option value=\"cics\" selected>");

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captor.capture());
        assertThat(captor.getValue().product()).isEqualTo("legacy-product");
        assertThat(captor.getValue().lang()).isEqualTo("fr");
        assertThat(captor.getValue().licenseTag()).isEqualTo("OLD_LICENSE");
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

        // Every hit keeps an explicit Open document link, also for HTML documents
        // that have no PDF page metadata.
        assertThat(count(html, "<a class=\"hit-doc\" href=\"/document/1\">Open document</a>"))
                .isEqualTo(2);
        assertThat(count(html, "<a class=\"hit-doc\" href=\"/document/2\">Open document</a>"))
                .isEqualTo(1);
        assertThat(count(html, "<a class=\"result-doc-action\" href=\"/document/1\">Open document</a>"))
                .isEqualTo(1);
        assertThat(count(html, "<a class=\"result-doc-action\" href=\"/document/2\">Open document</a>"))
                .isEqualTo(1);
        assertThat(html).doesNotContain("result-doc-pdf");

        int firstDocument = html.indexOf("id=\"doc-1-title\"");
        int secondDocument = html.indexOf("id=\"doc-2-title\"");
        assertThat(firstDocument).isGreaterThanOrEqualTo(0);
        assertThat(secondDocument).isGreaterThan(firstDocument);
        assertThat(html.indexOf("href=\"/document/1?chunk=10&amp;lines=L10-L12#chunk-10\""))
                .isLessThan(html
                        .indexOf("href=\"/document/1?chunk=11&amp;lines=L20-L22#chunk-11\""));
    }

    @Test
    void groupHeaderOffersDocumentAndPdfPageActions() throws Exception {
        SearchHit hit = new SearchHit(10, 7, "Db2 Codes", "https://example.test/db2",
                "db2", "12", "PDF_DIR", "IBM_COPYRIGHT", "en", "Codes", 0.9,
                "A code sample.", 5, 9, 21, 22);
        when(searchService.search(any(SearchRequest.class))).thenReturn(new SearchResult(
                "db2 codes", "db2 codes", List.of(hit), 1, 1, false, "hybrid",
                Instant.parse("2026-10-25T10:00:00Z")));

        MvcResult response = mockMvc.perform(get("/search").param("q", "db2 codes"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<div class=\"result-doc-actions\">");
        assertThat(html).contains(
                "<a class=\"result-doc-action\" href=\"/document/7\">Open document</a>");
        assertThat(html).contains(
                "<a class=\"result-doc-action result-doc-pdf\" "
                        + "href=\"/document/7/pdf/view?page=21\" target=\"_blank\" "
                        + "rel=\"noopener\">Open PDF page 21</a>");
        assertThat(html).contains(
                "<a class=\"hit-pdf\" href=\"/document/7/pdf/view?page=21\" target=\"_blank\" "
                        + "rel=\"noopener\">Open PDF page 21</a>");

        int actions = html.indexOf("result-doc-actions");
        int firstHit = html.indexOf("class=\"result-hit\"");
        assertThat(actions).isGreaterThanOrEqualTo(0);
        assertThat(actions).isLessThan(firstHit);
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
        assertThat(html).contains("<option value=\"spring-batch\">Spring Batch</option>");
        verify(searchService, never()).search(any(SearchRequest.class));
    }

    @Test
    void searchFailureShowsAStableMessageAndKeepsTheFormUsable() throws Exception {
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
        assertThat(html).contains("Search failed. See KB_HOME/logs/kb.log for details.");
        // The internal message must not leak into the public page.
        assertThat(html).doesNotContain("index <offline>");
        assertThat(html).doesNotContain("&lt;offline&gt;");
        assertThat(html).contains("<code>mode=keyword</code>");
        assertThat(html).doesNotContain("index <offline>");
        assertThat(html).contains("Search the knowledge base");
    }

    @Test
    void replacesTheSnippetWithPresentationHtmlAndAddsASourceLineLink() throws Exception {
        SearchHit hit = new SearchHit(10, 1, "Spring Guide", "https://example.test/guide.adoc",
                "spring-boot", "4.0", "GIT", "APACHE2", "en", "Build", 0.91,
                "PLAIN SNIPPET TEXT", 10, 12, null, null, null, null, "prose", 0, 0.9, 1.0,
                37, 39);
        when(searchService.search(any(SearchRequest.class))).thenReturn(new SearchResult(
                "build", "build", List.of(hit), 1, 1, false, "hybrid",
                Instant.parse("2026-10-25T10:00:00Z")));
        when(chunks.findPresentationsByIds(any())).thenReturn(Map.of(10L,
                "<div class=\"chunk-presentation\">RENDERED_CODE</div>"));

        MvcResult response = mockMvc.perform(get("/search").param("q", "build"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<div class=\"chunk-presentation\">RENDERED_CODE</div>");
        assertThat(html).doesNotContain("PLAIN SNIPPET TEXT");
        assertThat(html).contains(
                "<a class=\"hit-source\" href=\"/document/1/source?line=37#L37\"");
        assertThat(html).contains("Open ASCII source at line 37");
        verify(chunks).findPresentationsByIds(any());
    }

    private static int count(String haystack, String needle) {
        int found = 0;
        int index = haystack.indexOf(needle);
        while (index >= 0) {
            found++;
            index = haystack.indexOf(needle, index + needle.length());
        }
        return found;
    }

    @Test
    void rendersDiagramUnderTheOwningSearchHitAndHidesItsSyntaxText() throws Exception {
        SearchHit compute = new SearchHit(10, 1, "COBOL", "https://example.test/cobol",
                "cobol", "6.4", "PDF_DIR", "IBM_COPYRIGHT", "en", "COMPUTE", 0.91,
                "COMPUTE statement", 10, 12, 359, 359);
        SearchHit continueHit = new SearchHit(11, 1, "COBOL", "https://example.test/cobol",
                "cobol", "6.4", "PDF_DIR", "IBM_COPYRIGHT", "en", "CONTINUE", 0.81,
                "CONTINUE statement", 13, 15, 359, 359);
        when(searchService.search(any(SearchRequest.class))).thenReturn(new SearchResult(
                "compute", "compute", List.of(compute, continueHit), 2, 2, false, "hybrid",
                Instant.parse("2026-10-25T10:00:00Z")));
        when(chunks.findPresentationsByIds(any())).thenReturn(Map.of(
                10L, "<pre class=\"code-block syntax-block\"><code>COMPUTE identifier-1</code></pre>",
                11L, "<p class=\"prose\">The CONTINUE statement is a no operation statement.</p>"));
        when(assets.findByDocId(1L)).thenReturn(List.of(
                new DocumentAsset(1L, "pdf/diagram/page-359/0.png", "blob/compute",
                        "image/png", 10, "Format\nCOMPUTE identifier-1"),
                new DocumentAsset(1L, "pdf/diagram/page-359/1.png", "blob/continue",
                        "image/png", 10, "Format\nCONTINUE")));

        String html = mockMvc.perform(get("/search").param("q", "compute"))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);

        int firstHit = html.indexOf("<li class=\"result-hit\">");
        int secondHit = html.indexOf("<li class=\"result-hit\">", firstHit + 1);
        int thirdHit = html.indexOf("<li class=\"result-hit\">", secondHit + 1);
        int computeFigure = html.indexOf("pdf%2Fdiagram%2Fpage-359%2F0.png");
        int continueFigure = html.indexOf("pdf%2Fdiagram%2Fpage-359%2F1.png");
        assertThat(firstHit).isGreaterThanOrEqualTo(0);
        assertThat(secondHit).isGreaterThan(firstHit);
        assertThat(thirdHit).isEqualTo(-1);
        assertThat(computeFigure).isBetween(firstHit, secondHit);
        assertThat(continueFigure).isBetween(secondHit, html.length());
        assertThat(html).containsOnlyOnce("pdf%2Fdiagram%2Fpage-359%2F0.png");
        assertThat(html).containsOnlyOnce("pdf%2Fdiagram%2Fpage-359%2F1.png");
        assertThat(html).contains("syntax-block visually-hidden");
    }

    @Test
    void rendersAnswerabilityAndCollapsibleTechnicalDetails() throws Exception {
        when(searchService.search(any(SearchRequest.class))).thenReturn(new SearchResult(
                "unknown topic", "unknown topic", List.of(), 0, 0, false, 0, "hybrid",
                Instant.parse("2026-10-25T10:00:00Z"), 0, 0.1, false, "low_coverage",
                "term_coverage", false));

        MvcResult response = mockMvc.perform(get("/search")
                        .param("q", "unknown topic"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("No reliable answer found in the knowledge base");
        assertThat(html).contains("answerability-no");
        assertThat(html).contains("Confidence 10 %");
        assertThat(html).contains("low_coverage");
        assertThat(html).contains("Show retrieval details");
        assertThat(html).contains("Candidate matches");
    }

    @Test
    void filterChipsKeepTheQueryAndRemoveOneFilterAtATime() throws Exception {
        MvcResult response = mockMvc.perform(get("/search")
                        .param("q", "cics start")
                        .param("product", "cics")
                        .param("lang", "en"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("filter-chip-row");
        assertThat(html).contains("Product: cics");
        assertThat(html).contains("Language: en");
        assertThat(html).contains(
                "href=\"/search?q=cics+start&amp;lang=en\"");
        assertThat(html).contains("Apply filters");
    }

    @Test
    void autoModeIsTheDefaultAndIsAcceptedExplicitly() throws Exception {
        when(searchService.search(any(SearchRequest.class))).thenReturn(new SearchResult(
                "db2start", "db2start", List.of(), 0, 0, false, "keyword",
                Instant.parse("2026-10-25T10:00:00Z")));

        mockMvc.perform(get("/api/search").param("q", "db2start"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/search").param("q", "db2start").param("mode", "auto"))
                .andExpect(status().isOk());

        ArgumentCaptor<SearchRequest> captor = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService, org.mockito.Mockito.times(2)).search(captor.capture());
        assertThat(captor.getAllValues()).extracting(SearchRequest::mode)
                .containsOnly("auto");
    }
}
