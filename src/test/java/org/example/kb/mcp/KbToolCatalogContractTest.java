package org.example.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.config.RuntimeStatusService;
import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchResult;
import org.example.kb.domain.SectionRecord;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceSummary;
import org.example.kb.search.DocumentService;
import org.example.kb.search.SearchService;
import org.example.kb.search.StatsService;
import org.example.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;

/**
 * Contract of the MCP surface as documented in PLAN.md §8: required fields,
 * citation format, highlight spans, source cursors and read-only annotations.
 */
class KbToolCatalogContractTest {

    private static final String SNIPPET = "Use the LOCK TABLE statement to acquire an exclusive lock.";
    private static final String SNIPPET_WITHOUT_TERMS = "Unrelated passage without matching words.";

    private SearchService searchService;
    private StatsService statsService;
    private SourceRepository sourceRepository;
    private KbToolCatalog catalog;

    @BeforeEach
    void setUp() {
        searchService = mock(SearchService.class);
        DocumentService documentService = mock(DocumentService.class);
        statsService = mock(StatsService.class);
        sourceRepository = mock(SourceRepository.class);
        RuntimeStatusService runtimeStatus = mock(RuntimeStatusService.class);

        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE",
                "LOCK TABLE lock table",
                List.of(hit(101L, 42L, 42, 58, SNIPPET),
                        hit(102L, 43L, 7, 9, SNIPPET_WITHOUT_TERMS)),
                2,
                2,
                false,
                "keyword",
                Instant.parse("2026-10-24T10:00:00Z")));

        when(documentService.get(42L, null, 2000)).thenReturn(java.util.Optional.of(documentDetail()));
        when(documentService.get(999L, null, 2000)).thenReturn(java.util.Optional.empty());

        when(statsService.stats()).thenReturn(new StatsService.KbStats(
                1, 1, 1, 0, 0, Instant.EPOCH, Instant.EPOCH, 0, 0, "none", false, List.of()));

        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "none", Map.of("derby", "ok")));

        when(sourceRepository.findAllSummaries()).thenReturn(List.of(
                source(3L, "zeta"),
                source(1L, "Alpha"),
                source(2L, "beta")));

        catalog = new KbToolCatalog(searchService, documentService, statsService,
                sourceRepository, runtimeStatus, Optional.empty());
    }

    @Test
    void searchContractHasRequiredFieldsCitationLinesAndHighlightSpans() {
        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "keyword", "top_k", 5));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsKeys("query", "original_query", "expanded_query",
                "requested_mode", "mode", "filters", "matched_identifiers", "hits",
                "total_matches", "returned", "truncated", "retrieved_at");
        assertThat(structured.get("query")).isEqualTo("LOCK TABLE");
        assertThat(structured.get("original_query")).isEqualTo("LOCK TABLE");
        assertThat(structured.get("expanded_query")).isEqualTo("LOCK TABLE lock table");
        assertThat(structured.get("requested_mode")).isEqualTo("keyword");
        assertThat(structured.get("mode")).isEqualTo("keyword");
        assertThat(asMap(structured.get("filters")))
                .containsEntry("product", null)
                .containsEntry("lang", null)
                .containsEntry("license_tag", null);
        assertThat(strings(structured, "matched_identifiers")).isEmpty();
        // Offset pagination for kb_search is deliberately not implemented (PLAN.md §8).
        assertThat(structured).doesNotContainKey("next_cursor");
        assertThat(structured).doesNotContainKey("zero_hit_reason");

        List<?> hits = (List<?>) structured.get("hits");
        assertThat(hits).hasSize(2);

        Map<String, Object> first = asMap(hits.get(0));
        assertThat(first).containsKeys("id", "doc_id", "title", "uri", "score", "snippet",
                "heading_path", "lines", "pages", "citation", "highlight_spans");
        assertThat(first.get("doc_id")).isEqualTo(42L);
        assertThat(asMap(first.get("lines"))).containsEntry("start", 42).containsEntry("end", 58);
        assertThat(asMap(first.get("pages")))
                .containsEntry("from", 412)
                .containsEntry("to", 415);
        assertThat(first.get("citation")).isEqualTo("[42:L42-L58]");
        assertThat((String) first.get("citation")).matches("\\[\\d+:L\\d+-L\\d+\\]");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("S. 412-415");

        List<?> spans = (List<?>) first.get("highlight_spans");
        assertThat(spans).isNotEmpty();
        String snippet = (String) first.get("snippet");
        for (Object item : spans) {
            Map<String, Object> span = asMap(item);
            assertThat(span).containsKeys("start", "end", "term");
            int start = (Integer) span.get("start");
            int end = (Integer) span.get("end");
            String term = (String) span.get("term");
            assertThat(start).isGreaterThanOrEqualTo(0);
            assertThat(end).isGreaterThan(start).isLessThanOrEqualTo(snippet.length());
            assertThat(snippet.substring(start, end)).isEqualToIgnoringCase(term);
        }
        assertThat(spans.stream().map(item -> asMap(item).get("term")))
                .contains("LOCK", "TABLE");

        Map<String, Object> second = asMap(hits.get(1));
        assertThat(second).containsKey("pages");
        assertThat(second.get("pages")).isNull();
        assertThat((List<?>) second.get("highlight_spans")).isEmpty();
    }

    @Test
    void getDocumentContractReturnsSectionsWithLineRanges() {
        McpSchema.CallToolResult result = call("kb_get_document", Map.of("doc_id", 42));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsKeys("doc_id", "title", "uri", "status", "sections");
        assertThat(structured.get("doc_id")).isEqualTo(42L);
        List<?> sections = (List<?>) structured.get("sections");
        assertThat(sections).hasSize(1);
        Map<String, Object> section = asMap(sections.get(0));
        assertThat(section).containsKeys("ordinal", "level", "heading_path", "chunks");
        List<?> chunks = (List<?>) section.get("chunks");
        assertThat(chunks).hasSize(1);
        assertThat(asMap(asMap(chunks.get(0)).get("lines")))
                .containsEntry("start", 42).containsEntry("end", 58);
    }

    @Test
    void listSourcesCursorRoundTripsAndKeepsStableOrder() {
        McpSchema.CallToolResult first = call("kb_list_sources", Map.of("limit", 2));
        assertThat(first.isError()).isFalse();
        Map<String, Object> firstPage = structured(first);
        assertThat(firstPage).containsKeys("sources", "returned", "total", "next_cursor");
        assertThat(firstPage.get("total")).isEqualTo(3);
        assertThat(names(firstPage)).containsExactly("Alpha", "beta");
        String cursor = (String) firstPage.get("next_cursor");
        assertThat(cursor).isNotBlank();

        McpSchema.CallToolResult second = call("kb_list_sources",
                Map.of("limit", 2, "cursor", cursor));
        assertThat(second.isError()).isFalse();
        Map<String, Object> secondPage = structured(second);
        assertThat(names(secondPage)).containsExactly("zeta");
        assertThat(secondPage.get("next_cursor")).isNull();

        assertThat(ids(firstPage).stream().filter(ids(secondPage)::contains)).isEmpty();
    }

    @Test
    void searchEchoesOriginalQueryExpandedQueryFiltersAndIdentifiers() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "SQLCODE -803", "SQLCODE -803 duplicate key", List.of(), 0, 0, false,
                "keyword", Instant.parse("2026-10-24T10:00:00Z")));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "SQLCODE -803", "product", "db2", "lang", "en",
                "license_tag", "ibm_internal"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured.get("original_query")).isEqualTo("SQLCODE -803");
        assertThat(structured.get("expanded_query")).isEqualTo("SQLCODE -803 duplicate key");
        assertThat(structured.get("requested_mode")).isEqualTo("hybrid");
        assertThat(structured.get("mode")).isEqualTo("keyword");
        assertThat(strings(structured, "matched_identifiers"))
                .containsExactly("sqlcode -803");
        Map<String, Object> filters = asMap(structured.get("filters"));
        assertThat(filters)
                .containsEntry("product", "db2")
                .containsEntry("lang", "en")
                .containsEntry("license_tag", "IBM_INTERNAL");
        assertThat(structured.get("zero_hit_reason")).isEqualTo("filter_mismatch");
        assertThat(strings(structured, "suggestions")).isNotEmpty();
    }

    @Test
    void zeroHitOnEmptyIndexSuggestsIngestion() {
        when(searchService.search(any())).thenReturn(emptyResult("widgets"));
        when(statsService.stats()).thenReturn(stats(0));

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "widgets", "mode", "keyword"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured.get("zero_hit_reason")).isEqualTo("empty_index");
        assertThat(strings(structured, "suggestions"))
                .contains("Ingest documents before searching (run batch mode for a source).");
    }

    @Test
    void zeroHitWithoutFiltersReportsQueryTooSpecific() {
        when(searchService.search(any())).thenReturn(emptyResult("very specific phrase"));
        when(statsService.stats()).thenReturn(stats(1));

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "very specific phrase", "mode", "keyword"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured.get("zero_hit_reason")).isEqualTo("query_too_specific");
        assertThat(strings(structured, "suggestions"))
                .contains("Shorten the query to the essential terms or use one exact identifier "
                        + "such as SQLCODE -803.");
    }

    @Test
    void invalidArgumentsReturnToolErrors() {
        assertThat(call("kb_search", Map.of()).isError()).isTrue();
        assertThat(call("kb_get_document", Map.of()).isError()).isTrue();
        assertThat(call("kb_get_document", Map.of("doc_id", 999)).isError()).isTrue();
        assertThat(call("kb_get_document", Map.of("doc_id", "abc")).isError()).isTrue();
        assertThat(call("kb_list_sources", Map.of("limit", 0)).isError()).isTrue();
        assertThat(call("kb_list_sources", Map.of("limit", 201)).isError()).isTrue();
        assertThat(call("kb_list_sources", Map.of("cursor", "not-a-cursor")).isError()).isTrue();
    }

    @Test
    void inputSchemasDeclareCursorAndBounds() {
        Map<String, Object> searchSchema = spec("kb_search").tool().inputSchema();
        assertThat(searchSchema.get("required")).isEqualTo(List.of("query"));
        assertThat(searchSchema.get("additionalProperties")).isEqualTo(false);
        Map<String, Object> topK = asMap(asMap(searchSchema.get("properties")).get("top_k"));
        assertThat(topK).containsEntry("minimum", 1).containsEntry("maximum", 20);

        Map<String, Object> sourcesSchema = spec("kb_list_sources").tool().inputSchema();
        Map<String, Object> properties = asMap(sourcesSchema.get("properties"));
        assertThat(properties).containsKeys("limit", "cursor");
        Map<String, Object> limit = asMap(properties.get("limit"));
        assertThat(limit).containsEntry("minimum", 1).containsEntry("maximum", 200);
        assertThat(sourcesSchema.get("additionalProperties")).isEqualTo(false);

        Map<String, Object> searchProperties = asMap(searchSchema.get("properties"));
        assertThat(searchProperties).containsKeys("product", "lang", "license_tag", "mode",
                "max_snippet_tokens");
    }

    @Test
    void everyToolIsAnnotatedReadOnlyAndIdempotent() {
        Set<String> names = catalog.toolSpecifications().stream()
                .map(spec -> spec.tool().name())
                .collect(Collectors.toSet());
        assertThat(names).containsExactlyInAnyOrder(
                "kb_search", "kb_get_document", "kb_list_sources", "kb_stats", "kb_health");
        assertThat(names).doesNotContain("kb_ingest");

        for (McpServerFeatures.SyncToolSpecification spec : catalog.toolSpecifications()) {
            McpSchema.ToolAnnotations annotations = spec.tool().annotations();
            assertThat(annotations).as(spec.tool().name() + " annotations").isNotNull();
            assertThat(annotations.readOnlyHint()).as(spec.tool().name()).isTrue();
            assertThat(annotations.idempotentHint()).as(spec.tool().name()).isTrue();
            assertThat(annotations.openWorldHint()).as(spec.tool().name()).isFalse();
            assertThat(annotations.destructiveHint()).as(spec.tool().name()).isFalse();
        }
    }

    private McpSchema.CallToolResult call(String name, Map<String, Object> arguments) {
        return spec(name).callHandler().apply(null,
                new McpSchema.CallToolRequest(name, arguments, null));
    }

    private McpServerFeatures.SyncToolSpecification spec(String name) {
        return catalog.toolSpecifications().stream()
                .filter(spec -> spec.tool().name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static Map<String, Object> structured(McpSchema.CallToolResult result) {
        assertThat(result.structuredContent()).isInstanceOf(Map.class);
        return asMap(result.structuredContent());
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    private static List<?> sources(Map<String, Object> structured) {
        return (List<?>) structured.get("sources");
    }

    private static List<String> names(Map<String, Object> structured) {
        return sources(structured).stream().map(source -> (String) asMap(source).get("name")).toList();
    }

    private static List<Long> ids(Map<String, Object> structured) {
        return sources(structured).stream().map(source -> (Long) asMap(source).get("id")).toList();
    }

    private static List<String> strings(Map<String, Object> structured, String key) {
        return ((List<?>) structured.get(key)).stream().map(String::valueOf).toList();
    }

    private static SourceSummary source(long id, String name) {
        return new SourceSummary(id, SourceKind.HTML_DIR, name, "file:///docs/" + name,
                "TEST", true, null, 2);
    }

    private static StatsService.KbStats stats(long documents) {
        return new StatsService.KbStats(documents, documents, documents, 0, 0,
                Instant.EPOCH, Instant.EPOCH, 0, 0, "none", false, List.of());
    }

    private static SearchResult emptyResult(String query) {
        return new SearchResult(query, query, List.of(), 0, 0, false, "keyword",
                Instant.parse("2026-10-24T10:00:00Z"));
    }

    private static SearchHit hit(long chunkId, long docId, int lineStart, int lineEnd,
            String snippet) {
        Integer pageFrom = docId == 42L ? 412 : null;
        Integer pageTo = docId == 42L ? 415 : null;
        return new SearchHit(chunkId, docId, "LOCK TABLE", "https://example.test/lock",
                "db2", "11.5", "IBM_DOCS", "IBM_INTERNAL", "en", "Db2 > SQL",
                0.5, snippet, lineStart, lineEnd, pageFrom, pageTo);
    }

    private static DocumentService.DocumentDetail documentDetail() {
        DocumentRecord document = new DocumentRecord(42L, 1L, "ext-42", "https://example.test/lock",
                "LOCK TABLE", "db2", "11.5", "en", "text/html", "IBM_INTERNAL", "hash",
                null, null, null, 1L, DocumentStatus.ACTIVE, Instant.EPOCH, Instant.EPOCH);
        SectionRecord section = new SectionRecord(7L, 42L, null, 1, 1,
                "Db2 > SQL > LOCK TABLE", null, null, null);
        ChunkRecord chunk = new ChunkRecord(101L, 42L, 7L, 1, "LOCK TABLE text", 3, "chunk-hash",
                ChunkKind.PROSE, 42, 58);
        return new DocumentService.DocumentDetail(document,
                List.of(new DocumentService.SectionDetail(section, List.of(chunk))));
    }
}
