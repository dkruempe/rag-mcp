package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.domain.DocumentSummary;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.KbReadCache;
import io.github.dkruempe.kb.search.ProductScope;
import io.github.dkruempe.kb.search.SearchException;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.search.ZeroHitDiagnosis;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.mockito.ArgumentCaptor;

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
    private DocumentService documentService;
    private StatsService statsService;
    private SourceRepository sourceRepository;
    private DocumentRepository documentRepository;
    private RuntimeStatusService runtimeStatus;
    private KbProperties properties;
    private KbToolCatalog catalog;

    @BeforeEach
    void setUp() {
        searchService = mock(SearchService.class);
        documentService = mock(DocumentService.class);
        statsService = mock(StatsService.class);
        sourceRepository = mock(SourceRepository.class);
        documentRepository = mock(DocumentRepository.class,
                org.mockito.Mockito.CALLS_REAL_METHODS);
        runtimeStatus = mock(RuntimeStatusService.class);
        properties = new KbProperties();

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

        when(documentService.readForTool(eq(42L), any(), any(), any(), any(), anyInt(), anyBoolean()))
                .thenReturn(java.util.Optional.of(documentRead()));
        when(documentService.readForTool(eq(999L), any(), any(), any(), any(), anyInt(), anyBoolean()))
                .thenReturn(java.util.Optional.empty());

        when(statsService.stats()).thenReturn(new StatsService.KbStats(
                1, 1, 1, 0, 0, Instant.EPOCH, Instant.EPOCH, 0, 0, "none", false, List.of()));
        when(statsService.provenance()).thenReturn(new StatsService.Provenance(
                7L, 3L, 1L, Instant.parse("2026-10-24T10:00:00Z")));
        when(documentRepository.count()).thenReturn(1L);
        when(statsService.corpusFingerprint()).thenReturn("test-fingerprint");
        when(statsService.chunkKinds()).thenReturn(Map.of(
                ChunkKind.PROSE, 10L, ChunkKind.TABLE, 2L));
        when(statsService.answerabilityFillRate()).thenReturn(
                new QueryLogRepository.AnswerabilityFillRate(1, 1, 1.0));
        when(documentRepository.countChunksBySource()).thenReturn(Map.of());
        IndexStateRepository indexStateRepository = mock(IndexStateRepository.class);
        when(indexStateRepository.load()).thenReturn(new IndexState(
                7L, 3L, 1L, Instant.parse("2026-10-24T10:00:00Z")));

        RuntimeStatus runtime = new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "none", Map.of("derby", "ok"));
        when(runtimeStatus.status()).thenReturn(runtime);
        when(runtimeStatus.status(true)).thenReturn(runtime);

        when(sourceRepository.findAllSummaries()).thenReturn(List.of(
                source(3L, "zeta"),
                source(1L, "Alpha"),
                source(2L, "beta")));
        when(documentRepository.findVersionsBySource()).thenReturn(Map.of(
                1L, List.of("11.5", "12"),
                3L, List.of("5.6")));

        catalog = new KbToolCatalog(searchService, documentService, statsService,
                sourceRepository, documentRepository, runtimeStatus, Optional.empty(),
                Optional.empty(), properties,
                new KbMetrics(new SimpleMeterRegistry()),
                new KbReadCache(statsService, runtimeStatus, mock(IndexStateRepository.class),
                        documentRepository, properties));
    }

    @Test
    void serverInstructionsSeparateEvidenceFromRepositoryState() {
        assertThat(KbToolCatalog.instructions())
                .contains("This server exposes the knowledge base, not the repository; "
                        + "use git for repository state.")
                .contains("Do not claim duplicates, parser errors or chunk content from "
                        + "search snippets; call kb_get_document first.")
                .contains("cite it as [doc_id:Lx-Ly]");
    }

    @Test
    void searchDescriptionExplainsSnippetsAndScoreScale() {
        String description = spec("kb_search").tool().description();
        assertThat(description)
                .contains("Snippets are verbatim excerpts, not the chunk")
                .contains("Do not judge parser quality")
                .contains("kb_get_document with the")
                .contains("answerability_status")
                .contains("offset=next_offset")
                .contains("English-only");
        Map<String, Object> properties = asMap(spec("kb_search").tool().inputSchema()
                .get("properties"));
        assertThat(asMap(properties.get("profile")))
                .containsEntry("default", "brief");
        assertThat(asMap(properties.get("format")))
                .containsEntry("default", "structured");
        assertThat(asMap(properties.get("include_highlights")))
                .containsEntry("default", false);
        assertThat(asMap(properties.get("diagnostics")))
                .containsEntry("default", false);
    }

    @Test
    void searchContractHasRequiredFieldsCitationLinesAndHighlightSpans() {
        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "keyword", "top_k", 5,
                        "profile", "full", "diagnostics", true, "include_highlights", true,
                        "format", "both"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsKeys("query", "original_query", "expanded_query",
                "requested_mode", "mode", "passage_reranked", "filters", "matched_identifiers",
                "hits", "total_matches", "candidate_matches", "returned", "truncated",
                "retrieved_at", "snippets_are_excerpts", "answerability_method",
                "index_generation", "indexed_at", "score_note", "coverage_v1",
                "confidence_basis", "evidence_confidence", "latency_ms",
                "latency_lucene_ms", "mcp_tool_ms");
        assertThat(structured).containsEntry("snippets_are_excerpts", true);
        assertThat(structured).containsEntry("confidence_basis", "term_coverage_v1");
        assertThat(structured).containsEntry("passage_reranked", false);
        assertThat(structured).containsEntry("answerability_method", "term_coverage_v1");
        assertThat(structured).containsEntry("index_generation", 3L);
        assertThat(structured.get("latency_ms")).isInstanceOf(Integer.class);
        assertThat((Long) structured.get("mcp_tool_ms")).isGreaterThanOrEqualTo(0L);
        assertThat(structured).containsEntry("indexed_at", Instant.parse("2026-10-24T10:00:00Z").toString());
        assertThat(structured.get("query")).isEqualTo("LOCK TABLE");
        assertThat(structured.get("original_query")).isEqualTo("LOCK TABLE");
        assertThat(structured.get("expanded_query")).isEqualTo("LOCK TABLE lock table");
        assertThat(structured).containsEntry("query_truncated", false);
        assertThat(structured.get("requested_mode")).isEqualTo("keyword");
        assertThat(structured.get("mode")).isEqualTo("keyword");
        assertThat(asMap(structured.get("filters")))
                .containsEntry("product", null)
                .containsEntry("version", null)
                .containsEntry("lang", null)
                .containsEntry("license_tag", null);
        assertThat(strings(structured, "matched_identifiers")).isEmpty();
        assertThat(structured).containsEntry("offset", 0);
        assertThat(structured).containsEntry("candidate_matches", 2L);
        assertThat(structured).containsEntry("next_offset", null);
        assertThat(structured).doesNotContainKey("zero_hit_reason")
                .doesNotContainKey("evidence_conflicts")
                .doesNotContainKey("evidence_conflict_count");

        List<?> hits = (List<?>) structured.get("hits");
        assertThat(hits).hasSize(2);

        Map<String, Object> first = asMap(hits.get(0));
        assertThat(first).containsKeys("id", "doc_id", "title", "uri", "score", "snippet",
                "heading_path", "lines", "pages", "citation", "highlight_spans",
                "chunk_kind", "section_ordinal", "score_raw", "score_boost");
        assertThat(first).containsEntry("chunk_kind", "table");
        assertThat(first).containsEntry("section_ordinal", 4);
        // The compat fixture carries no boost: raw equals final.
        assertThat(first).containsEntry("score_raw", 0.5).containsEntry("score_boost", 1.0);
        // Keyword scores are BM25; no cosine inversion is applied.
        assertThat(first).containsEntry("score_kind", "bm25").doesNotContainKey("similarity");
        assertThat(first.get("doc_id")).isEqualTo(42L);
        // The hit id is numeric so it can be fed back as kb_get_document.chunk_id.
        assertThat(first.get("id")).isInstanceOf(Long.class);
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
    void searchReportsAnswerabilityInStructuredOutputAndText() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "How do I configure TLS termination for a Kubernetes ingress?",
                "How do I configure TLS termination for a Kubernetes ingress?",
                List.of(hit(101L, 42L, 42, 58, "The COPY utility copies data into a data set.")),
                1, 1, false, 0, "keyword", Instant.parse("2026-10-24T10:00:00Z"),
                0.0, false, "low_coverage"));

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "How do I configure TLS termination for a Kubernetes ingress?",
                        "mode", "keyword", "format", "both"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("answerable", false)
                .containsEntry("confidence", 0.0)
                .containsEntry("answerability_reason", "low_coverage");
        assertThat(strings(structured, "suggestions")).isNotEmpty();

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).startsWith("No reliably matching passage in the local knowledge base")
                .contains("verify the hits before citing them")
                .contains("Suggestions:")
                .contains("[42:L42-L58]");
    }

    @Test
    void answerableResultMayCarryALowIdfConfidenceNextToTheV1Coverage() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "How do I externalize configuration with profiles?",
                "How do I externalize configuration with profiles?",
                List.of(hitWithProduct(203L, 42L, 42, 58, SNIPPET, "spring-boot")),
                1, 1, false, 0, "hybrid", Instant.parse("2026-11-08T10:00:00Z"),
                1, 0.2, true, "confident", "term_coverage_strict", false,
                0.8, "idf_coverage"));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "How do I externalize configuration with profiles?",
                "mode", "hybrid", "product", "spring-boot", "profile", "full"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured)
                .containsEntry("answerable", true)
                .containsEntry("confidence", 0.2)
                .containsEntry("coverage_v1", 0.8)
                .containsEntry("confidence_basis", "idf_coverage")
                .containsEntry("evidence_confidence", 0.2);
        assertThat(structured).doesNotContainKey("suggestions");
    }

    @Test
    void unanswerableInProductHitsDoNotSuggestRemovingTheFilter() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "How do I lock a table?", "How do I lock a table?",
                List.of(hitWithProduct(201L, 42L, 42, 58, SNIPPET, "db2-luw")),
                1, 1, false, 0, "keyword", Instant.parse("2026-11-08T10:00:00Z"),
                0.3, false, "low_coverage"));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "How do I lock a table?", "mode", "hybrid", "product", "db2-luw"));

        assertThat(result.isError()).isFalse();
        assertThat(strings(structured(result), "suggestions"))
                .isNotEmpty()
                .noneMatch(suggestion -> suggestion.toLowerCase(java.util.Locale.ROOT)
                        .contains("remove the product"))
                .anySatisfy(suggestion -> assertThat(suggestion)
                        .contains("Retry with mode=keyword"));
    }

    @Test
    void productMismatchNamesBothProductsInsteadOfRemovingAllFilters() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "How do I lock a table in Db2?", "How do I lock a table in Db2?",
                List.of(hitWithProduct(202L, 42L, 42, 58, SNIPPET, "cics")),
                1, 1, false, 0, "keyword", Instant.parse("2026-11-08T10:00:00Z"),
                0.0, false, "product_mismatch"));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "How do I lock a table in Db2?", "mode", "keyword",
                "product", "db2-luw"));

        assertThat(result.isError()).isFalse();
        assertThat(strings(structured(result), "suggestions"))
                .anySatisfy(suggestion -> assertThat(suggestion).contains("cics", "db2-luw"))
                .noneMatch(suggestion -> suggestion.toLowerCase(java.util.Locale.ROOT)
                        .contains("remove the product, lang or license_tag filter"));
    }

    @Test
    void searchWithoutAVerdictKeepsTheExistingContract() {
        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "keyword"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        // The compatibility constructor of SearchResult means "not evaluated":
        // answerable=true, zero confidence, explicit reason.
        assertThat(structured).containsEntry("answerable", true)
                .containsEntry("confidence", 0.0)
                .containsEntry("answerability_reason", "unspecified");
        assertThat(structured).doesNotContainKey("suggestions");

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).startsWith("Matches:").doesNotContain("No reliable match");
    }

    @Test
    void answerabilityFieldsAreNotPartOfTheInputSchema() {
        Map<String, Object> properties = asMap(spec("kb_search").tool().inputSchema().get("properties"));
        assertThat(properties).doesNotContainKeys("answerable", "confidence",
                "answerability_reason");
    }

    @Test
    void getDocumentContractReturnsSectionsWithLineRanges() {
        McpSchema.CallToolResult result = call("kb_get_document", Map.of("doc_id", 42));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsKeys("doc_id", "title", "uri", "status", "sections",
                "truncated", "next_section_ordinal", "next_chunk_id", "total_sections",
                "returned_chunks", "total_chunks");
        assertThat(structured.get("doc_id")).isEqualTo(42L);
        assertThat(structured.get("truncated")).isEqualTo(false);
        assertThat(structured.get("next_chunk_id")).isNull();
        List<?> sections = (List<?>) structured.get("sections");
        assertThat(sections).hasSize(1);
        Map<String, Object> section = asMap(sections.get(0));
        assertThat(section).containsKeys("ordinal", "level", "heading_path", "empty",
                "chunk_ids", "chunks");
        assertThat(section).containsEntry("empty", false);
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
    void listSourcesSurfacesDistinctProductVersions() {
        McpSchema.CallToolResult result = call("kb_list_sources", Map.of());
        Map<String, Object> page = structured(result);
        Map<String, Map<String, Object>> byName = sources(page).stream()
                .map(KbToolCatalogContractTest::asMap)
                .collect(Collectors.toMap(source -> (String) source.get("name"),
                        source -> source));

        assertThat((List<?>) byName.get("Alpha").get("versions"))
                .asInstanceOf(org.assertj.core.api.InstanceOfAssertFactories.LIST)
                .containsExactly("11.5", "12");
        assertThat((List<?>) byName.get("beta").get("versions")).isEmpty();
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("versions: 11.5, 12")
                .doesNotContain("versions: 5.6, 1");
    }

    @Test
    void listSourcesRedactsCredentialsAndTokensInStructuredBaseUri() {
        when(sourceRepository.findAllSummaries()).thenReturn(List.of(
                new SourceSummary(3L, SourceKind.GIT_REPO, "zeta",
                        "https://user:secret@git.example/org/repo.git?token=abc#main",
                        "TEST", true, null, 2)));

        McpSchema.CallToolResult result = call("kb_list_sources", Map.of());

        Map<String, Object> source = asMap(sources(structured(result)).get(0));
        assertThat(source).containsEntry("base_uri",
                "https://git.example/org/repo.git");
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text)
                .contains("zeta")
                .doesNotContain("secret", "token=abc", "user@");
    }

    @Test
    void listSourcesReportsChunksPerSource() {
        when(documentRepository.countChunksBySource())
                .thenReturn(Map.of(1L, 40L, 2L, 3L, 3L, 7L));

        McpSchema.CallToolResult result = call("kb_list_sources", Map.of());

        Map<String, Map<String, Object>> byName = sources(structured(result)).stream()
                .map(KbToolCatalogContractTest::asMap)
                .collect(Collectors.toMap(source -> (String) source.get("name"),
                        source -> source));
        assertThat(byName.get("Alpha")).containsEntry("chunks", 40L);
        assertThat(byName.get("beta")).containsEntry("chunks", 3L);
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("Alpha (HTML_DIR, 2 docs, 40 chunks, TEST");
    }

    @Test
    void deepModeIsAcceptedAndReportsTheCascadeFlag() {
        SearchHit deepHit = hit(101L, 42L, 1, 2, "LOCK TABLE acquires a lock");
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE lock table", List.of(deepHit), 1, 1, false, 0,
                "hybrid", Instant.parse("2026-10-24T10:00:00Z"), 1, 0.95, true, "confident",
                "term_coverage_mixed", true));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "LOCK TABLE", "mode", "deep", "profile", "full"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured.get("requested_mode")).isEqualTo("deep");
        assertThat(structured.get("mode")).isEqualTo("hybrid");
        assertThat(structured.get("passage_reranked")).isEqualTo(true);
        assertThat(structured.get("score_kind")).isEqualTo("passage_rerank");
        Map<String, Object> first = asMap(((List<?>) structured.get("hits")).get(0));
        assertThat(first).containsEntry("score_kind", "passage_rerank");
        assertThat(first).doesNotContainKeys("score_raw", "score_boost");
    }

    @Test
    void searchEchoesOriginalQueryExpandedQueryFiltersAndIdentifiers() {        when(searchService.search(any())).thenReturn(new SearchResult(
                "SQLCODE -803", "SQLCODE -803 duplicate key", List.of(), 0, 0, false,
                "keyword", Instant.parse("2026-10-24T10:00:00Z")));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "SQLCODE -803", "product", "db2", "lang", "en",
                "license_tag", "ibm_internal", "profile", "full"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured.get("original_query")).isEqualTo("SQLCODE -803");
        assertThat(structured.get("expanded_query")).isEqualTo("SQLCODE -803 duplicate key");
        assertThat(structured.get("requested_mode")).isEqualTo("auto");
        assertThat(structured.get("mode")).isEqualTo("keyword");
        assertThat(strings(structured, "matched_identifiers"))
                .containsExactly("sqlcode -803", "sqlcode 803", "-803");
        Map<String, Object> filters = asMap(structured.get("filters"));
        assertThat(filters)
                .containsEntry("product", "db2")
                .containsEntry("lang", "en")
                .containsEntry("license_tag", "IBM_INTERNAL");
        assertThat(structured.get("zero_hit_reason")).isEqualTo("filter_mismatch");
        assertThat(strings(structured, "suggestions"))
                .contains("Remove the product, lang or license_tag filter and search again.");
    }

    @Test
    void db2AliasWarnsWhenThePageMixesBothPlatforms() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "SQLCODE -911", "SQLCODE -911", List.of(
                        hitWithProduct(201L, 42L, 42, 58, SNIPPET, "db2-luw"),
                        hitWithProduct(202L, 43L, 7, 9, SNIPPET, "db2-zos")),
                2, 2, false, "keyword", Instant.parse("2026-10-29T10:00:00Z")));

        McpSchema.CallToolResult alias = call("kb_search", Map.of(
                "query", "SQLCODE -911", "mode", "keyword", "product", "db2"));

        Map<String, Object> aliasStructured = structured(alias);
        assertThat(aliasStructured).containsEntry("platform_ambiguous", true);
        assertThat(strings(aliasStructured, "suggestions"))
                .containsExactly(ProductScope.PLATFORM_AMBIGUITY_SUGGESTION);
        String aliasText = ((McpSchema.TextContent) alias.content().get(0)).text();
        assertThat(aliasText).contains(ProductScope.PLATFORM_AMBIGUITY_SUGGESTION);
        assertThat(aliasText.split(java.util.regex.Pattern.quote(
                ProductScope.PLATFORM_AMBIGUITY_SUGGESTION), -1).length - 1).isEqualTo(1);

        McpSchema.CallToolResult exact = call("kb_search", Map.of(
                "query", "SQLCODE -911", "mode", "keyword", "product", "db2-luw"));

        assertThat(structured(exact)).containsEntry("platform_ambiguous", false);
    }

    @Test
    void zeroHitOnEmptyIndexSuggestsIngestion() {
        when(searchService.search(any())).thenReturn(emptyResult("widgets"));
        when(statsService.stats()).thenReturn(stats(0));
        when(documentRepository.count()).thenReturn(0L);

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
        when(documentRepository.count()).thenReturn(1L);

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
    void offsetPastTheLastHitIsReportedAsOffsetExhaustedWithoutFilterAdvice() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "Spring Boot server.port property", "Spring Boot server.port property",
                List.of(), 84, 0, false, 150, "hybrid",
                Instant.parse("2026-10-24T10:00:00Z"), 84, 0.0, false,
                "offset_exhausted"));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "Spring Boot server.port property", "mode", "hybrid",
                "offset", 150));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("zero_hit_reason", "offset_exhausted")
                .containsEntry("answerable", false)
                .containsEntry("confidence", 0.0)
                .containsEntry("answerability_reason", "offset_exhausted");
        assertThat(strings(structured, "suggestions"))
                .containsExactly(ZeroHitDiagnosis.OFFSET_EXHAUSTED_HINT)
                .noneMatch(suggestion -> suggestion.toLowerCase(java.util.Locale.ROOT)
                        .contains("remove the product"));
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("Reason: offset_exhausted")
                .contains(ZeroHitDiagnosis.OFFSET_EXHAUSTED_HINT);
    }

    @Test
    void unknownProductIsNamedInsteadOfSilentlyReturningNothing() {
        when(searchService.search(any())).thenReturn(emptyResult("server port"));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "server port", "mode", "keyword", "product", "springboot"));

        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("zero_hit_reason", "unknown_product");
        assertThat(strings(structured, "suggestions"))
                .anySatisfy(suggestion -> assertThat(suggestion)
                        .contains("springboot", "db2", "spring-boot", "spring-batch"));
    }

    @Test
    void nonEnglishLanguageFilterIsRejectedInsteadOfReturningNothing() {
        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "Spring Boot server.port", "mode", "keyword",
                "product", "spring-boot", "lang", "de"));

        assertThat(result.isError()).isTrue();
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("English-only", "lang=en");
        verify(searchService, never()).search(any());
    }

    @Test
    void documentListRejectsANonEnglishLanguageFilter() {
        McpSchema.CallToolResult result = call("kb_list_documents", Map.of("lang", "de"));

        assertThat(result.isError()).isTrue();
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("English-only");
    }

    @Test
    void unknownVersionNamesTheVersionsIndexedForTheAliasedProduct() {
        when(searchService.search(any())).thenReturn(emptyResult("buffer pool size"));
        when(documentRepository.findVersionsByProduct("db2-luw")).thenReturn(List.of("11.5"));
        when(documentRepository.findVersionsByProduct("db2-zos")).thenReturn(List.of("12"));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "buffer pool size", "mode", "keyword",
                "product", "db2", "version", "9.9"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("zero_hit_reason", "unknown_version");
        assertThat(strings(structured, "suggestions")).containsExactly(
                "Version \"9.9\" is not indexed for db2; available versions: 11.5, 12. "
                        + "Try without version.");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("Reason: unknown_version")
                .contains("available versions: 11.5, 12");
    }

    @Test
    void indexedVersionKeepsTheGenericFilterDiagnosis() {
        when(searchService.search(any())).thenReturn(emptyResult("buffer pool size"));
        when(documentRepository.findVersionsByProduct("db2-luw")).thenReturn(List.of("11.5", "12"));

        Map<String, Object> structured = structured(call("kb_search", Map.of(
                "query", "buffer pool size", "mode", "keyword",
                "product", "db2-luw", "version", "12")));

        assertThat(structured).containsEntry("zero_hit_reason", "filter_mismatch");
    }

    @Test
    void searchModeDefaultsToAutoAndIsForwardedUnchanged() {
        when(searchService.search(any())).thenReturn(emptyResult("lock table"));

        Map<String, Object> mode = asMap(asMap(spec("kb_search").tool().inputSchema()
                .get("properties")).get("mode"));
        assertThat(mode).containsEntry("default", "auto");
        assertThat(mode.get("enum")).isEqualTo(
                List.of("keyword", "hybrid", "vector", "auto", "deep"));

        call("kb_search", Map.of("query", "lock table"));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captured.capture());
        assertThat(captured.getValue().mode()).isEqualTo("auto");
    }

    @Test
    void exposesPerHitBranchRanksForHybridResults() {
        SearchHit ranked = new SearchHit(101L, 42L, "LOCK TABLE", "https://example.test/lock",
                "db2", "11.5", "IBM_DOCS", "IBM_INTERNAL", "en", "Db2 > SQL",
                0.5, SNIPPET, 42, 58, null, null, 2, null);
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", List.of(ranked), 1, 1, false, 0, "hybrid",
                Instant.parse("2026-10-24T10:00:00Z"), 1));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "hybrid", "profile", "full")));
        Map<String, Object> hit = asMap(((List<?>) structured.get("hits")).get(0));

        assertThat(hit).containsEntry("keyword_rank", 2).containsEntry("vector_rank", null);
    }

    @Test
    void exposesPerHitRawScoreAndBoost() {
        SearchHit boosted = new SearchHit(101L, 42L, "LOCK TABLE", "https://example.test/lock",
                "db2", "11.5", "IBM_DOCS", "IBM_INTERNAL", "en", "Db2 > SQL",
                1.5, SNIPPET, 42, 58, null, null, 1, 1, "prose", 0, 0.05, 30.0);
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", List.of(boosted), 1, 1, false, 0, "hybrid",
                Instant.parse("2026-10-24T10:00:00Z"), 1));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "hybrid", "profile", "full")));
        Map<String, Object> hit = asMap(((List<?>) structured.get("hits")).get(0));

        assertThat(structured).containsEntry("score_note",
                "score is boosted per product (IBM heading boost and opt-in table boost); compare score_raw within one query");
        assertThat(hit).containsEntry("score", 1.5)
                .containsEntry("score_raw", 0.05)
                .containsEntry("score_boost", 30.0);
    }

    @Test
    void truncatesAndFlagsOverlongQueryEchoes() {
        when(searchService.search(any())).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return new SearchResult(request.query(), request.query(), List.of(), 0, 0, false,
                    "keyword", Instant.parse("2026-10-24T10:00:00Z"));
        });
        String longQuery = "x".repeat(2400);

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", longQuery, "mode", "keyword", "profile", "full")));

        assertThat((String) structured.get("query")).hasSize(SearchRequest.MAX_QUERY_LENGTH);
        assertThat((String) structured.get("original_query")).hasSize(SearchRequest.MAX_QUERY_LENGTH);
        assertThat((String) structured.get("expanded_query")).hasSize(SearchRequest.MAX_QUERY_LENGTH);
        assertThat(structured).containsEntry("query_truncated", true);
    }

    @Test
    void unexpectedRuntimeFailureReturnsStructuredInternalError() {
        when(searchService.search(any()))
                .thenThrow(new IllegalStateException("secret internal path /home/user/private"));

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "keyword"));

        assertThat(result.isError()).isTrue();
        Map<String, Object> structured = structured(result);
        assertThat(structured)
                .containsEntry("error", "internal_error")
                .containsEntry("code", "internal_error")
                .containsEntry("message", "The request failed. Check the server log.");
        assertThat(String.valueOf(result.content()))
                .doesNotContain("secret")
                .doesNotContain("/home/user/private");
        assertThat(String.valueOf(result.structuredContent()))
                .doesNotContain("secret")
                .doesNotContain("/home/user/private");
    }

    @Test
    void fractionalWhitespaceAndOverflowNumericArgumentsReturnInvalidArgument() {
        for (Object bad : List.of(1.5, " 5 ", "2147483648", "99999999999999999999")) {
            for (String field : List.of("top_k", "offset", "max_snippet_tokens")) {
                McpSchema.CallToolResult result = call("kb_search", Map.of(
                        "query", "LOCK TABLE", field, bad));
                assertThat(result.isError()).as("kb_search.%s=%s", field, bad).isTrue();
                assertThat(structured(result)).as("kb_search.%s=%s", field, bad)
                        .containsEntry("code", "invalid_argument");
            }
        }
        for (Object bad : List.of(1.5, " 5 ", "2147483648", "99999999999999999999")) {
            for (String field : List.of("section_ordinal", "max_tokens")) {
                McpSchema.CallToolResult result = call("kb_get_document", Map.of(
                        "doc_id", 42, field, bad));
                assertThat(result.isError()).as("kb_get_document.%s=%s", field, bad).isTrue();
                assertThat(structured(result)).as("kb_get_document.%s=%s", field, bad)
                        .containsEntry("code", "invalid_argument");
            }
        }
        for (Object bad : List.of(1.5, " 5 ", "99999999999999999999")) {
            for (String field : List.of("doc_id", "chunk_id")) {
                Map<String, Object> arguments = "doc_id".equals(field)
                        ? Map.of("doc_id", bad)
                        : Map.of("doc_id", 42, field, bad);
                McpSchema.CallToolResult result = call("kb_get_document", arguments);
                assertThat(result.isError()).as("kb_get_document.%s=%s", field, bad).isTrue();
                assertThat(structured(result)).as("kb_get_document.%s=%s", field, bad)
                        .containsEntry("code", "invalid_argument");
            }
        }
    }

    @Test
    void validNumericStringsAreAcceptedAndParsedConsistently() {
        McpSchema.CallToolResult search = call("kb_search", Map.of(
                "query", "LOCK TABLE", "mode", "keyword", "top_k", "5",
                "offset", "0", "max_snippet_tokens", "300"));
        assertThat(search.isError()).isFalse();
        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captured.capture());
        assertThat(captured.getValue().topK()).isEqualTo(5);
        assertThat(captured.getValue().offset()).isZero();
        assertThat(captured.getValue().maxSnippetTokens()).isEqualTo(300);

        McpSchema.CallToolResult document = call("kb_get_document",
                Map.of("doc_id", "42", "section_ordinal", "0", "max_tokens", "300"));
        assertThat(document.isError()).isFalse();
        McpSchema.CallToolResult chunk = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", "101"));
        assertThat(chunk.isError()).isFalse();
    }

    @Test
    void searchErrorsCarryAMachineReadableCodeAndNoSearchFailedPrefix() {
        when(searchService.search(any())).thenThrow(new SearchException(
                SearchException.INVALID_QUERY,
                "The query could not be parsed as a search expression."));

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "job OR AND NOT", "mode", "keyword"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "invalid_query");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .doesNotContain("Search failed");
    }

    @Test
    void expandParameterDisablesGlossaryExpansion() {
        when(searchService.search(any())).thenReturn(emptyResult("sperren"));

        call("kb_search", Map.of("query", "sperren", "mode", "keyword", "expand", false));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(searchService).search(captured.capture());
        assertThat(captured.getValue().expand()).isFalse();
    }

    @Test
    void invalidArgumentsReturnToolErrors() {
        assertThat(call("kb_search", Map.of()).isError()).isTrue();
        assertThat(call("kb_get_document", Map.of()).isError()).isTrue();
        assertThat(call("kb_get_document", Map.of("doc_id", 999)).isError()).isTrue();
        assertThat(call("kb_get_document", Map.of("doc_id", "abc")).isError()).isTrue();
        assertThat(call("kb_get_document", Map.of("doc_id", 42, "lines", "not-lines")).isError())
                .isTrue();
        assertThat(call("kb_get_document", Map.of("doc_id", 42, "lines", "L58-L42")).isError())
                .isTrue();
        assertThat(call("kb_list_sources", Map.of("limit", 0)).isError()).isTrue();
        assertThat(call("kb_list_sources", Map.of("limit", 201)).isError()).isTrue();
        assertThat(call("kb_list_sources", Map.of("cursor", "not-a-cursor")).isError()).isTrue();
        assertThat(structured(call("kb_search", Map.of())))
                .containsEntry("code", "invalid_argument");
    }

    @Test
    void searchPageEchoesOffsetAndNextOffset() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", List.of(hit(121L, 42L, 42, 58, SNIPPET)),
                89, 1, true, 20, "keyword", Instant.parse("2026-10-24T10:00:00Z")));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "LOCK TABLE", "mode", "keyword", "top_k", 1, "offset", 20,
                "version", "11.5", "format", "both"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("offset", 20).containsEntry("next_offset", 21);
        assertThat(structured).containsEntry("total_matches", 89L);
        assertThat(asMap(structured.get("filters"))).containsEntry("version", "11.5");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("Next offset: 21");
    }

    @Test
    void vectorAndHybridHitsStateWhatTheirScoreMeans() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", List.of(hit(101L, 42L, 42, 58, SNIPPET)), 1, 1, false,
                0, "vector", Instant.parse("2026-10-24T10:00:00Z"), 7));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "vector", "profile", "full",
                        "diagnostics", true)));
        Map<String, Object> first = asMap(((List<?>) structured.get("hits")).get(0));

        assertThat(structured).containsEntry("candidate_matches", 7L);
        assertThat(first).containsEntry("score_kind", "lucene_cosine");
        // A Lucene COSINE score of 0.5 is a cosine of 0.0, not 0.5.
        assertThat((Double) first.get("score")).isEqualTo(0.5);
        assertThat((Double) first.get("similarity")).isEqualTo(0.0);

        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", List.of(hit(101L, 42L, 42, 58, SNIPPET)), 1, 1, false,
                0, "hybrid", Instant.parse("2026-10-24T10:00:00Z"), 3));

        Map<String, Object> hybrid = structured(call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "hybrid", "profile", "full")));
        Map<String, Object> hybridHit = asMap(((List<?>) hybrid.get("hits")).get(0));

        assertThat(hybridHit).containsEntry("score_kind", "rrf")
                .doesNotContainKey("similarity");
    }

    @Test
    void searchPageStopsAtThePagingWindowInsteadOfRepeatingItself() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", List.of(hit(101L, 42L, 42, 58, SNIPPET)),
                500, 1, true, 180, "keyword", Instant.parse("2026-10-24T10:00:00Z")));

        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "LOCK TABLE", "mode", "keyword", "top_k", 1, "offset", 180,
                "format", "both"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("next_offset", null).containsEntry("truncated", true);
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("paging window")
                .doesNotContain("Next offset:");
    }

    @Test
    void searchWithoutHighlightsOmitsCharacterSpans() {
        McpSchema.CallToolResult result = call("kb_search", Map.of(
                "query", "LOCK TABLE", "mode", "keyword", "include_highlights", false));

        assertThat(result.isError()).isFalse();
        List<?> hits = (List<?>) structured(result).get("hits");
        assertThat(asMap(hits.get(0))).doesNotContainKey("highlight_spans");
    }

    @Test
    void getDocumentResolvesCitedChunkAndReportsTruncation() {
        DocumentService.DocumentRead focused = documentRead(true, 4);
        when(documentService.readForTool(eq(42L), any(), eq(101L), any(), any(), anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focused));

        McpSchema.CallToolResult result = call("kb_get_document", Map.of(
                "doc_id", 42, "chunk_id", 101, "include_neighbors", true, "max_tokens", 400));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("focus_chunk_id", 101L);
        assertThat(structured).containsEntry("truncated", true);
        assertThat(structured).containsEntry("next_section_ordinal", 4);
        List<?> sections = (List<?>) structured.get("sections");
        assertThat((List<Long>) asMap(sections.get(0)).get("chunk_ids")).containsExactly(101L);
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("TRUNCATED").contains("Next section: 4")
                .contains("[chunk 101]");
    }

    @Test
    void getDocumentReportsNextChunkIdWhenNeighboursAreTruncated() {
        when(documentService.readForTool(eq(42L), any(), eq(101L), any(), any(), anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedRead(101L, true, 102L)));
        when(documentService.readForTool(eq(42L), any(), eq(102L), any(), any(), anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedRead(102L, false, null)));

        McpSchema.CallToolResult result = call("kb_get_document", Map.of(
                "doc_id", 42, "chunk_id", 101, "include_neighbors", true, "max_tokens", 300));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("focus_chunk_id", 101L)
                .containsEntry("truncated", true)
                .containsEntry("next_chunk_id", 102L);
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("Continue with chunk_id=102")
                .contains("kb_get_document with chunk_id=102");

        McpSchema.CallToolResult chained = call("kb_get_document", Map.of(
                "doc_id", 42, "chunk_id", 102, "include_neighbors", true, "max_tokens", 300));

        assertThat(chained.isError()).isFalse();
        Map<String, Object> chainedStructured = structured(chained);
        assertThat(chainedStructured).containsEntry("focus_chunk_id", 102L)
                .containsEntry("next_chunk_id", null);
        assertThat((List<Long>) asMap(((List<?>) chainedStructured.get("sections")).get(0))
                .get("chunk_ids")).contains(102L);
        assertThat(((McpSchema.TextContent) chained.content().get(0)).text())
                .doesNotContain("Continue with chunk_id");
    }

    @Test
    void getDocumentIncludesNeighboursByDefaultForAChunkRead() {
        when(documentService.readForTool(eq(42L), any(), eq(101L), any(), any(), anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedReadWithNeighbours(false, null)));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 101));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        Map<String, Object> section = asMap(((List<?>) structured.get("sections")).get(0));
        assertThat((List<Long>) section.get("chunk_ids")).containsExactly(100L, 101L);
        assertThat(structured).containsEntry("focus_chunk_id", 101L)
                .containsEntry("next_chunk_id", null);
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("Note: includes adjacent chunks")
                .contains("pass include_neighbors=false for the bare chunk")
                .contains("[chunk 100]")
                .contains("[chunk 101]");
    }

    @Test
    void getDocumentExplicitFalseReturnsTheBareChunk() {
        when(documentService.readForTool(eq(42L), any(), eq(101L), any(), any(), anyInt(), eq(false)))
                .thenReturn(java.util.Optional.of(focusedRead(101L, false, null)));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 101, "include_neighbors", false));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        Map<String, Object> section = asMap(((List<?>) structured.get("sections")).get(0));
        assertThat((List<Long>) section.get("chunk_ids")).containsExactly(101L);
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .doesNotContain("Note: includes adjacent chunks");
    }

    @Test
    void getDocumentSectionReadKeepsNeighboursOff() {
        when(documentService.readForTool(eq(42L), eq(0), any(), any(), any(), anyInt(), eq(false)))
                .thenReturn(java.util.Optional.of(documentRead()));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "section_ordinal", 0));

        assertThat(result.isError()).isFalse();
        verify(documentService).readForTool(eq(42L), eq(0), any(), any(), any(), eq(2000), eq(false));
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .doesNotContain("Note: includes adjacent chunks");
    }

    @Test
    void getDocumentDefaultChunkReadStillReportsTheNextChunkWhenTruncated() {
        when(documentService.readForTool(eq(42L), any(), eq(101L), any(), any(), anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedReadWithNeighbours(true, 102L)));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 101, "max_tokens", 300));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("focus_chunk_id", 101L)
                .containsEntry("truncated", true)
                .containsEntry("next_chunk_id", 102L);
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("Continue with chunk_id=102");
    }

    @Test
    void getDocumentReportsAnUnknownSectionOrdinalAsStructuredError() {
        when(documentService.readForTool(eq(42L), eq(999), any(), any(), any(), anyInt(), anyBoolean()))
                .thenThrow(new DocumentService.UnknownSectionException(42L, 999, 3));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "section_ordinal", 999));

        assertThat(result.isError()).isTrue();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("error", "unknown_section")
                .containsEntry("doc_id", 42L)
                .containsEntry("requested_section_ordinal", 999)
                .containsEntry("total_sections", 3);
        assertThat(asMap(structured.get("valid_section_range")))
                .containsEntry("min", 0)
                .containsEntry("max", 2);
        assertThat((String) structured.get("message")).contains("Unknown section ordinal 999")
                .contains("valid range 0..2");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("valid range 0..2");
    }

    @Test
    void getDocumentMarksASectionWithoutChunksAsEmpty() {
        when(documentService.readForTool(eq(42L), eq(5), any(), any(), any(), anyInt(), anyBoolean()))
                .thenReturn(java.util.Optional.of(emptySectionRead()));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "section_ordinal", 5));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("next_chunk_id", null).containsEntry("truncated", false);
        Map<String, Object> section = asMap(((List<?>) structured.get("sections")).get(0));
        assertThat(section).containsEntry("ordinal", 5).containsEntry("empty", true);
        assertThat((List<?>) section.get("chunk_ids")).isEmpty();
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("## [5] Page 1")
                .contains("no indexed chunks");
    }

    @Test
    void getDocumentResolvesLineRangeWhenChunkIdIsUnknown() {
        when(documentService.readForTool(eq(42L), any(), eq(null), eq(42), eq(58), anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedRead(101L, false, null)));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "lines", "L42-L58"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("truncated", false);
        assertThat(structured).containsEntry("next_section_ordinal", null);
        assertThat(structured).containsEntry("line_range_alignment", "exact")
                .containsEntry("unaligned_range", false)
                .containsEntry("resolved_chunk_id", 101L)
                .containsEntry("resolved_citation", "[42:L42-L58]")
                .containsEntry("doc_rev", 1L)
                .containsEntry("content_hash", "hash")
                .containsEntry("index_generation", 3L);
        assertThat(asMap(structured.get("resolved_lines")))
                .containsEntry("start", 42)
                .containsEntry("end", 58);
        Map<String, Object> chunk = asMap(((List<?>) asMap(
                ((List<?>) structured.get("sections")).get(0)).get("chunks")).get(0));
        assertThat(chunk).containsEntry("chunk_hash", "chunk-hash");
    }

    @Test
    void getDocumentFlagsAStaleLineRangeAsOverlap() {
        when(documentService.readForTool(eq(42L), any(), eq(null), eq(40), eq(50),
                anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedRead(101L, false, null)));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "lines", "L40-L50"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("line_range_alignment", "overlap")
                .containsEntry("unaligned_range", true)
                .containsEntry("resolved_chunk_id", 101L)
                .containsEntry("resolved_citation", "[42:L42-L58]")
                .containsEntry("requested_lines", Map.of("start", 40, "end", 50))
                .containsEntry("resolved_lines", Map.of("start", 42, "end", 58));
        assertThat((String) structured.get("line_range_warning"))
                .contains("did not match a chunk exactly")
                .contains("chunk 101")
                .contains("L42-L58");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("did not match a chunk exactly");
    }

    @Test
    void getDocumentRejectsALineRangeBeyondTheEndInsteadOfFallingBackToTheStart() {
        when(documentService.readForTool(eq(42L), any(), isNull(), eq(999999), eq(1000000),
                anyInt(), eq(true)))
                .thenThrow(new DocumentService.LinesOutOfRangeException(42L, 999999, 1000000, 1, 58));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "lines", "L999999-L1000000"));

        assertThat(result.isError()).isTrue();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("error", "lines_out_of_range")
                .containsEntry("doc_id", 42L)
                .containsEntry("max_line", 58);
        assertThat(asMap(structured.get("valid_line_range")))
                .containsEntry("min", 1)
                .containsEntry("max", 58);
        assertThat(asMap(structured.get("requested_lines")))
                .containsEntry("start", 999999)
                .containsEntry("end", 1000000);
        assertThat((String) structured.get("message")).contains("valid range is 1..58");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("valid range is 1..58");
    }

    @Test
    void getDocumentRejectsALineRangeBeforeTheStart() {
        when(documentService.readForTool(eq(42L), any(), isNull(), eq(1), eq(5),
                anyInt(), eq(true)))
                .thenThrow(new DocumentService.LinesOutOfRangeException(42L, 1, 5, 10, 58));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "lines", "L1-L5"));

        assertThat(result.isError()).isTrue();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("error", "lines_out_of_range")
                .containsEntry("doc_id", 42L);
        assertThat(asMap(structured.get("valid_line_range")))
                .containsEntry("min", 10)
                .containsEntry("max", 58);
    }

    @Test
    void getDocumentKeepsTheReversedRangeError() {
        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "lines", "L58-L42"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "invalid_argument");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("lines must look like");
    }

    @Test
    void getDocumentRejectsAmbiguousSelectors() {
        McpSchema.CallToolResult chunkAndSection = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 101, "section_ordinal", 0));
        McpSchema.CallToolResult chunkAndLines = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 101, "lines", "L42-L58"));
        McpSchema.CallToolResult linesAndSection = call("kb_get_document",
                Map.of("doc_id", 42, "lines", "L42-L58", "section_ordinal", 0));

        for (McpSchema.CallToolResult result : List.of(chunkAndSection, chunkAndLines,
                linesAndSection)) {
            assertThat(result.isError()).isTrue();
            assertThat(structured(result)).containsEntry("error", "ambiguous_selector")
                    .containsEntry("expected", "exactly one of chunk_id, lines or section_ordinal");
            assertThat((String) structured(result).get("message"))
                    .contains("pass exactly one of chunk_id, lines or section_ordinal");
        }
        assertThat(strings(structured(chunkAndSection), "provided_selectors"))
                .containsExactly("chunk_id", "section_ordinal");
        assertThat(strings(structured(chunkAndLines), "provided_selectors"))
                .containsExactly("chunk_id", "lines");
        assertThat(strings(structured(linesAndSection), "provided_selectors"))
                .containsExactly("lines", "section_ordinal");
    }

    @Test
    void getDocumentKeepsTheFocusChunkCompleteUnderTheSoftBudget() {
        when(documentService.readForTool(eq(42L), any(), eq(101L), isNull(), isNull(),
                anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedReadWithText("x".repeat(1000))));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 101, "max_tokens", 100));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("truncated", false);
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("x".repeat(1000));
    }

    @Test
    void getDocumentHardBudgetCutsTheTextAndWarnsAboutPartialCitations() {
        when(documentService.readForTool(eq(42L), any(), eq(101L), isNull(), isNull(),
                anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedReadWithText("x".repeat(1000))));

        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 101, "max_tokens", 100, "hard_budget", true));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("truncated", true)
                .containsEntry("hard_budget", true);
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).doesNotContain("x".repeat(1000))
                .contains("hard_budget=true cut the text at max_tokens * 4 characters")
                .contains("citations may be partial");
        assertThat((String) structured.get("hard_budget_note"))
                .contains("citations may be partial");
        Map<String, Object> section = asMap(((List<?>) structured.get("sections")).get(0));
        Map<String, Object> chunk = asMap(((List<?>) section.get("chunks")).get(0));
        assertThat(chunk).doesNotContainKey("text").containsKey("chunk_id");
    }

    @Test
    void getDocumentHardBudgetDoesNotClaimTruncationWhenNothingWasCut() {
        when(documentService.readForTool(eq(42L), any(), eq(101L), isNull(), isNull(),
                anyInt(), eq(true)))
                .thenReturn(java.util.Optional.of(focusedReadWithText("short body")));

        McpSchema.CallToolResult result = call("kb_get_document", Map.of(
                "doc_id", 42, "chunk_id", 101, "max_tokens", 20000, "hard_budget", true));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("hard_budget", true)
                .containsEntry("truncated", false)
                .doesNotContainKey("hard_budget_note");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .doesNotContain("hard_budget=true cut");
    }

    @Test
    void getDocumentSeparatesUnknownDocumentFromUnknownChunk() {
        when(documentService.readForTool(eq(999L), any(), any(), any(), any(), anyInt(),
                anyBoolean()))
                .thenThrow(new DocumentService.UnknownDocumentException(999L));
        when(documentService.readForTool(eq(42L), any(), eq(555L), isNull(), isNull(), anyInt(),
                eq(true)))
                .thenThrow(new DocumentService.UnknownChunkException(42L, 555L));

        McpSchema.CallToolResult missingDocument = call("kb_get_document",
                Map.of("doc_id", 999));
        McpSchema.CallToolResult missingChunk = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 555));

        assertThat(missingDocument.isError()).isTrue();
        assertThat(structured(missingDocument)).containsEntry("error", "unknown_document")
                .containsEntry("doc_id", 999L);
        assertThat(((McpSchema.TextContent) missingDocument.content().get(0)).text())
                .contains("No document 999 found")
                .doesNotContain("chunk");

        assertThat(missingChunk.isError()).isTrue();
        assertThat(structured(missingChunk)).containsEntry("error", "unknown_chunk")
                .containsEntry("doc_id", 42L)
                .containsEntry("chunk_id", 555L);
        assertThat(((McpSchema.TextContent) missingChunk.content().get(0)).text())
                .contains("No chunk 555 found in document 42");
    }

    @Test
    void statsAndHealthReadTheCacheWithoutARefreshOption() {
        call("kb_stats", Map.of());
        call("kb_stats", Map.of());
        verify(statsService, times(1)).stats();

        call("kb_health", Map.of());
        call("kb_health", Map.of());
        verify(runtimeStatus, times(1)).status();

        assertThat(catalog.toolSpecifications()).allSatisfy(spec ->
                assertThat(spec.tool().inputSchema().toString()).doesNotContain("refresh"));
    }

    @Test
    void healthShowsVectorsCoveredChunksAndStaleRows() {
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "none",
                Map.of("chunks", 34791L, "embedded_vectors", 34746L,
                        "covered_chunks", 34791L, "embedding_coverage_ratio", 1.0,
                        "dedup_factor", 1.001,
                        "embedded_chunks", 34746L, "embedded_coverage", 34791L,
                        "orphaned_embeddings", 63569L)));

        McpSchema.CallToolResult result = call("kb_health", Map.of());

        assertThat(result.isError()).isFalse();
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("Embedding: 34746 distinct vectors")
                .contains("34791/34791 covered chunks")
                .contains("coverage 1.0")
                .contains("63569 stale rows")
                .doesNotContain("34746/34791 coverage");
        Map<String, Object> structured = structured(result);
        Map<String, Object> details = asMap(structured.get("details"));
        assertThat(details)
                .containsEntry("embedded_vectors", 34746L)
                .containsEntry("covered_chunks", 34791L)
                .containsEntry("embedding_coverage_ratio", 1.0)
                .containsEntry("dedup_factor", 1.001)
                // Deprecated aliases.
                .containsEntry("embedded_chunks", 34746L)
                .containsEntry("embedded_coverage", 34791L);
        assertThat((String) structured.get("build_sha")).isNotBlank();
        assertThat(structured).containsEntry("corpus_fingerprint", "test-fingerprint");
    }

    @Test
    void healthShowsEmbeddingFallbackWhenTheSelfTestFailed() {
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.DEGRADED,
                List.of("Embedding self-test failed: Cannot load embedding model; vector and "
                        + "hybrid search fall back to keyword"),
                "Check the ONNX model/tokenizer files",
                Map.of("chunks", 10L, "embedded_vectors", 0L, "covered_chunks", 0L,
                        "embedding", "fallback", "embedding_self_test", "failed")));

        McpSchema.CallToolResult result = call("kb_health", Map.of());

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("Embedding: fallback (self-test failed; keyword search only)");
        Map<String, Object> details = asMap(structured(result).get("details"));
        assertThat(details)
                .containsEntry("embedding", "fallback")
                .containsEntry("embedding_self_test", "failed");
    }

    @Test
    void healthShowsAnnSelfRecallWithSampleAndInterval() {
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "none",
                Map.of("chunks", 35371L, "ann_recall", 0.99,
                        "ann_recall_hits", 198, "ann_recall_samples", 200,
                        "ann_recall_ci_low", 0.965, "ann_recall_ci_high", 0.998,
                        "ann_recall_duration_ms", 118L)));

        McpSchema.CallToolResult result = call("kb_health", Map.of());

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("ANN self-recall: 0.99")
                .contains("top-3")
                .contains("n=200")
                .contains("hits=198")
                .contains("Wilson 95% CI 0.965-0.998")
                .contains("118 ms");
    }

    @Test
    void healthShowsDisabledAnnSelfRecallWithoutASampleLine() {
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "none",
                Map.of("chunks", 10L, "ann_recall", "disabled",
                        "ann_recall_samples", 0)));

        McpSchema.CallToolResult result = call("kb_health", Map.of());

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("ANN self-recall: disabled")
                .doesNotContain("n=0");
    }

    @Test
    void healthReportsIncompleteCoverageAsReason() {
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.DEGRADED,
                List.of("Embedding coverage is incomplete: covered_chunks=8 of chunks=10 "
                        + "(coverage 0.8)"),
                "Run --kb.mode=rebuild-index",
                Map.of("chunks", 10L, "covered_chunks", 8L,
                        "embedding_coverage_ratio", 0.8, "embedded_vectors", 8L)));

        McpSchema.CallToolResult result = call("kb_health", Map.of());

        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("status", "DEGRADED");
        assertThat((List<?>) structured.get("reasons"))
                .anySatisfy(reason -> assertThat(reason.toString())
                        .contains("covered_chunks=8 of chunks=10"));
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("8/10 covered chunks").contains("coverage 0.8");
    }

    @Test
    void statsAggregatesDocumentsChunksEmbeddingsFailuresAndSources() {
        when(statsService.stats()).thenReturn(new StatsService.KbStats(
                178, 34_791, 34_791, 12, 7, Instant.EPOCH, Instant.EPOCH, 42,
                34_746, "multilingual-e5-small", true,
                List.of(source(1L, "Alpha"), source(3L, "zeta")),
                3, 5, 34_791, 1.0,
                new StatsService.OnlineMetrics(42, 3, 0.0714, 30, 24, 0.8, 18, 42,
                        List.of(new StatsService.ProductMetrics(
                                        "db2", 20, 1, 0.05, 16, 14, 0.875, 15, 30),
                                new StatsService.ProductMetrics(
                                        "unscoped", 22, 2, 0.0909, 14, 10, 0.7143, 21, 45)))));
        when(documentRepository.countChunksBySource())
                .thenReturn(Map.of(1L, 1_000L, 3L, 33_791L));
        when(statsService.answerabilityFillRate())
                .thenReturn(new QueryLogRepository.AnswerabilityFillRate(42, 30, 0.7143));

        McpSchema.CallToolResult result = call("kb_stats", Map.of("detail", "full"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured)
                .containsEntry("documents", 178L)
                .containsEntry("chunks", 34_791L)
                .containsEntry("indexed_chunks", 34_791L)
                .containsEntry("embedded_vectors", 34_746L)
                .containsEntry("covered_chunks", 34_791L)
                .containsEntry("embedding_coverage_ratio", 1.0)
                .containsEntry("failed_documents", 3L)
                .containsEntry("unresolved_skipped_items", 5L)
                .containsEntry("query_count", 42L)
                .containsEntry("query_log_answerable", 30L)
                .containsEntry("query_log_answerability_ratio", 0.7143)
                .containsEntry("zero_hit_rate", 0.0714)
                .containsEntry("answerable_rate", 0.8)
                .containsEntry("latency_p50_ms", 18)
                .containsEntry("latency_p95_ms", 42)
                .containsEntry("rows_with_verdict", 30L)
                // Deprecated alias for one release.
                .containsEntry("embedded_chunks", 34_746L)
                .containsEntry("corpus_fingerprint", "test-fingerprint");
        assertThat(structured).containsEntry("chunks_by_kind",
                Map.of("prose", 10L, "table", 2L));
        assertThat((String) structured.get("build_sha")).isNotBlank();
        assertThat(structured).containsKey("build_dirty");
        assertThat((List<?>) structured.get("query_metrics_by_product")).hasSize(2);

        Map<String, Map<String, Object>> byName = sources(structured).stream()
                .map(KbToolCatalogContractTest::asMap)
                .collect(Collectors.toMap(source -> (String) source.get("name"),
                        source -> source));
        assertThat(byName.get("Alpha"))
                .containsEntry("documents", 2L)
                .containsEntry("chunks", 1_000L);
        assertThat(byName.get("zeta")).containsEntry("chunks", 33_791L);

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("Distinct embedding vectors: 34746")
                .contains("Embedding coverage: 1.0 (34791/34791 chunks, 1.001 chunks per vector)")
                .contains("Failed documents: 3")
                .contains("Unresolved skipped items: 5")
                .contains("Query-log entries: 42")
                .contains("Query log answerability: 0.7143 (30/42 queries)")
                .contains("Query zero-hit rate: 7.14% (3/42)")
                .contains("Query answerable rate: 80.00% (24/30 with verdict)")
                .contains("Query latency p50/p95: 18 ms/42 ms")
                .contains("Query metrics db2: 20 queries, zero-hit 5.00%, answerable 87.50%, "
                        + "p95 30 ms");
    }

    @Test
    void adminSurfaceAddsReadOnlyIngestStatusTool() {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        AdminIngestService admin = mock(AdminIngestService.class);
        when(admin.isEnabled()).thenReturn(true);
        when(admin.status(null)).thenReturn(new AdminIngestService.IngestStatus(
                77L, "COMPLETED", "ibm-zos", false,
                Instant.parse("2026-10-24T10:00:00Z"),
                Instant.parse("2026-10-24T10:02:00Z"), "COMPLETED", 120, 118, 120_000L,
                12, 2, 1, 4, 3));
        KbToolCatalog adminCatalog = new KbToolCatalog(searchService, documentService,
                statsService, sourceRepository, documentRepository,
                mock(RuntimeStatusService.class), Optional.of(admin), Optional.empty(), properties,
                new KbMetrics(new SimpleMeterRegistry()),
                new KbReadCache(statsService, mock(RuntimeStatusService.class),
                        mock(IndexStateRepository.class), documentRepository, properties));

        McpServerFeatures.SyncToolSpecification spec = adminCatalog.toolSpecifications().stream()
                .filter(candidate -> candidate.tool().name().equals("kb_ingest_status"))
                .findFirst().orElseThrow();
        assertThat(spec.tool().annotations().readOnlyHint()).isTrue();
        assertThat(spec.tool().annotations().idempotentHint()).isTrue();

        McpSchema.CallToolResult result = spec.callHandler().apply(null,
                new McpSchema.CallToolRequest("kb_ingest_status", Map.of(), null));
        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("execution_id", 77L)
                .containsEntry("status", "COMPLETED")
                .containsEntry("write_count", 118L)
                .containsEntry("commit_count", 12L)
                .containsEntry("read_skip_count", 2L)
                .containsEntry("write_skip_count", 1L)
                .containsEntry("filter_count", 4L)
                .containsEntry("failed_count", 3L);

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("committed: 12")
                .contains("Skips: read=2, write=1, filtered=4")
                .contains("Failed items: 3");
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
                "version", "offset", "include_highlights", "max_snippet_tokens", "expand");
        assertThat(asMap(searchProperties.get("offset")))
                .containsEntry("minimum", 0).containsEntry("maximum", 180);
        assertThat(asMap(searchProperties.get("expand"))).containsEntry("default", true);

        Map<String, Object> documentSchema = spec("kb_get_document").tool().inputSchema();
        assertThat(documentSchema.get("required")).isEqualTo(List.of("doc_id"));
        Map<String, Object> documentProperties = asMap(documentSchema.get("properties"));
        assertThat(documentProperties)
                .containsKeys("chunk_id", "lines", "section_ordinal", "include_neighbors",
                        "max_tokens", "hard_budget");
        assertThat(asMap(documentProperties.get("hard_budget"))).containsEntry("default", false);
        assertThat((String) asMap(documentProperties.get("max_tokens")).get("description"))
                .contains("Soft text budget")
                .contains("focus chunk is always returned complete");
        assertThat(spec("kb_get_document").tool().description())
                .contains("max_tokens is a SOFT budget")
                .contains("hard_budget=true")
                .contains("citations may be partial")
                .contains("Pass exactly one selector")
                .contains("lines_out_of_range");
    }

    @Test
    void everyToolIsAnnotatedReadOnlyAndIdempotent() {
        Set<String> names = catalog.toolSpecifications().stream()
                .map(spec -> spec.tool().name())
                .collect(Collectors.toSet());
        assertThat(names).containsExactlyInAnyOrder(
                "kb_search", "kb_get_document", "kb_list_documents", "kb_list_sources",
                "kb_stats", "kb_health");
        assertThat(names).doesNotContain("kb_ingest", "kb_ingest_status");

        for (McpServerFeatures.SyncToolSpecification spec : catalog.toolSpecifications()) {
            McpSchema.ToolAnnotations annotations = spec.tool().annotations();
            assertThat(annotations).as(spec.tool().name() + " annotations").isNotNull();
            assertThat(annotations.readOnlyHint()).as(spec.tool().name()).isTrue();
            boolean volatilePayload = java.util.Set.of("kb_search", "kb_stats", "kb_health")
                    .contains(spec.tool().name());
            assertThat(annotations.idempotentHint()).as(spec.tool().name())
                    .isEqualTo(!volatilePayload);
            assertThat(annotations.openWorldHint()).as(spec.tool().name()).isFalse();
            assertThat(annotations.destructiveHint()).as(spec.tool().name()).isFalse();
        }
    }

    @Test
    void listDocumentsSchemaDeclaresOptionalFiltersAndBounds() {
        McpServerFeatures.SyncToolSpecification spec = spec("kb_list_documents");
        Map<String, Object> schema = spec.tool().inputSchema();

        assertThat(schema.get("required")).isEqualTo(List.of());
        assertThat(schema.get("additionalProperties")).isEqualTo(false);
        Map<String, Object> properties = asMap(schema.get("properties"));
        assertThat(properties).containsKeys("source", "product", "lang", "status", "limit",
                "offset");
        assertThat(asMap(properties.get("limit")))
                .containsEntry("minimum", 1)
                .containsEntry("maximum", 50)
                .containsEntry("default", 20);
        assertThat(asMap(properties.get("offset")))
                .containsEntry("minimum", 0)
                .containsEntry("maximum", 5000)
                .containsEntry("default", 0);
        assertThat(asMap(properties.get("status"))).containsEntry("default", "ACTIVE");
        assertThat(spec.tool().annotations().readOnlyHint()).isTrue();
    }

    @Test
    void listDocumentsReturnsMetadataWithoutTextOrSnippets() {
        when(documentRepository.countSummaries(any(), any(), any(), any())).thenReturn(1L);
        when(documentRepository.findSummaries(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of(summary(42L, "LOCK TABLE", "db2", "en",
                        DocumentStatus.ACTIVE, 3L, "ibm-db2")));

        McpSchema.CallToolResult result = call("kb_list_documents", Map.of());

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsOnlyKeys("total_matches", "returned", "offset",
                "next_offset", "truncated", "documents");
        assertThat(structured).containsEntry("total_matches", 1L)
                .containsEntry("returned", 1)
                .containsEntry("offset", 0)
                .containsEntry("next_offset", null)
                .containsEntry("truncated", false);

        Map<String, Object> document = asMap(((List<?>) structured.get("documents")).get(0));
        assertThat(document).containsOnlyKeys("doc_id", "title", "uri", "product", "version",
                "lang", "status", "chunks", "source");
        assertThat(document).doesNotContainKeys("snippet", "text", "body", "content", "chunks_text");
        assertThat(document)
                .containsEntry("doc_id", 42L)
                .containsEntry("title", "LOCK TABLE")
                .containsEntry("uri", "https://example.test/42")
                .containsEntry("product", "db2")
                .containsEntry("version", "11.5")
                .containsEntry("lang", "en")
                .containsEntry("status", "ACTIVE")
                .containsEntry("chunks", 3L)
                .containsEntry("source", "ibm-db2");

        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).startsWith("1 documents")
                .contains("- [42] LOCK TABLE (db2 11.5, en, ACTIVE, 3 chunks, ibm-db2)")
                .doesNotContain(SNIPPET, SNIPPET_WITHOUT_TERMS);
    }

    @Test
    void listDocumentsExpandsDb2AliasAndPassesFilters() {
        call("kb_list_documents", Map.of("source", "IBM-DB2", "product", "DB2", "lang", "EN",
                "status", "disabled", "limit", 5, "offset", 10));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> products = ArgumentCaptor.forClass(List.class);
        ArgumentCaptor<String> source = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<String> lang = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<DocumentStatus> status = ArgumentCaptor.forClass(DocumentStatus.class);
        ArgumentCaptor<Integer> limit = ArgumentCaptor.forClass(Integer.class);
        ArgumentCaptor<Integer> offset = ArgumentCaptor.forClass(Integer.class);

        verify(documentRepository).findSummaries(source.capture(), products.capture(),
                lang.capture(), status.capture(), limit.capture(), offset.capture());
        verify(documentRepository).countSummaries(source.getValue(), products.getValue(),
                lang.getValue(), status.getValue());

        assertThat(source.getValue()).isEqualTo("IBM-DB2");
        assertThat(products.getValue()).containsExactly("db2-luw", "db2-zos");
        assertThat(lang.getValue()).isEqualTo("EN");
        assertThat(status.getValue()).isEqualTo(DocumentStatus.DISABLED);
        assertThat(limit.getValue()).isEqualTo(5);
        assertThat(offset.getValue()).isEqualTo(10);
    }

    @Test
    void listDocumentsTreatsStatusAllAndBlankFiltersAsUnset() {
        call("kb_list_documents", Map.of("status", "ALL", "source", "  ", "product", "",
                "lang", ""));

        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<String>> products = ArgumentCaptor.forClass(List.class);
        verify(documentRepository).countSummaries(isNull(), products.capture(), isNull(),
                isNull());
        assertThat(products.getValue()).isEmpty();
    }

    @Test
    void listDocumentsPaginatesWithNextOffset() {
        when(documentRepository.countSummaries(any(), any(), any(), any())).thenReturn(3L);
        when(documentRepository.findSummaries(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenAnswer(invocation -> {
                    int offset = invocation.getArgument(5);
                    if (offset == 0) {
                        return List.of(
                                summary(1L, "Alpha", "db2-luw", "en", DocumentStatus.ACTIVE, 2L,
                                        "ibm-db2"),
                                summary(2L, "Beta", "db2-zos", "en", DocumentStatus.ACTIVE, 1L,
                                        "ibm-db2"));
                    }
                    return List.of(summary(3L, "Gamma", "cics", "de", DocumentStatus.ACTIVE, 0L,
                            "ibm-cics"));
                });

        Map<String, Object> first = structured(call("kb_list_documents",
                Map.of("limit", 2, "offset", 0)));
        assertThat(first).containsEntry("returned", 2)
                .containsEntry("total_matches", 3L)
                .containsEntry("next_offset", 2)
                .containsEntry("truncated", true);

        Map<String, Object> last = structured(call("kb_list_documents",
                Map.of("limit", 2, "offset", 2)));
        assertThat(last).containsEntry("returned", 1)
                .containsEntry("next_offset", null)
                .containsEntry("truncated", false);
    }

    @Test
    void listDocumentsEmptyResultHasNoNextOffset() {
        when(documentRepository.countSummaries(any(), any(), any(), any())).thenReturn(0L);
        when(documentRepository.findSummaries(any(), any(), any(), any(), anyInt(), anyInt()))
                .thenReturn(List.of());

        McpSchema.CallToolResult result = call("kb_list_documents",
                Map.of("product", "cobol", "source", "missing"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("total_matches", 0L)
                .containsEntry("returned", 0)
                .containsEntry("next_offset", null)
                .containsEntry("truncated", false);
        assertThat((List<?>) structured.get("documents")).isEmpty();
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .startsWith("0 documents");
    }

    @Test
    void listDocumentsRejectsInvalidArguments() {
        assertThat(call("kb_list_documents", Map.of("limit", 0)).isError()).isTrue();
        assertThat(call("kb_list_documents", Map.of("limit", 51)).isError()).isTrue();
        assertThat(call("kb_list_documents", Map.of("offset", -1)).isError()).isTrue();
        assertThat(call("kb_list_documents", Map.of("offset", 5001)).isError()).isTrue();
        assertThat(call("kb_list_documents", Map.of("status", "bogus")).isError()).isTrue();
    }

    @Test
    void searchResponseAlwaysCarriesStatusAndEffectiveScope() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", List.of(hit(101L, 42L, 42, 58, SNIPPET)),
                1, 1, false, 0, "keyword", Instant.parse("2026-10-24T10:00:00Z"),
                1, 0.5, true, "confident", "term_coverage_v1", false,
                0.5, "term_coverage_v1",
                io.github.dkruempe.kb.domain.SearchTimings.EMPTY, "answerable",
                "db2-luw", "11.5"));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "keyword")));

        assertThat(structured).containsEntry("answerability_status", "answerable")
                .containsEntry("effective_product", "db2-luw")
                .containsEntry("effective_version", "11.5");
    }

    @Test
    void everyToolErrorUsesTheSameEnvelope() {
        when(searchService.search(any())).thenThrow(new SearchException(
                SearchException.INVALID_QUERY, "The query could not be parsed."));

        Map<String, Object> invalid = structured(call("kb_search",
                Map.of("query", "job OR AND NOT")));
        assertThat(invalid).containsKeys("error", "code", "message", "details")
                .containsEntry("error", "invalid_query")
                .containsEntry("code", "invalid_query");

        when(documentService.readForTool(eq(42L), eq(999), any(), any(), any(), anyInt(),
                anyBoolean()))
                .thenThrow(new DocumentService.UnknownSectionException(42L, 999, 3,
                        List.of(6, 8, 9)));

        Map<String, Object> section = structured(call("kb_get_document",
                Map.of("doc_id", 42, "section_ordinal", 999)));
        assertThat(section).containsKeys("error", "code", "message", "details")
                .containsEntry("error", "unknown_section")
                .containsEntry("code", "unknown_section");
        assertThat((List<Integer>) asMap(section.get("details"))
                .get("available_section_ordinals")).containsExactly(6, 8, 9);
        assertThat(asMap(section.get("valid_section_range")))
                .containsEntry("min", 6).containsEntry("max", 9);
    }

    @Test
    void unsupportedLanguageIsAStructuredErrorNotASchemaFailure() {
        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "Spring Boot server.port", "lang", "de")));

        assertThat(structured).containsEntry("error", "unsupported_language")
                .containsEntry("code", "unsupported_language");
        assertThat((List<String>) asMap(structured.get("details")).get("supported"))
                .containsExactly("en");
    }

    @Test
    void getDocumentListsAllSectionsAndTheirOrdinals() {
        DocumentService.DocumentRead detail = documentRead();
        DocumentService.DocumentRead withOverview = new DocumentService.DocumentRead(
                detail.document(), detail.sections(), false, null, 2, 1, 1,
                null, List.of(), null,
                List.of(new DocumentService.SectionInfo(6, 2, "Intro", 1, false),
                        new DocumentService.SectionInfo(8, 2, "Usage", 0, true)));
        when(documentService.readForTool(eq(42L), any(), any(), any(), any(), anyInt(),
                anyBoolean())).thenReturn(java.util.Optional.of(withOverview));

        Map<String, Object> structured = structured(call("kb_get_document",
                Map.of("doc_id", 42)));

        assertThat((List<Integer>) structured.get("available_section_ordinals"))
                .containsExactly(6, 8);
        assertThat(asMap(structured.get("valid_section_range")))
                .containsEntry("min", 6).containsEntry("max", 8);
        assertThat(structured).containsEntry("section_overview_truncated", false);
        assertThat((List<?>) structured.get("section_overview")).hasSize(2);
    }

    @Test
    void listSourcesReportsTheProductsOfEachSource() {
        when(documentRepository.findProductsBySource()).thenReturn(Map.of(
                1L, List.of("db2-luw", "cics")));

        Map<String, Object> page = structured(call("kb_list_sources", Map.of()));
        Map<String, Map<String, Object>> byName = sources(page).stream()
                .map(KbToolCatalogContractTest::asMap)
                .collect(Collectors.toMap(source -> (String) source.get("name"),
                        source -> source));

        assertThat((List<String>) byName.get("Alpha").get("products"))
                .containsExactly("db2-luw", "cics");
        assertThat((List<String>) byName.get("beta").get("products")).isEmpty();
    }

    @Test
    void defaultSearchPayloadStaysInsideTheAgentBudget() throws Exception {
        List<SearchHit> hits = new java.util.ArrayList<>();
        for (int i = 0; i < 8; i++) {
            hits.add(hitWithProduct(100L + i, 42L, 42, 58,
                    SNIPPET.repeat(8), "db2-luw"));
        }
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", hits, 8, 8, false, 0, "keyword",
                Instant.parse("2026-10-24T10:00:00Z")));

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "LOCK TABLE", "mode", "keyword", "top_k", 8));
        String json = tools.jackson.databind.json.JsonMapper.builder().build()
                .writeValueAsString(structured(result));
        int chars = json.length()
                + ((McpSchema.TextContent) result.content().get(0)).text().length();

        assertThat(chars).as("brief top_k=8 payload").isLessThanOrEqualTo(6500);
    }

    @Test
    void toolListStaysInsideTheContextBudget() throws Exception {
        String json = tools.jackson.databind.json.JsonMapper.builder().build()
                .writeValueAsString(catalog.toolSpecifications().stream()
                        .map(McpServerFeatures.SyncToolSpecification::tool).toList());
        assertThat(json.length()).as("tools/list payload").isLessThanOrEqualTo(6000);
    }

    @Test
    void multiProductQuestionExposesScopedSubQuestionsInsteadOfARefusal() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "Spring Batch writes to a Db2 table", "Spring Batch writes to a Db2 table",
                List.of(), 0, 0, false, 0, "hybrid",
                Instant.parse("2026-10-24T10:00:00Z"), 0, 0.0, false, "entity_absent"));
        when(searchService.search(any(), isNull(), eq(false), eq(false))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return new SearchResult(request.query(), request.query(),
                    List.of(hitWithProduct(300L, 42L, 1, 2, SNIPPET, request.product())),
                    1, 1, false, 0, "hybrid", Instant.parse("2026-10-24T10:00:00Z"),
                    1, 0.7, true, "confident");
        });

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "Spring Batch writes to a Db2 table")));

        assertThat(structured).containsEntry("multi_product", true)
                .containsEntry("answerable", false)
                .containsEntry("primary_answerable", false)
                .containsEntry("multi_product_complete", false)
                .containsEntry("sub_questions_covered", 2L)
                .containsEntry("sub_questions_with_hits", 2L)
                .containsEntry("answerability_status", "partial_evidence")
                .containsEntry("answerability_reason", "multi_product_partial");
        List<?> subQuestions = (List<?>) structured.get("sub_questions");
        assertThat(subQuestions).hasSize(2);
        assertThat(subQuestions.stream().map(sub -> asMap(sub).get("product")).toList())
                .containsExactly("spring-batch", "db2");
        assertThat(((List<?>) asMap(subQuestions.get(0)).get("hits"))).isNotEmpty();
        assertThat(structured).containsEntry("sub_questions_complete", true);
        String text = ((McpSchema.TextContent) call("kb_search",
                Map.of("query", "Spring Batch writes to a Db2 table")).content().get(0)).text();
        assertThat(text).doesNotContain("No matches for")
                .contains("Partial multi-product evidence");
    }

    @Test
    void primaryAnswerableButMissingSubQuestionIsReportedAsPartial() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "Spring Batch writes to a Db2 table", "Spring Batch writes to a Db2 table",
                List.of(hitWithProduct(300L, 42L, 1, 2, SNIPPET, "spring-batch")),
                1, 1, false, 0, "hybrid", Instant.parse("2026-10-24T10:00:00Z"),
                1, 0.8, true, "confident"));
        when(searchService.search(any(), isNull(), eq(false), eq(false))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            boolean answerable = "spring-batch".equals(request.product());
            return new SearchResult(request.query(), request.query(),
                    answerable
                            ? List.of(hitWithProduct(300L, 42L, 1, 2, SNIPPET,
                                    request.product()))
                            : List.of(),
                    1, answerable ? 1 : 0, false, 0, "hybrid",
                    Instant.parse("2026-10-24T10:00:00Z"), 1, answerable ? 0.8 : 0.1,
                    answerable, answerable ? "confident" : "low_coverage");
        });

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "Spring Batch writes to a Db2 table"));
        Map<String, Object> structured = structured(result);

        assertThat(structured).containsEntry("multi_product_complete", false)
                .containsEntry("sub_questions_complete", false)
                .containsEntry("primary_answerable", true)
                .containsEntry("answerable", false)
                .containsEntry("sub_questions_covered", 1L)
                .containsEntry("sub_questions_with_hits", 1L)
                .containsEntry("answerability_status", "partial_evidence")
                .containsEntry("answerability_reason", "multi_product_partial");
        assertThat(strings(structured, "missing_sub_questions")).containsExactly("db2");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("Partial multi-product evidence");
    }

    @Test
    void primaryAnswerableWithoutSubHitsIsPartialAndNotAnswerable() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "Spring Batch writes to a Db2 table", "Spring Batch writes to a Db2 table",
                List.of(hitWithProduct(300L, 42L, 1, 2, SNIPPET, "spring-batch")),
                1, 1, false, 0, "hybrid", Instant.parse("2026-10-24T10:00:00Z"),
                1, 0.8, true, "confident"));
        when(searchService.search(any(), isNull(), eq(false), eq(false))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return new SearchResult(request.query(), request.query(), List.of(), 0, 0, false,
                    0, "hybrid", Instant.parse("2026-10-24T10:00:00Z"), 0, 0.1, false,
                    "low_coverage");
        });

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "Spring Batch writes to a Db2 table"));
        Map<String, Object> structured = structured(result);

        assertThat(structured).containsEntry("primary_answerable", true)
                .containsEntry("answerable", false)
                .containsEntry("multi_product_complete", false)
                .containsEntry("sub_questions_complete", false)
                .containsEntry("sub_questions_covered", 0L)
                .containsEntry("sub_questions_with_hits", 0L)
                .containsEntry("answerability_status", "partial_evidence")
                .containsEntry("answerability_reason", "multi_product_partial");
        assertThat(strings(structured, "missing_sub_questions"))
                .containsExactly("spring-batch", "db2");
    }

    @Test
    void unanswerablePrimaryWithoutAnySubHitsIsInsufficientEvidence() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "Spring Batch writes to a Db2 table", "Spring Batch writes to a Db2 table",
                List.of(), 0, 0, false, 0, "hybrid",
                Instant.parse("2026-10-24T10:00:00Z"), 0, 0.0, false, "no_match"));
        when(searchService.search(any(), isNull(), eq(false), eq(false))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return new SearchResult(request.query(), request.query(), List.of(), 0, 0, false,
                    0, "hybrid", Instant.parse("2026-10-24T10:00:00Z"), 0, 0.0, false,
                    "no_match");
        });

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "Spring Batch writes to a Db2 table")));

        assertThat(structured).containsEntry("primary_answerable", false)
                .containsEntry("answerable", false)
                .containsEntry("multi_product_complete", false)
                .containsEntry("sub_questions_complete", false)
                .containsEntry("sub_questions_covered", 0L)
                .containsEntry("sub_questions_with_hits", 0L)
                .containsEntry("answerability_status", "insufficient_evidence")
                .containsEntry("answerability_reason", "multi_product_insufficient");
    }

    @Test
    void explicitProductFilterDisablesMultiProductExpansion() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "Spring Batch writes to a Db2 table", "Spring Batch writes to a Db2 table",
                List.of(), 0, 0, false, 0, "hybrid",
                Instant.parse("2026-10-24T10:00:00Z"), 0, 0.0, false, "no_match"));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "Spring Batch writes to a Db2 table", "product", "spring-batch")));

        assertThat(structured).doesNotContainKey("multi_product")
                .doesNotContainKey("sub_questions");
        verify(searchService, never()).search(any(), isNull(), eq(false), eq(false));
    }

    @Test
    void searchExposesScopeStrategyAndPlannerHints() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "Why does SQLCODE -803 occur in Db2 12 for z/OS?", "Sqlcode -803...",
                List.of(hitWithProduct(201L, 42L, 42, 58, SNIPPET, "db2-zos")),
                1, 1, false, 0, "hybrid", Instant.parse("2026-10-24T10:00:00Z"), 1, 0.9,
                true, "confident", "v1", false, 0.9, "v1", null, "answerable", "db2-zos", "12",
                "named_product", "single_product_named"));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "Why does SQLCODE -803 occur in Db2 12 for z/OS?")));

        assertThat(structured).containsEntry("effective_product", "db2-zos")
                .containsEntry("effective_version", "12")
                .containsEntry("scope_strategy", "named_product")
                .containsEntry("scope_reason", "single_product_named");
        Map<String, Object> plan = asMap(structured.get("plan"));
        assertThat(plan).containsEntry("scope_strategy", "named_product")
                .containsEntry("db2_platform", "db2-zos");
        assertThat((List<String>) plan.get("platforms")).contains("z/os");
        assertThat((List<String>) plan.get("versions")).contains("12");
        assertThat((List<String>) plan.get("document_types")).contains("error_codes");
        assertThat((List<String>) plan.get("intents")).contains("troubleshoot");
    }

    @Test
    void malformedGetDocumentSelectorsAreRejectedInsteadOfIgnored() {
        McpSchema.CallToolResult badChunk = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", "chunk-101"));
        assertThat(badChunk.isError()).isTrue();
        assertThat(structured(badChunk)).containsEntry("code", "invalid_argument");

        McpSchema.CallToolResult badProfile = call("kb_get_document",
                Map.of("doc_id", 42, "profile", "weird"));
        assertThat(badProfile.isError()).isTrue();
        assertThat(structured(badProfile)).containsEntry("code", "invalid_argument");

        McpSchema.CallToolResult badTopK = call("kb_search",
                Map.of("query", "LOCK TABLE", "top_k", "many"));
        assertThat(badTopK.isError()).isTrue();
        assertThat(structured(badTopK)).containsEntry("code", "invalid_argument");
    }

    @Test
    void getDocumentSupportsStructuredOnlyFormat() {
        McpSchema.CallToolResult result = call("kb_get_document",
                Map.of("doc_id", 42, "chunk_id", 101, "format", "structured"));
        assertThat(result.isError()).isFalse();
        String text = ((McpSchema.TextContent) result.content().get(0)).text();
        assertThat(text).contains("Document 42 read").doesNotContain("LOCK TABLE text");
        assertThat(structured(result)).containsKeys("sections", "returned_chunks");
    }

    @Test
    void searchExposesTheDeterministicPlanAndCanDisableIt() {
        when(searchService.search(any())).thenReturn(
                emptyResult("How do I lock a table in Db2?"));

        Map<String, Object> planned = structured(call("kb_search",
                Map.of("query", "How do I lock a table in Db2?")));
        Map<String, Object> plan = asMap(planned.get("plan"));
        assertThat(plan).containsEntry("language", "en")
                .containsEntry("db2_platform", "db2-luw")
                .containsEntry("comparison", false);
        assertThat((List<String>) plan.get("products")).containsExactly("db2");
        assertThat((List<String>) plan.get("intents")).contains("howto");

        Map<String, Object> unplanned = structured(call("kb_search",
                Map.of("query", "How do I lock a table in Db2?", "planner", false)));
        assertThat(unplanned).doesNotContainKey("plan");
    }

    @Test
    void clustersGroupHitsAndMarkMetadataConflictsWithoutDeciding() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "SQLCODE -911", "SQLCODE -911",
                List.of(hitWithProduct(201L, 42L, 42, 58, SNIPPET, "db2-luw"),
                        hitWithProduct(202L, 43L, 7, 9, SNIPPET, "db2-zos")),
                2, 2, false, "keyword", Instant.parse("2026-10-24T10:00:00Z")));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "SQLCODE -911", "clusters", true)));

        List<?> clusters = (List<?>) structured.get("clusters");
        assertThat(clusters).hasSize(2);
        for (Object value : clusters) {
            Map<String, Object> cluster = asMap(value);
            assertThat(cluster).containsKeys("key", "doc_id", "chunk_ids", "also_in",
                    "best_citation", "support", "conflict");
            assertThat(asMap(cluster.get("conflict"))).containsEntry("type", "metadata");
        }
    }

    @Test
    void valueConflictsAreSurfacedWithoutClustersAndWarnInText() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "maximum length", "maximum length",
                List.of(hitWithProduct(301L, 42L, 1, 2,
                                "The maximum length is 255 bytes for a key.", "db2-luw"),
                        hitWithProduct(302L, 43L, 3, 4,
                                "The maximum length is 32767 bytes for a key.", "db2-luw")),
                2, 2, false, 0, "keyword", Instant.parse("2026-10-24T10:00:00Z"), 2, 0.9,
                true, "confident", "v1", false, 0.9, "v1", null, "answerable", "db2-luw",
                "11.5"));

        McpSchema.CallToolResult result = call("kb_search",
                Map.of("query", "maximum length"));
        Map<String, Object> structured = structured(result);

        assertThat(structured).doesNotContainKey("clusters")
                .containsEntry("evidence_conflict_count", 2L);
        List<?> conflicts = (List<?>) structured.get("evidence_conflicts");
        assertThat(conflicts).isNotEmpty();
        Map<String, Object> first = asMap(conflicts.get(0));
        assertThat(first).containsEntry("type", "value")
                .containsEntry("entity", "length")
                .containsEntry("resolved", false);
        assertThat(first).containsKeys("value", "other_values", "with", "context");
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("Evidence conflicts:")
                .contains("verify with kb_get_document");
    }

    @Test
    void clustersTrueKeepsClusterShapeAndAddsCompactConflicts() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "maximum length", "maximum length",
                List.of(hitWithProduct(301L, 42L, 1, 2,
                                "The maximum length is 255 bytes for a key.", "db2-luw"),
                        hitWithProduct(302L, 43L, 3, 4,
                                "The maximum length is 32767 bytes for a key.", "db2-luw")),
                2, 2, false, 0, "keyword", Instant.parse("2026-10-24T10:00:00Z"), 2, 0.9,
                true, "confident", "v1", false, 0.9, "v1", null, "answerable", "db2-luw",
                "11.5"));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "maximum length", "clusters", true)));

        assertThat((List<?>) structured.get("clusters")).hasSize(2);
        assertThat(structured).containsEntry("evidence_conflict_count", 2L)
                .containsKey("evidence_conflicts");
    }

    @Test
    void calibrationDegradedFlagIsExposedWhenPresent() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "LOCK TABLE", "LOCK TABLE", List.of(hit(101L, 42L, 42, 58, SNIPPET)),
                1, 1, false, 0, "keyword", Instant.parse("2026-10-24T10:00:00Z"), 1, 0.5,
                true, "confident", "term_coverage_v1", false, 0.5, "term_coverage_v1", null,
                "answerable", null, null, "unscoped", "no_product_named", true));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "LOCK TABLE")));

        assertThat(structured).containsEntry("answerability_calibration_degraded", true);
    }

    @Test
    void db2ZosResponseIsMarkedCodesOnly() {
        when(searchService.search(any())).thenReturn(new SearchResult(
                "SQLCODE -803", "SQLCODE -803",
                List.of(hitWithProduct(201L, 42L, 42, 58, SNIPPET, "db2-zos")),
                1, 1, false, 0, "hybrid", Instant.parse("2026-10-24T10:00:00Z"), 1, 0.9,
                true, "confident", "v1", false, 0.0, "v1", null, "answerable", "db2-zos", "12"));

        Map<String, Object> structured = structured(call("kb_search",
                Map.of("query", "SQLCODE -803", "product", "db2-zos")));

        assertThat(asMap(structured.get("coverage")))
                .containsEntry("scope", "codes_only");
    }

    @Test
    void answerToolIsOnlyRegisteredWithAnAvailableProvider() {
        io.github.dkruempe.kb.answer.AnswerService service =
                mock(io.github.dkruempe.kb.answer.AnswerService.class);
        when(service.available()).thenReturn(true);
        when(service.answer(any(), anyInt(), any())).thenReturn(
                new io.github.dkruempe.kb.answer.AnswerResult(true, false,
                        "Use LOCK TABLE [42:L42-L58].",
                        List.of("[42:L42-L58]"),
                        new io.github.dkruempe.kb.answer.AnswerVerifier.Verification(
                                true, 1.0, List.of(), List.of()),
                        "fake", "fake-model", 3,
                        List.of(new io.github.dkruempe.kb.answer.Evidence(
                                101, 42, "LOCK TABLE", "[42:L42-L58]", "LOCK TABLE text"))));
        KbToolCatalog withAnswer = new KbToolCatalog(searchService, documentService,
                statsService, sourceRepository, documentRepository, runtimeStatus,
                Optional.empty(), Optional.empty(), properties,
                new KbMetrics(new SimpleMeterRegistry()),
                new KbReadCache(statsService, runtimeStatus, mock(IndexStateRepository.class),
                        documentRepository, properties),
                Optional.of(service));

        List<McpServerFeatures.SyncToolSpecification> specs = withAnswer.toolSpecifications();
        assertThat(specs).extracting(spec -> spec.tool().name()).contains("kb_answer");
        McpServerFeatures.SyncToolSpecification answer = specs.stream()
                .filter(spec -> spec.tool().name().equals("kb_answer"))
                .findFirst().orElseThrow();

        McpSchema.CallToolResult result = answer.callHandler().apply(null,
                new McpSchema.CallToolRequest("kb_answer",
                        Map.of("question", "How do I lock a table?"), null));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("answerable", true)
                .containsEntry("insufficient", false)
                .containsEntry("provider", "fake");
        assertThat(asMap(structured.get("verification")))
                .containsEntry("passed", true)
                .containsEntry("citation_precision", 1.0);
        assertThat((List<?>) structured.get("evidence")).hasSize(1);
        assertThat(((McpSchema.TextContent) result.content().get(0)).text())
                .contains("Use LOCK TABLE").contains("[42:L42-L58]");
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

    private static DocumentSummary summary(long id, String title, String product, String lang,
            DocumentStatus status, long chunks, String source) {
        return new DocumentSummary(id, title, "https://example.test/" + id, product, "11.5",
                lang, status, chunks, source);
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
        return hitWithProduct(chunkId, docId, lineStart, lineEnd, snippet, "db2");
    }

    private static SearchHit hitWithProduct(long chunkId, long docId, int lineStart, int lineEnd,
            String snippet, String product) {
        Integer pageFrom = docId == 42L ? 412 : null;
        Integer pageTo = docId == 42L ? 415 : null;
        String chunkKind = docId == 42L ? "table" : null;
        Integer sectionOrdinal = docId == 42L ? 4 : null;
        return new SearchHit(chunkId, docId, "LOCK TABLE", "https://example.test/lock",
                product, "11.5", "IBM_DOCS", "IBM_INTERNAL", "en", "Db2 > SQL",
                0.5, snippet, lineStart, lineEnd, pageFrom, pageTo, null, null,
                chunkKind, sectionOrdinal);
    }

    private static DocumentService.DocumentRead documentRead() {
        return documentRead(false, null);
    }

    private static DocumentService.DocumentRead documentRead(boolean truncated, Integer nextSection) {
        DocumentService.DocumentDetail detail = documentDetail();
        SectionRecord section = detail.sections().get(0).section();
        List<ChunkRecord> chunks = detail.sections().get(0).chunks();
        int totalChunks = chunks.size();
        return new DocumentService.DocumentRead(detail.document(), detail.sections(),
                truncated, nextSection, 1, chunks.size(), totalChunks,
                truncated ? chunks.get(0) : null, List.of());
    }

    /** Chunk-mode read shaped like the neighbour window of one focus chunk. */
    private static DocumentService.DocumentRead focusedRead(long focusChunkId, boolean truncated,
            Long nextChunkId) {
        DocumentService.DocumentDetail detail = documentDetail();
        SectionRecord section = detail.sections().get(0).section();
        ChunkRecord focus = new ChunkRecord(focusChunkId, 42L, 7L, 1, "LOCK TABLE text", 3,
                "chunk-hash", ChunkKind.PROSE, 42, 58);
        return new DocumentService.DocumentRead(detail.document(),
                List.of(new DocumentService.SectionDetail(section, List.of(focus))),
                truncated, null, 1, 1, 3, focus, List.of(), nextChunkId);
    }

    /** Chunk-mode read with a focus chunk plus one earlier neighbour. */
    private static DocumentService.DocumentRead focusedReadWithNeighbours(boolean truncated,
            Long nextChunkId) {
        DocumentService.DocumentDetail detail = documentDetail();
        SectionRecord section = detail.sections().get(0).section();
        ChunkRecord before = new ChunkRecord(100L, 42L, 7L, 1, "LOCK TABLE text", 3,
                "chunk-hash", ChunkKind.PROSE, 42, 58);
        ChunkRecord focus = new ChunkRecord(101L, 42L, 7L, 2, "LOCK TABLE text", 4,
                "chunk-hash", ChunkKind.PROSE, 59, 70);
        return new DocumentService.DocumentRead(detail.document(),
                List.of(new DocumentService.SectionDetail(section, List.of(before, focus))),
                truncated, null, 1, 2, 3, focus, List.of(), nextChunkId);
    }

    /** Chunk-mode read with one focus chunk carrying an arbitrary body. */
    private static DocumentService.DocumentRead focusedReadWithText(String text) {
        DocumentService.DocumentDetail detail = documentDetail();
        SectionRecord section = detail.sections().get(0).section();
        ChunkRecord focus = new ChunkRecord(101L, 42L, 7L, 1, text, 3, "chunk-hash",
                ChunkKind.PROSE, 42, 58);
        return new DocumentService.DocumentRead(detail.document(),
                List.of(new DocumentService.SectionDetail(section, List.of(focus))),
                false, null, 1, 1, 1, focus, List.of(), null);
    }

    /** Section-mode read of a section row that has no chunks. */
    private static DocumentService.DocumentRead emptySectionRead() {
        DocumentService.DocumentDetail detail = documentDetail();
        SectionRecord empty = new SectionRecord(9L, 42L, null, 5, 1, "Page 1", null, null, null);
        return new DocumentService.DocumentRead(detail.document(),
                List.of(new DocumentService.SectionDetail(empty, List.of())),
                false, null, 6, 0, 6, null, List.of(), null);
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
