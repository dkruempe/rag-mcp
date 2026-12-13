package io.github.dkruempe.kb.mcp;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Base64;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.domain.SearchTimings;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.DocumentSummary;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.index.IdentifierExtractor;
import io.github.dkruempe.kb.search.Answerability;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.ProductScope;
import io.github.dkruempe.kb.search.SearchException;
import io.github.dkruempe.kb.search.SearchFilterOptions;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.search.KbReadCache;
import io.github.dkruempe.kb.search.ZeroHitDiagnosis;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import io.github.dkruempe.kb.util.UrlRedaction;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.server.McpAsyncServerExchange;
import io.modelcontextprotocol.server.McpStatelessServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;

/**
 * MCP tool surface. The server only returns evidence; the calling model writes
 * the answer. Every hit carries a chunk id and a [doc_id:Lx-Ly] citation; the
 * chunk id is the exact anchor across re-ingests, the line range is best effort.
 */
@Component
public class KbToolCatalog {

    private static final String CITE = "Cite every claim as [doc_id:Lx-Ly].";

    /** What the numeric {@code score} of a hit means; RRF and BM25 are not comparable. */
    private static final String SCORE_KIND_BM25 = "bm25";
    private static final String SCORE_KIND_RRF = "rrf";
    private static final String SCORE_KIND_VECTOR = "lucene_cosine";
    private static final String SCORE_KIND_PASSAGE_RERANK = "passage_rerank";

    /**
     * How {@code confidence} is computed. Exposed so clients do not read it as
     * correctness. Results built without a gate are treated as v1, the default.
     */
    private static String answerabilityMethod(SearchResult result) {
        String method = result == null ? null : result.answerabilityMethod();
        return method == null || SearchResult.UNSPECIFIED_METHOD.equals(method)
                ? Answerability.METHOD_V1
                : method;
    }

    /** Shown whenever the relevance gate cannot vouch for the hits. */
    private static final String NO_RELIABLE_MATCH = "No reliably matching passage in the local "
            + "knowledge base — verify the hits before citing them.";

    /** Machine-readable code for caller-side argument mistakes. */
    private static final String INVALID_ARGUMENT = "invalid_argument";

    /** Sentinel returned by {@link #parseLines(String)} for malformed input. */
    private static final Integer[] INVALID_LINES = new Integer[0];
    private static final java.util.regex.Pattern LINES = java.util.regex.Pattern.compile(
            "(?i)^\\s*L?(\\d{1,9})\\s*-\\s*L?(\\d{1,9})\\s*$");

    private final SearchService searchService;
    private final DocumentService documentService;
    private final StatsService statsService;
    private final SourceRepository sources;
    private final DocumentRepository documents;
    private final RuntimeStatusService runtimeStatus;
    private final Optional<AdminIngestService> adminIngest;
    private final Optional<AdminEvalTools> adminEval;
    private final KbProperties properties;
    private final KbMetrics metrics;
    private final KbReadCache readCache;

    public KbToolCatalog(SearchService searchService, DocumentService documentService,
            StatsService statsService, SourceRepository sources, DocumentRepository documents,
            RuntimeStatusService runtimeStatus, Optional<AdminIngestService> adminIngest,
            Optional<AdminEvalTools> adminEval, KbProperties properties, KbMetrics metrics,
            KbReadCache readCache) {
        this.searchService = searchService;
        this.documentService = documentService;
        this.statsService = statsService;
        this.sources = sources;
        this.documents = documents;
        this.runtimeStatus = runtimeStatus;
        this.adminIngest = adminIngest;
        this.adminEval = adminEval;
        this.properties = properties;
        this.metrics = metrics;
        this.readCache = readCache;
    }

    /**
     * The ingest pair is gated by both switches: {@code kb.admin.enabled} for
     * the admin subsystem and {@code kb.admin.ingest-enabled} for remote
     * ingestion. Read-only tools are independent of both. The admin-eval
     * surface is appended separately; {@link AdminEvalTools} gates its own
     * read and write flags.
     */
    private boolean ingestToolsEnabled() {
        return properties.getAdmin().isEnabled() && properties.getAdmin().isIngestEnabled();
    }

    public List<McpServerFeatures.SyncToolSpecification> toolSpecifications() {
        List<McpServerFeatures.SyncToolSpecification> tools = new ArrayList<>(
                List.of(searchTool(), getDocumentTool(), listDocumentsTool(), listSourcesTool(),
                        statsTool(), healthTool()));
        if (ingestToolsEnabled()) {
            adminIngest.filter(AdminIngestService::isEnabled)
                    .map(this::ingestTool)
                    .ifPresent(tools::add);
            adminIngest.filter(AdminIngestService::isEnabled)
                    .map(this::ingestStatusTool)
                    .ifPresent(tools::add);
        }
        // AdminEvalTools gates its own read/write surface; admin-eval tools are
        // appended regardless and return an empty list when their flags are off.
        adminEval.map(AdminEvalTools::toolSpecifications).orElse(List.of())
                .forEach(tools::add);
        return tools.stream().map(this::timed).toList();
    }

    /**
     * Wraps every tool handler with a handler timer and, for {@code kb_search},
     * adds {@code mcp_tool_ms} to the structured result. The SDK calls the
     * wrapper on its boundedElastic thread; the timer therefore captures
     * handler, provenance and result building but not transport/JSON.
     */
    /**
     * Stateless HTTP variant of the same tool surface. The HTTP transport cannot
     * provide a session-scoped exchange, but the read-only tools only need the
     * transport context (remote address); the stateful handlers are reused with
     * a synthetic exchange so there is one source of truth for tool metadata.
     */
    public List<McpStatelessServerFeatures.SyncToolSpecification> statelessToolSpecifications() {
        List<McpStatelessServerFeatures.SyncToolSpecification> result = new ArrayList<>();
        for (McpServerFeatures.SyncToolSpecification spec : toolSpecifications()) {
            result.add(McpStatelessServerFeatures.SyncToolSpecification.builder()
                    .tool(spec.tool())
                    .callHandler((context, request) -> spec.callHandler().apply(
                            syntheticExchange(context), request))
                    .build());
        }
        return List.copyOf(result);
    }

    private static McpSyncServerExchange syntheticExchange(McpTransportContext context) {
        return new McpSyncServerExchange(new McpAsyncServerExchange(
                "stateless", null, null, null, context));
    }

    private McpServerFeatures.SyncToolSpecification timed(
            McpServerFeatures.SyncToolSpecification spec) {
        String toolName = spec.tool().name();
        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(spec.tool())
                .callHandler((exchange, request) -> {
                    long start = System.nanoTime();
                    String outcome = "ok";
                    try {
                        McpSchema.CallToolResult result = spec.callHandler().apply(exchange, request);
                        outcome = Boolean.TRUE.equals(result.isError()) ? "error" : "ok";
                        long millis = (System.nanoTime() - start) / 1_000_000;
                        return "kb_search".equals(toolName)
                                ? withToolTiming(result, millis)
                                : result;
                    } catch (RuntimeException | Error e) {
                        outcome = "exception";
                        throw e;
                    } finally {
                        if (metrics != null) {
                            metrics.mcpTool(toolName, outcome, System.nanoTime() - start);
                        }
                    }
                })
                .build();
    }

    private static McpSchema.CallToolResult withToolTiming(McpSchema.CallToolResult result,
            long millis) {
        if (!(result.structuredContent() instanceof Map<?, ?> raw)) {
            return result;
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        raw.forEach((key, value) -> copy.put(String.valueOf(key), value));
        copy.put("mcp_tool_ms", millis);
        return McpSchema.CallToolResult.builder()
                .content(result.content())
                .structuredContent(copy)
                .isError(result.isError())
                .meta(result.meta())
                .build();
    }

    /**
     * Server instructions sent on initialize; both the HTTP and the stdio
     * transport use this text so the evidence rules cannot drift apart.
     */
    public static String instructions() {
        return """
                Local knowledge base for technical documentation and internal handbooks.
                This server exposes the knowledge base, not the repository; use git for repository state.
                Queries MUST be written in English: the corpus is English-only. A non-English
                query is a best-effort glossary fallback, not a supported path.
                Call kb_search before answering a technical question. If total_matches exceeds
                returned, page with offset=next_offset rather than rewording the query.
                Verify and expand the best hit with kb_get_document using chunk_id for exact
                resolution; a lines range is best effort and reports line_range_alignment/
                unaligned_range if it does not match a chunk exactly. Honor truncated /
                next_section_ordinal rather than assuming you saw the whole document.
                Do not claim duplicates, parser errors or chunk content from search snippets; call kb_get_document first.
                Base every answer on the returned evidence and cite it as [doc_id:Lx-Ly].
                Do not invent identifiers, commands or configuration keys.
                """;
    }

    private McpServerFeatures.SyncToolSpecification searchTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("query", property("string",
                "English question or technical identifier. Required; other languages are not "
                        + "supported (best-effort glossary fallback only)."));
        properties.put("top_k", property("integer", "Maximum number of hits (1-20).", 1, 20, 8));
        properties.put("mode", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "auto (keyword for identifier queries, hybrid otherwise), "
                        + "keyword (BM25), hybrid (BM25+vector RRF), vector, or deep "
                        + "(hybrid + passage rerank for this request; slower, highest "
                        + "answer support). Falls back to keyword when no embedding "
                        + "model is installed; deep falls back to hybrid without the "
                        + "rerank model.",
                "enum", List.of("keyword", "hybrid", "vector", "auto", "deep"),
                "default", "auto")));
        properties.put("product", property("string",
                "Optional product filter, e.g. db2 (both Db2 platforms), db2-luw, db2-zos, "
                        + "cics, spring-boot."));
        properties.put("lang", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "Document language filter. Only en is indexed; the corpus is "
                        + "English-only.",
                "enum", List.of("en"))));
        properties.put("license_tag", property("string",
                "Optional license filter, e.g. APACHE2, IBM_INTERNAL, COMPANY_INTERNAL."));
        properties.put("version", property("string",
                "Optional product documentation version filter, e.g. 6.0. Exact match on the "
                        + "hit's version field."));
        properties.put("offset", property("integer",
                "Skip this many ranked hits to page through a large result set. Pass "
                        + "next_offset from a previous response (0-180).", 0, 180, 0));
        properties.put("include_highlights", booleanProperty(
                "Include character-level highlight_spans per hit. Disable to reduce payload.", true));
        properties.put("max_snippet_tokens", property("integer", "Snippet budget per hit.", 40, 1000, 300));
        properties.put("expand", booleanProperty(
                "Expand the query with the German→English glossary and product-scoped canonical "
                        + "terms. Disable for literal matching of an exact phrase.", true));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_search", schema(properties, List.of("query")))
                .title("Search the local knowledge base")
                .description("""
                        Search the local technical knowledge base (handbooks, manuals, internal docs).
                        Returns ranked evidence passages with line ranges. %s
                        REQUIRED: the query must be in English. The corpus is English-only and
                        there are no translated documents; a German question is expanded through a
                        best-effort glossary and ranks measurably worse (MRR 0.68 vs 0.86). Translate
                        the question before calling this tool, not after a bad result.
                        Set product when the question names a product (db2, cics, cobol, zos,
                        spring-boot, spring-batch, home-assistant): scoped search is markedly more precise. mode=auto
                        (the default) uses keyword for exact identifiers, error codes and command
                        names and hybrid for natural-language questions. Lookup-shaped table
                        questions ("What is X?", "Which value ...?") stay hybrid so the structural
                        table branch can run.
                        Check answerable before trusting hits: when it is false, verify the passages
                        before citing them — usually the query needs the English technical term or a
                        product filter. `confidence` is the reported evidence confidence
                        (`evidence_confidence`, same value); `coverage_v1` is the older unweighted
                        term coverage, so the two can disagree. `confidence_basis` is
                        `idf_coverage` under the strict rule (rare query terms weigh more) and
                        `term_coverage_v1` otherwise. A low confidence with answerable=true is allowed:
                        the decision stays on the answerability gate, not on this number. Start with one focused
                        query; only call this tool again with a refined query if the first result set
                        is insufficient. total_matches counts hits reachable within a fixed candidate
                        pool after the per-document cap; it is independent of top_k and offset, and a
                        product filter can raise it because the per-document cap differs. When
                        total_matches exceeds returned, page with offset=next_offset rather than
                        rephrasing. Use kb_get_document with chunk_id to read the exact passage behind
                        a citation.

                        Snippets are verbatim excerpts, not the chunk. Do not judge parser quality,
                        duplication or full chunk content from a snippet; call kb_get_document with
                        the chunk id first. Each hit states chunk_kind (prose, code, table or list)
                        and section_ordinal (two hits in one section are siblings, not duplicates);
                        section_ordinal is null for chunks without a section. Score fields:
                        `score` is the final value after heading/identifier/table boosts,
                        `score_raw` is the fusion value (RRF or BM25/cosine depending on
                        `score_kind`), and `score_boost = score / score_raw`. `score` is only
                        comparable within one `score_kind`; RRF values are ~1/(60+rank),
                        typically 0.02-0.1. When `score_kind=passage_rerank`, `score` is the
                        cross-encoder sigmoid and `score_raw`/`score_boost` are omitted.
                        """.formatted(CITE))
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(false)
                        .openWorldHint(false)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = arguments(request);
                    String query = stringArg(args, "query");
                    if (query == null || query.isBlank()) {
                        return error(INVALID_ARGUMENT, "query is required");
                    }
                    String requestedLang = blankToNull(stringArg(args, "lang"));
                    if (requestedLang != null && !"en".equalsIgnoreCase(requestedLang)) {
                        return unsupportedLanguage(requestedLang);
                    }
                    SearchRequest searchRequest = new SearchRequest(
                            query,
                            intArg(args, "top_k", 8),
                            stringArgOrDefault(args, "mode", SearchService.MODE_AUTO),
                            stringArg(args, "product"),
                            requestedLang,
                            stringArg(args, "license_tag"),
                            intArg(args, "max_snippet_tokens", 300),
                            intArg(args, "offset", 0),
                            stringArg(args, "version"),
                            booleanArg(args, "expand", true));
                    boolean includeHighlights = booleanArg(args, "include_highlights", true);
                    SearchResult result;
                    try {
                        result = searchService.search(searchRequest);
                    } catch (SearchException e) {
                        return error(e.code(), e.getMessage());
                    }
                    boolean queryTruncated = query.length() > SearchRequest.MAX_QUERY_LENGTH;
                    Map<String, Object> structured = searchStructured(result, searchRequest,
                            searchRequest.query(), includeHighlights, queryTruncated);
                    String zeroHitReason = null;
                    List<String> suggestions = List.of();
                    if (result.hits().isEmpty()) {
                        ZeroHitDiagnosis diagnosis = emptyPageDiagnosis(result, searchRequest);
                        zeroHitReason = diagnosis.reason();
                        List<String> merged = new ArrayList<>(diagnosis.suggestions());
                        if (hasLangFilter(searchRequest)
                                && !ZeroHitDiagnosis.OFFSET_EXHAUSTED.equals(zeroHitReason)) {
                            merged.add(ZeroHitDiagnosis.LANG_FILTER_HINT);
                        }
                        suggestions = List.copyOf(merged);
                        structured.put("zero_hit_reason", zeroHitReason);
                        structured.put("suggestions", suggestions);
                    } else if (!result.answerable()) {
                        suggestions = ZeroHitDiagnosis.suggestionsFor(searchRequest,
                                result.answerabilityReason(), result.hits());
                        structured.put("suggestions", suggestions);
                    }
                    boolean platformAmbiguous = platformAmbiguous(searchRequest, result);
                    if (platformAmbiguous) {
                        List<String> merged = new ArrayList<>(suggestions);
                        merged.add(ProductScope.PLATFORM_AMBIGUITY_SUGGESTION);
                        suggestions = List.copyOf(merged);
                        structured.put("suggestions", suggestions);
                    }
                    return success(searchText(result, zeroHitReason, suggestions, platformAmbiguous),
                            structured);
                })
                .build();
    }

    /**
     * Explains an empty page without blaming the wrong cause. The offset case
     * must never produce filter-removal advice: the query has hits, the caller
     * simply asked for a page beyond them.
     */
    private ZeroHitDiagnosis emptyPageDiagnosis(SearchResult result, SearchRequest request) {
        if (isUnknownProduct(request.product())) {
            return ZeroHitDiagnosis.unknownProduct(request.product(), knownProducts());
        }
        if (Answerability.REASON_OFFSET_EXHAUSTED.equals(result.answerabilityReason())) {
            return new ZeroHitDiagnosis(ZeroHitDiagnosis.OFFSET_EXHAUSTED,
                    ZeroHitDiagnosis.offsetExhaustedSuggestions());
        }
        if (hasVersionFilter(request)) {
            ZeroHitDiagnosis versionDiagnosis = versionDiagnosis(request);
            if (versionDiagnosis != null) {
                return versionDiagnosis;
            }
        }
        return ZeroHitDiagnosis.diagnose(documents.count(), request);
    }

    /**
     * A version filter is a dead end only when the corpus carries no such
     * version for the product; then the indexed versions are the actionable
     * next step. Returns null when the version exists (the empty page has
     * another cause) or when the lookup cannot answer.
     */
    private ZeroHitDiagnosis versionDiagnosis(SearchRequest request) {
        String product = ProductScope.normalize(request.product());
        if (product == null) {
            return null;
        }
        List<String> indexed = indexedVersions(product);
        if (indexed == null) {
            return null;
        }
        String requested = request.version().strip();
        boolean known = indexed.stream()
                .anyMatch(version -> version.equalsIgnoreCase(requested));
        return known ? null : ZeroHitDiagnosis.unknownVersion(requested, product, indexed);
    }

    /**
     * Versions of the requested product; the {@code db2} alias covers both
     * platforms. Null means the lookup failed, so the caller keeps the generic
     * diagnosis rather than claiming the version is unknown.
     */
    private List<String> indexedVersions(String product) {
        try {
            List<String> versions = new ArrayList<>();
            for (String value : ProductScope.filterValues(product)) {
                versions.addAll(documents.findVersionsByProduct(value));
            }
            return versions.stream().distinct().sorted(String.CASE_INSENSITIVE_ORDER).toList();
        } catch (RuntimeException e) {
            return null; // NOPMD - null means "lookup failed" for the caller
        }
    }

    private static boolean hasVersionFilter(SearchRequest request) {
        return request.version() != null && !request.version().isBlank();
    }

    /**
     * Product values the corpus defines. Reuses the search-filter snapshot so
     * the hint cannot drift from the dropdown values.
     */
    private static List<String> knownProducts() {
        return SearchFilterOptions.defaults().products().stream()
                .map(SearchFilterOptions.FilterOption::value)
                .toList();
    }

    private static boolean isUnknownProduct(String product) {
        if (product == null || product.isBlank()) {
            return false;
        }
        String normalized = product.strip().toLowerCase(Locale.ROOT);
        if (ProductScope.isDb2Alias(normalized)) {
            // The compatibility alias stays valid even though the dropdown
            // lists the two concrete platforms.
            return false;
        }
        return knownProducts().stream()
                .map(value -> value.toLowerCase(Locale.ROOT))
                .noneMatch(normalized::equals);
    }

    private static boolean hasLangFilter(SearchRequest request) {
        return request.lang() != null && !request.lang().isBlank();
    }

    private McpServerFeatures.SyncToolSpecification getDocumentTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("doc_id", property("integer", "Document id from a kb_search hit."));
        properties.put("chunk_id", property("integer",
                "Chunk id from a kb_search hit (the hit id). Returns exactly that cited passage "
                        + "plus optional neighbours; use this to resolve [doc_id:Lx-Ly]. Pass "
                        + "next_chunk_id from a truncated response to continue reading."));
        properties.put("lines", property("string",
                "Line range from a citation (\"L10889-L10896\" or \"10889-10896\"). Best effort: "
                        + "resolves the chunk with the greatest overlap and reports "
                        + "line_range_alignment/unaligned_range plus the resolved citation. "
                        + "A range outside the document's indexed lines, or one that intersects "
                        + "no chunk, returns lines_out_of_range; there is no fallback to the "
                        + "document start. Prefer chunk_id for exact resolution."));
        properties.put("section_ordinal", property("integer",
                "Optional 0-based section ordinal (0..total_sections-1). Out-of-range values "
                        + "return an unknown_section error. Sections without chunks are reported "
                        + "with empty=true; the default read skips them."));
        properties.put("include_neighbors", property("boolean",
                "With chunk_id/lines: also return up to two chunks before and two after the "
                        + "focus chunk in ordinal order, interleaved, while the token budget "
                        + "allows. Defaults to true for chunk/lines reads and to false for section "
                        + "reads; pass false to get the bare cited chunk. Neighbours keep their own "
                        + "section headings. When the budget truncates the window, next_chunk_id "
                        + "names the first omitted chunk after the focus (or the first omitted "
                        + "chunk when none follows)."));
        properties.put("max_tokens", property("integer",
                "Soft text budget (approximate tokens, chars/4; minimum 100). The focus chunk "
                        + "is always returned complete even when it alone exceeds the budget; "
                        + "neighbours are added only while the budget allows. Set hard_budget=true "
                        + "to cut the returned text instead.", 100, 20000, 2000));
        properties.put("hard_budget", booleanProperty(
                "Cut the returned text at max_tokens * 4 characters and set truncated=true when "
                        + "it had to cut. The focus chunk is no longer guaranteed complete, so "
                        + "citations may be partial; re-read with hard_budget=false for the full "
                        + "chunk. Defaults to false (soft budget).", false));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_get_document", schema(properties, List.of("doc_id")))
                .title("Read a knowledge base document")
                .description("""
                        Return stored document text with section headings, chunk ids and line ranges.
                        A chunk read returns the COMPLETE stored text of that chunk; it is the basis
                        for any judgment about parser quality, duplication or chunk content. Search
                        snippets are only excerpts and must not be used for those claims. %s
                        Pass chunk_id from a kb_search hit for an exact passage. Lines are best
                        effort: if the range does not match a chunk exactly, the response reports
                        line_range_alignment=overlap, unaligned_range=true and a resolved citation.
                        Both selectors work even when the passage sits far beyond the token budget.
                        Pass exactly one selector: chunk_id, lines or section_ordinal. Two selectors
                        together return an ambiguous_selector error rather than resolving silently by
                        precedence. A lines range that lies outside the document's indexed lines, or
                        that intersects no chunk, returns lines_out_of_range with the valid range;
                        there is no fallback to the document start.
                        max_tokens is a SOFT budget: the focus chunk is always returned complete,
                        even when it alone exceeds the budget, and neighbours are added only while
                        the budget allows. Set hard_budget=true to cut the returned text at
                        max_tokens * 4 characters; the response then reports truncated=true
                        (only when it actually cut) and citations may be partial.
                        Chunk reads include the cited chunk plus up to two neighbours before and
                        two after by default (include_neighbors=false returns the bare chunk); the
                        focus chunk is always returned, neighbours only while the token budget
                        allows. Each neighbour is reported under its own section heading.
                        The response always states whether the text was truncated. Section reads name
                        the next section (next_section_ordinal); chunk reads name the next chunk
                        (next_chunk_id) when the budget cut the window — continue with
                        kb_get_document(chunk_id=<next_chunk_id>) rather than assuming the document
                        ended. An unknown section_ordinal returns an unknown_section error
                        with the valid range; a section without chunks is marked empty.
                        """.formatted(CITE))
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(true)
                        .openWorldHint(false)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = arguments(request);
                    Long docId = longArg(args, "doc_id");
                    if (docId == null) {
                        return error("doc_id is required");
                    }
                    Integer sectionOrdinal = intArgOrNull(args, "section_ordinal");
                    Long chunkId = longArg(args, "chunk_id");
                    Integer[] lines = parseLines(stringArg(args, "lines"));
                    if (lines == INVALID_LINES) {
                        return error("lines must look like \"L10889-L10896\" or \"10889-10896\"");
                    }
                    List<String> selectors = new ArrayList<>();
                    if (chunkId != null) {
                        selectors.add("chunk_id");
                    }
                    if (lines != null) {
                        selectors.add("lines");
                    }
                    if (sectionOrdinal != null) {
                        selectors.add("section_ordinal");
                    }
                    if (selectors.size() > 1) {
                        Map<String, Object> details = new LinkedHashMap<>();
                        details.put("provided_selectors", List.copyOf(selectors));
                        details.put("expected", "exactly one of chunk_id, lines or section_ordinal");
                        return error("ambiguous_selector",
                                "Ambiguous selector: pass exactly one of chunk_id, lines or "
                                        + "section_ordinal (got " + String.join(", ", selectors)
                                        + ").",
                                details);
                    }
                    int maxTokens = intArg(args, "max_tokens", 2000);
                    boolean hardBudget = booleanArg(args, "hard_budget", false);
                    boolean chunkFocus = chunkId != null || lines != null;
                    boolean neighborsByDefault = chunkFocus
                            && !args.containsKey("include_neighbors");
                    boolean includeNeighbors = booleanArg(args, "include_neighbors", chunkFocus);
                    Optional<DocumentService.DocumentRead> detail;
                    try {
                        detail = documentService.readForTool(
                                docId, sectionOrdinal, chunkId,
                                lines == null ? null : lines[0],
                                lines == null ? null : lines[1],
                                maxTokens, includeNeighbors);
                    } catch (DocumentService.UnknownDocumentException e) {
                        return unknownDocumentError(e);
                    } catch (DocumentService.UnknownChunkException e) {
                        return unknownChunkError(e);
                    } catch (DocumentService.LinesOutOfRangeException e) {
                        return linesOutOfRangeError(e);
                    } catch (DocumentService.UnknownSectionException e) {
                        return unknownSectionError(e);
                    }
                    if (detail.isEmpty()) {
                        return unknownDocumentError(
                                new DocumentService.UnknownDocumentException(docId));
                    }
                    String text = documentText(detail.get(), neighborsByDefault);
                    Map<String, Object> structured = documentStructured(detail.get());
                    String alignmentNote = lineRangeAlignment(structured, detail.get(), lines);
                    if (alignmentNote != null) {
                        text = text + "\n" + alignmentNote + "\n";
                    }
                    putIndexProvenance(structured, "kb_get_document");
                    if (hardBudget) {
                        // Clamp to the schema range before multiplying, then cut
                        // both payloads: a budget that only bounds textContent
                        // would still ship the full chunk bodies in structuredContent.
                        long limit = (long) Math.max(100, Math.min(20_000, maxTokens)) * 4L;
                        boolean cut = text.length() > limit;
                        if (cut) {
                            int end = (int) limit;
                            if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) {
                                end--;
                            }
                            text = text.substring(0, end);
                        }
                        stripChunkText(structured);
                        structured.put("hard_budget", true);
                        structured.put("truncated", detail.get().truncated() || cut);
                        if (cut) {
                            String note = "NOTE: hard_budget=true cut the text at max_tokens * 4 "
                                    + "characters (" + limit + "); citations may be partial.";
                            text = text + "\n" + note + "\n";
                            structured.put("hard_budget_note", note);
                        }
                    }
                    return success(text, structured);
                })
                .build();
    }

    /**
     * Read-only corpus browsing: document metadata only, never text. Callers
     * use {@code doc_id} with {@link #getDocumentTool()} to read a document.
     */
    private McpServerFeatures.SyncToolSpecification listDocumentsTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("source", property("string",
                "Optional source name from kb_list_sources, e.g. ibm-db2."));
        properties.put("product", property("string",
                "Optional product filter; db2 covers db2-luw and db2-zos."));
        properties.put("lang", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "Document language. Only en is indexed; the corpus is "
                        + "English-only.",
                "enum", List.of("en"))));
        properties.put("status", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "Document status filter; ALL lists every status.",
                "enum", List.of("ACTIVE", "PENDING", "FAILED", "DISABLED", "DELETED", "ALL"),
                "default", "ACTIVE")));
        properties.put("limit", property("integer", "Maximum documents per page (1-50).",
                1, 50, 20));
        properties.put("offset", property("integer",
                "Skip this many documents; pass next_offset from a previous response (0-5000).",
                0, 5000, 0));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_list_documents",
                schema(properties, List.of()))
                .title("Browse knowledge base documents")
                .description("""
                        List document metadata without a query, ordered by title. Filters: source
                        name, product (db2 covers both platforms), language and status (default
                        ACTIVE). Returns no text or snippets; use doc_id with kb_get_document to
                        read a document. Page with offset=next_offset while truncated is true.
                        """)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(true)
                        .openWorldHint(false)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = arguments(request);
                    int limit = intArg(args, "limit", 20);
                    if (limit < 1 || limit > 50) {
                        return error("limit must be between 1 and 50");
                    }
                    int offset = intArg(args, "offset", 0);
                    if (offset < 0 || offset > 5000) {
                        return error("offset must be between 0 and 5000");
                    }
                    String statusArg = stringArgOrDefault(args, "status", "ACTIVE").strip();
                    DocumentStatus status;
                    if ("ALL".equalsIgnoreCase(statusArg)) {
                        status = null;
                    } else {
                        try {
                            status = DocumentStatus.valueOf(statusArg.toUpperCase(Locale.ROOT));
                        } catch (IllegalArgumentException e) {
                            return error("status must be ACTIVE, PENDING, FAILED, DISABLED, "
                                    + "DELETED or ALL");
                        }
                    }
                    String source = blankToNull(stringArg(args, "source"));
                    String lang = blankToNull(stringArg(args, "lang"));
                    if (lang != null && !"en".equalsIgnoreCase(lang)) {
                        return unsupportedLanguage(lang);
                    }
                    List<String> products = ProductScope.filterValues(stringArg(args, "product"));

                    long total = documents.countSummaries(source, products, lang, status);
                    List<DocumentSummary> selected = documents.findSummaries(source, products,
                            lang, status, limit, offset);
                    long next = (long) offset + selected.size();
                    // Keep the returned cursor inside the documented offset range.
                    Integer nextOffset = next < total && next <= 5000 ? (int) next : null;

                    StringBuilder text = new StringBuilder()
                            .append(selected.size())
                            .append(" documents\n");
                    for (DocumentSummary document : selected) {
                        text.append(summaryLine(document)).append("\n");
                    }
                    if (nextOffset != null) {
                        text.append("Next offset: ").append(nextOffset).append("\n");
                    }
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("total_matches", total);
                    structured.put("returned", selected.size());
                    structured.put("offset", offset);
                    structured.put("next_offset", nextOffset);
                    structured.put("truncated", nextOffset != null);
                    structured.put("documents", selected.stream()
                            .map(KbToolCatalog::documentSummaryMap).toList());
                    return success(text.toString(), structured);
                })
                .build();
    }

    /** One metadata line per document; carries no document text. */
    private static String summaryLine(DocumentSummary document) {
        StringBuilder line = new StringBuilder("- [").append(document.id()).append("] ")
                .append(document.title()).append(" (");
        List<String> details = new ArrayList<>();
        if (document.product() != null && !document.product().isBlank()) {
            String product = document.product();
            if (document.productVersion() != null && !document.productVersion().isBlank()) {
                product += " " + document.productVersion();
            }
            details.add(product);
        }
        details.add(document.lang());
        details.add(document.status().name());
        details.add(document.chunks() + " chunks");
        details.add(document.source());
        line.append(String.join(", ", details)).append(")");
        return line.toString();
    }

    private static Map<String, Object> documentSummaryMap(DocumentSummary document) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("doc_id", document.id());
        map.put("title", document.title());
        map.put("uri", document.uri());
        map.put("product", document.product());
        map.put("version", document.productVersion());
        map.put("lang", document.lang());
        map.put("status", document.status().name());
        map.put("chunks", document.chunks());
        map.put("source", document.source());
        return map;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    /**
     * Structured error for a document id that does not exist. Kept distinct from
     * {@code unknown_chunk} so a caller can tell a bad doc_id from a stale chunk
     * id.
     */
    private static McpSchema.CallToolResult unknownDocumentError(
            DocumentService.UnknownDocumentException error) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("doc_id", error.docId());
        return error("unknown_document", error.getMessage(), details);
    }

    /**
     * Structured error for a chunk id that is missing or belongs to another
     * document. The doc_id exists, so retrying with a chunk id from that document
     * (or with lines) is the actionable next step.
     */
    private static McpSchema.CallToolResult unknownChunkError(
            DocumentService.UnknownChunkException error) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("doc_id", error.docId());
        details.put("chunk_id", error.chunkId());
        return error("unknown_chunk", error.getMessage(), details);
    }

    /**
     * Structured error for a line range that matches no chunk. Naming the valid
     * range lets a client retry without parsing prose; never falling back to the
     * document start keeps the citation trustworthy.
     */
    private static McpSchema.CallToolResult linesOutOfRangeError(
            DocumentService.LinesOutOfRangeException error) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("doc_id", error.docId());
        details.put("requested_lines", Map.of(
                "start", error.requestedStart(), "end", error.requestedEnd()));
        details.put("max_line", error.maxLine());
        details.put("valid_line_range", error.maxLine() == 0 ? null
                : Map.of("min", error.minLine(), "max", error.maxLine()));
        return error("lines_out_of_range", error.getMessage(), details);
    }

    /**
     * Structured error for an out-of-range section ordinal: clients can branch on
     * {@code error} and retry inside {@code valid_section_range} rather than parsing
     * prose or trusting an empty section list.
     */
    private static McpSchema.CallToolResult unknownSectionError(
            DocumentService.UnknownSectionException error) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("doc_id", error.docId());
        details.put("requested_section_ordinal", error.requestedOrdinal());
        details.put("total_sections", error.totalSections());
        details.put("valid_section_range", error.totalSections() == 0 ? null
                : Map.of("min", 0, "max", error.totalSections() - 1));
        return error("unknown_section", error.getMessage(), details);
    }

    private McpServerFeatures.SyncToolSpecification listSourcesTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("limit", property("integer", "Maximum number of sources.", 1, 200, 50));
        properties.put("cursor", property("string",
                "Opaque cursor from a previous kb_list_sources response (next_cursor)."));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_list_sources", schema(properties, List.of()))
                .title("List knowledge base sources")
                .description("""
                        List configured sources, their product scope, document counts and chunk
                        counts. Each source also reports the distinct product versions of its
                        active documents (sorted), so version drift is visible without a query.
                        Results are ordered by source name and id. Pass next_cursor as cursor to
                        fetch the next page; next_cursor is null on the last page.
                        """)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(true)
                        .openWorldHint(false)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = arguments(request);
                    int limit = intArg(args, "limit", 50);
                    if (limit < 1 || limit > 200) {
                        return error("limit must be between 1 and 200");
                    }
                    int offset = 0;
                    String cursor = stringArg(args, "cursor");
                    if (cursor != null && !cursor.isBlank()) {
                        try {
                            offset = decodeCursor(cursor);
                        } catch (IllegalArgumentException e) {
                            return error("Invalid cursor");
                        }
                    }
                    Map<Long, Long> chunksBySource = documents.countChunksBySource();
                    List<SourceSummary> all = documents.attachVersions(sources.findAllSummaries()).stream()
                            .sorted(Comparator.comparing(SourceSummary::name, String.CASE_INSENSITIVE_ORDER)
                                    .thenComparingLong(SourceSummary::id))
                            .toList();
                    int from = Math.min(offset, all.size());
                    int to = Math.min(from + limit, all.size());
                    List<SourceSummary> selected = all.subList(from, to);
                    String nextCursor = to < all.size() ? encodeCursor(to) : null;
                    StringBuilder text = new StringBuilder("Sources: ").append(selected.size())
                            .append(" of ").append(all.size()).append("\n");
                    for (SourceSummary source : selected) {
                        text.append("- ").append(source.name())
                                .append(" (").append(source.kind()).append(", ")
                                .append(source.documentCount()).append(" docs, ")
                                .append(chunksBySource.getOrDefault(source.id(), 0L))
                                .append(" chunks, ")
                                .append(source.licenseTag());
                        if (!source.versions().isEmpty()) {
                            text.append(", versions: ")
                                    .append(String.join(", ", source.versions()));
                        }
                        text.append(")\n");
                    }
                    if (nextCursor != null) {
                        text.append("Next cursor: ").append(nextCursor).append("\n");
                    }
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("sources", selected.stream()
                            .map(source -> sourceMap(source, chunksBySource)).toList());
                    structured.put("returned", selected.size());
                    structured.put("total", all.size());
                    structured.put("next_cursor", nextCursor);
                    return success(text.toString(), structured);
                })
                .build();
    }

    private McpServerFeatures.SyncToolSpecification statsTool() {
        McpSchema.Tool tool = McpSchema.Tool.builder("kb_stats", schema(new LinkedHashMap<>(), List.of()))
                .title("Knowledge base statistics")
                .description("""
                        Return the single aggregate view of the knowledge base: documents, active
                        chunks, indexed chunks, embedding vectors and coverage, failed documents,
                        unresolved skipped items, query-log entries with zero-hit/answerable rates and
                        p50/p95 latency (overall and per product), and one row per source
                        (documents, chunks, versions). Read-only; no query.
                        """)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(false)
                        .openWorldHint(false)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    KbReadCache.CachedStats cached = readCache.stats();
                    StatsService.KbStats stats = cached.stats();
                    QueryLogRepository.AnswerabilityFillRate fillRate = cached.fillRate();
                    StatsService.OnlineMetrics online = stats.onlineMetrics();
                    StatsService.StageMetrics stages = online.stages();
                    Map<Long, Long> chunksBySource = cached.chunksBySource();
                    Map<String, Long> chunksByKind = kindNames(cached.chunksByKind());
                    StringBuilder text = new StringBuilder("""
                            Documents: %d
                            Chunks in Derby: %d
                            Chunks in Lucene: %d
                            Distinct embedding vectors: %d (%s, available=%s)
                            Embedding coverage: %s (%d/%d chunks, %s chunks per vector)
                            Failed documents: %d
                            Unresolved skipped items: %d
                            Query-log entries: %d
                            Query log answerability: %s (%d/%d queries)
                            Query zero-hit rate: %s (%d/%d)
                            Query answerable rate: %s (%d/%d with verdict)
                            Query latency p50/p95: %s/%s
                            Derby revision: %d
                            Lucene generation: %d
                            Indexed at: %s
                            Sources: %d
                            """.formatted(stats.documents(), stats.chunks(), stats.indexedChunks(),
                            stats.embeddedVectors(), stats.embeddingModel(),
                            stats.embeddingAvailable(),
                            stats.embeddingCoverageRatio(), stats.coveredChunks(), stats.chunks(),
                            formatDedup(dedupFactor(stats.coveredChunks(), stats.embeddedVectors())),
                            stats.failedDocuments(), stats.unresolvedSkippedItems(),
                            stats.queryCount(), fillRate.ratio(), fillRate.answerable(),
                            fillRate.total(), formatRate(online.zeroHitRate()), online.zeroHits(),
                            online.queries(), formatRate(online.answerableRate()), online.answerable(),
                            online.rowsWithVerdict(), formatMillis(online.latencyP50Ms()),
                            formatMillis(online.latencyP95Ms()), stats.derbyRev(), stats.luceneGen(),
                            stats.indexedAt(), stats.sources().size()));
                    if (!chunksByKind.isEmpty()) {
                        text.append("Chunks by kind: ").append(chunksByKind).append('\n');
                    }
                    text.append("Stage latency p50/p95 (ms):")
                            .append(" embedding ").append(formatMillis(stages.embeddingP50Ms()))
                            .append('/').append(formatMillis(stages.embeddingP95Ms()))
                            .append(", lucene ").append(formatMillis(stages.luceneP50Ms()))
                            .append('/').append(formatMillis(stages.luceneP95Ms()))
                            .append(", answerability ").append(formatMillis(stages.answerabilityP50Ms()))
                            .append('/').append(formatMillis(stages.answerabilityP95Ms()))
                            .append(" (n=").append(stages.sampleCount()).append(")\n");
                    text.append("Build: ").append(BuildInfo.commit())
                            .append(" (dirty=").append(BuildInfo.dirty()).append(")\n");
                    String corpusFingerprint = cached.corpusFingerprint();
                    if (corpusFingerprint != null) {
                        text.append("Corpus fingerprint: ").append(corpusFingerprint).append('\n');
                    }
                    for (StatsService.ProductMetrics product : online.byProduct()) {
                        text.append("Query metrics ").append(product.product())
                                .append(": ").append(product.queries()).append(" queries")
                                .append(", zero-hit ").append(formatRate(product.zeroHitRate()))
                                .append(", answerable ").append(formatRate(product.answerableRate()))
                                .append(", p95 ").append(formatMillis(product.latencyP95Ms()))
                                .append('\n');
                    }
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("documents", stats.documents());
                    structured.put("chunks", stats.chunks());
                    structured.put("indexed_chunks", stats.indexedChunks());
                    structured.put("embedded_vectors", stats.embeddedVectors());
                    structured.put("covered_chunks", stats.coveredChunks());
                    structured.put("embedding_coverage_ratio", stats.embeddingCoverageRatio());
                    structured.put("dedup_factor",
                            dedupFactor(stats.coveredChunks(), stats.embeddedVectors()));
                    structured.put("failed_documents", stats.failedDocuments());
                    structured.put("unresolved_skipped_items", stats.unresolvedSkippedItems());
                    structured.put("query_count", stats.queryCount());
                    // These count rows that carry a verdict, not rows that are
                    // answerable. The older key names invited exactly that
                    // misreading, so the explicit names come first and the old
                    // ones stay as deprecated aliases for one release.
                    structured.put("query_log_with_verdict", fillRate.answerable());
                    structured.put("query_log_verdict_fill_rate", fillRate.ratio());
                    structured.put("query_log_answerable", fillRate.answerable());
                    structured.put("query_log_answerability_ratio", fillRate.ratio());
                    // Online metrics: NULL rates mean "no rows in the denominator",
                    // not zero. Old rows without a verdict count as queries for the
                    // zero-hit rate but not for the answerable rate.
                    structured.put("zero_hit_rate", online.zeroHitRate());
                    structured.put("answerable_rate", online.answerableRate());
                    structured.put("latency_p50_ms", online.latencyP50Ms());
                    structured.put("latency_p95_ms", online.latencyP95Ms());
                    structured.put("search_p50_ms", online.latencyP50Ms());
                    structured.put("search_p95_ms", online.latencyP95Ms());
                    structured.put("resolve_p50_ms", stages.resolveP50Ms());
                    structured.put("resolve_p95_ms", stages.resolveP95Ms());
                    structured.put("embedding_p50_ms", stages.embeddingP50Ms());
                    structured.put("embedding_p95_ms", stages.embeddingP95Ms());
                    structured.put("lucene_p50_ms", stages.luceneP50Ms());
                    structured.put("lucene_p95_ms", stages.luceneP95Ms());
                    structured.put("passage_rerank_p50_ms", stages.passageRerankP50Ms());
                    structured.put("passage_rerank_p95_ms", stages.passageRerankP95Ms());
                    structured.put("cross_encoder_p50_ms", stages.crossEncoderP50Ms());
                    structured.put("cross_encoder_p95_ms", stages.crossEncoderP95Ms());
                    structured.put("answerability_p50_ms", stages.answerabilityP50Ms());
                    structured.put("answerability_p95_ms", stages.answerabilityP95Ms());
                    structured.put("latency_sample_count", stages.sampleCount());
                    io.github.dkruempe.kb.ops.LatencyRing.Snapshot mcpTool =
                            metrics.mcpSearchToolLatency();
                    io.github.dkruempe.kb.ops.LatencyRing.Snapshot mcpHttp =
                            metrics.mcpHttpLatency();
                    io.github.dkruempe.kb.ops.LatencyRing.Snapshot statsRefresh =
                            metrics.statsRefreshSearchLatency();
                    structured.put("mcp_search_tool_p50_ms", mcpTool.p50Ms());
                    structured.put("mcp_search_tool_p95_ms", mcpTool.p95Ms());
                    structured.put("mcp_http_post_p50_ms", mcpHttp.p50Ms());
                    structured.put("mcp_http_post_p95_ms", mcpHttp.p95Ms());
                    structured.put("stats_refresh_p50_ms", statsRefresh.p50Ms());
                    structured.put("stats_refresh_p95_ms", statsRefresh.p95Ms());
                    structured.put("mcp_search_tool_sample_count", mcpTool.count());
                    structured.put("mcp_http_post_sample_count", mcpHttp.count());
                    structured.put("stats_refresh_sample_count", statsRefresh.count());
                    structured.put("cache_age_ms", Math.max(0L,
                            System.currentTimeMillis() - cached.capturedAt().toEpochMilli()));
                    structured.put("cache_stale", cached.stale());
                    structured.put("cached_at", cached.capturedAt().toString());
                    structured.put("zero_hits", online.zeroHits());
                    structured.put("rows_with_verdict", online.rowsWithVerdict());
                    structured.put("answerable_queries", online.answerable());
                    structured.put("query_metrics_by_product", online.byProduct().stream()
                            .map(product -> {
                                Map<String, Object> row = new LinkedHashMap<>();
                                row.put("product", product.product());
                                row.put("queries", product.queries());
                                row.put("zero_hits", product.zeroHits());
                                row.put("zero_hit_rate", product.zeroHitRate());
                                row.put("rows_with_verdict", product.rowsWithVerdict());
                                row.put("answerable", product.answerable());
                                row.put("answerable_rate", product.answerableRate());
                                row.put("latency_p50_ms", product.latencyP50Ms());
                                row.put("latency_p95_ms", product.latencyP95Ms());
                                return row;
                            }).toList());
                    structured.put("derby_rev", stats.derbyRev());
                    structured.put("lucene_gen", stats.luceneGen());
                    structured.put("indexed_at", stats.indexedAt().toString());
                    structured.put("embedding_model", stats.embeddingModel());
                    structured.put("embedding_available", stats.embeddingAvailable());
                    // Deprecated alias, kept for one release.
                    structured.put("embedded_chunks", stats.embeddedVectors());
                    structured.put("sources", stats.sources().stream()
                            .map(source -> sourceMap(source, chunksBySource)).toList());
                    if (!chunksByKind.isEmpty()) {
                        structured.put("chunks_by_kind", chunksByKind);
                    }
                    structured.putAll(BuildInfo.asMap());
                    if (corpusFingerprint != null) {
                        structured.put("corpus_fingerprint", corpusFingerprint);
                    }
                    return success(text.toString(), structured);
                })
                .build();
    }

    private static String formatRate(Double rate) {
        return rate == null ? "n/a"
                : String.format(java.util.Locale.ROOT, "%.2f%%", rate * 100.0);
    }

    private static String formatMillis(Integer millis) {
        return millis == null ? "n/a" : millis + " ms";
    }

    private McpServerFeatures.SyncToolSpecification healthTool() {
        McpSchema.Tool tool = McpSchema.Tool.builder("kb_health", schema(new LinkedHashMap<>(), List.of()))
                .title("Knowledge base runtime status")
                .description("""
                        Return whether the knowledge base is ready to answer: Derby/Lucene consistency,
                        embedding coverage (covered_chunks vs chunks; distinct vectors are reported
                        separately), sampled ANN self-recall (each sampled chunk vector must return
                        its own chunk in its top-3, Wilson 95% CI), the startup ONNX self-test
                        (embedding: ready/fallback/unavailable, rerank_self_test), index lag,
                        reasons and the next step. A failed self-test means keyword fallback and
                        DEGRADED; a missing model on a keyword-only install stays informational.
                        Stale cache rows are informational only. Read-only; no query.
                        """)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(false)
                        .openWorldHint(false)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    KbReadCache.CachedHealth cachedHealth = readCache.health();
                    RuntimeStatus status = cachedHealth.status();
                    StringBuilder text = new StringBuilder("Status: ")
                            .append(status.status().name()).append("\n");
                    if (status.reasons().isEmpty()) {
                        text.append("Reasons: none\n");
                    } else {
                        text.append("Reasons:\n");
                        status.reasons().forEach(reason -> text.append("- ").append(reason).append("\n"));
                    }
                    text.append("Next step: ").append(status.nextStep()).append("\n");
                    appendEmbeddingSummary(text, status.details());
                    appendAnnRecallSummary(text, status.details());
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("status", status.status().name());
                    structured.put("reasons", status.reasons());
                    structured.put("next_step", status.nextStep());
                    structured.put("details", status.details());
                    structured.putAll(BuildInfo.asMap());
                    structured.put("cache_age_ms", Math.max(0L,
                            System.currentTimeMillis() - cachedHealth.capturedAt().toEpochMilli()));
                    structured.put("cache_stale", cachedHealth.stale());
                    structured.put("cached_at", cachedHealth.capturedAt().toString());
                    if (cachedHealth.corpusFingerprint() != null) {
                        structured.put("corpus_fingerprint", cachedHealth.corpusFingerprint());
                    }
                    return success(text.toString(), structured);
                })
                .build();
    }

    /**
     * Admin-only, additive tool. Only reachable when an enabled
     * {@link AdminIngestService} exists and both {@code kb.admin.enabled} and
     * {@code kb.admin.ingest-enabled} are true; the server therefore omits it
     * from {@code tools/list} otherwise.
     */
    private McpServerFeatures.SyncToolSpecification ingestTool(AdminIngestService admin) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("source", property("string",
                "Optional source name. Omit to ingest all enabled sources."));
        properties.put("full_rescan", booleanProperty(
                "Force a full rescan rather than the hash/conditional-GET fast path.", false));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_ingest", schema(properties, List.of()))
                .title("Start an ingest run (admin)")
                .description("""
                        Admin only. Start the ingest job asynchronously for all enabled sources or one
                        source and return its Spring Batch execution id. Ingest is additive: it fetches,
                        parses and indexes documents; it does not delete configured sources. Requires
                        kb.admin.enabled=true and kb.admin.ingest-enabled=true. Every call is audited
                        (source, full_rescan, execution id).
                        """)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(false)
                        .destructiveHint(false)
                        .idempotentHint(false)
                        .openWorldHint(true)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = arguments(request);
                    String source = stringArg(args, "source");
                    if (source != null) {
                        source = source.strip();
                        if (source.length() > 200) {
                            return error("source must be at most 200 characters");
                        }
                        if (source.chars().anyMatch(Character::isISOControl)) {
                            return error("source must not contain control characters");
                        }
                    }
                    boolean fullRescan = booleanArg(args, "full_rescan", false);
                    try {
                        AdminIngestService.IngestLaunch launch = admin.launch(
                                source, fullRescan, remoteAddress(exchange));
                        Map<String, Object> structured = new LinkedHashMap<>();
                        structured.put("executionId", launch.executionId());
                        structured.put("status", launch.status());
                        structured.put("source", launch.source());
                        String scope = launch.source() == null
                                ? "all enabled sources"
                                : "source '" + launch.source() + "'";
                        return success("Ingest started for " + scope
                                + " (executionId=" + launch.executionId()
                                + ", full_rescan=" + fullRescan + ").", structured);
                    } catch (AdminIngestException e) {
                        return error(e.getMessage());
                    }
                })
                .build();
    }

    /**
     * Admin-only, read-only companion to {@code kb_ingest}: reports the status of
     * one execution (or the most recent one) so agents do not have to guess
     * progress from kb_stats.
     */
    private McpServerFeatures.SyncToolSpecification ingestStatusTool(AdminIngestService admin) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("execution_id", property("integer",
                "Execution id returned by kb_ingest. Omit for the most recent ingest execution."));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_ingest_status",
                schema(properties, List.of()))
                .title("Ingest run status (admin)")
                .description("""
                        Admin only. Return Spring Batch status, timings and read/write counts of an
                        ingest execution. Omit execution_id for the most recent run. Read-only.
                        Requires kb.admin.enabled=true and kb.admin.ingest-enabled=true.
                        """)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(true)
                        .openWorldHint(false)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = arguments(request);
                    Long executionId = longArg(args, "execution_id");
                    try {
                        AdminIngestService.IngestStatus status = admin.status(executionId);
                        StringBuilder text = new StringBuilder()
                                .append("Execution ").append(status.executionId())
                                .append(": ").append(status.status()).append("\n");
                        text.append("Source: ")
                                .append(status.source() == null ? "all enabled sources" : status.source())
                                .append(" (full_rescan=").append(status.fullRescan()).append(")\n");
                        if (status.startTime() != null) {
                            text.append("Started: ").append(status.startTime()).append("\n");
                        }
                        if (status.endTime() != null) {
                            text.append("Finished: ").append(status.endTime()).append("\n");
                        }
                        text.append("Exit code: ").append(status.exitCode()).append("\n");
                        text.append("Read: ").append(status.readCount())
                                .append(", written: ").append(status.writeCount())
                                .append(", committed: ").append(status.commitCount()).append("\n");
                        text.append("Skips: read=").append(status.readSkipCount())
                                .append(", write=").append(status.writeSkipCount())
                                .append(", filtered=").append(status.filterCount()).append("\n");
                        text.append("Failed items: ").append(status.failedCount()).append("\n");
                        if (status.durationMs() >= 0) {
                            text.append("Duration: ").append(status.durationMs()).append(" ms\n");
                        }
                        Map<String, Object> structured = new LinkedHashMap<>();
                        structured.put("execution_id", status.executionId());
                        structured.put("status", status.status());
                        structured.put("source", status.source());
                        structured.put("full_rescan", status.fullRescan());
                        structured.put("start_time",
                                status.startTime() == null ? null : status.startTime().toString());
                        structured.put("end_time",
                                status.endTime() == null ? null : status.endTime().toString());
                        structured.put("exit_code", status.exitCode());
                        structured.put("read_count", status.readCount());
                        structured.put("write_count", status.writeCount());
                        structured.put("duration_ms", status.durationMs());
                        structured.put("commit_count", status.commitCount());
                        structured.put("read_skip_count", status.readSkipCount());
                        structured.put("write_skip_count", status.writeSkipCount());
                        structured.put("filter_count", status.filterCount());
                        structured.put("failed_count", status.failedCount());
                        return success(text.toString(), structured);
                    } catch (AdminIngestException e) {
                        return error(e.getMessage());
                    }
                })
                .build();
    }

    /**
     * One line that makes embedding drift visible without turning stale cache
     * rows into a failure: vectors are the cache size, covered chunks are what
     * matters, stale rows are unused.
     */
    private static void appendEmbeddingSummary(StringBuilder text, Map<String, Object> details) {
        Object vectors = details.get("embedded_vectors");
        if (vectors == null) {
            // Deprecated aliases of the pre-2026-10 field names.
            vectors = details.get("embedded_chunks");
        }
        if (vectors == null) {
            return;
        }
        text.append("Embedding: ").append(vectors).append(" distinct vectors");
        Object dedup = details.get("dedup_factor");
        if (dedup instanceof Number factor && factor.doubleValue() > 1.0) {
            text.append(" (").append(factor).append(" chunks per vector)");
        }
        Object covered = details.get("covered_chunks");
        if (covered == null) {
            covered = details.get("embedded_coverage");
        }
        Object chunks = details.get("chunks");
        if (covered != null) {
            text.append(", ").append(covered);
            if (chunks != null) {
                text.append("/").append(chunks);
            }
            text.append(" covered chunks");
        }
        Object ratio = details.get("embedding_coverage_ratio");
        if (ratio != null) {
            text.append(" (coverage ").append(ratio).append(")");
        }
        Object orphaned = details.get("orphaned_embeddings");
        if (orphaned != null) {
            text.append(", ").append(orphaned).append(" stale rows");
        }
        text.append("\n");
        Object selfTest = details.get("embedding_self_test");
        if ("failed".equals(selfTest)) {
            text.append("Embedding: fallback (self-test failed; keyword search only)\n");
        }
    }

    /**
     * One line for the sampled ANN self-recall. Kept next to the embedding
     * summary because the two answer different questions: coverage says the
     * vector exists, self-recall says the graph returns it.
     */
    private static void appendAnnRecallSummary(StringBuilder text, Map<String, Object> details) {
        Object recall = details.get("ann_recall");
        if (recall == null) {
            return;
        }
        text.append("ANN self-recall: ").append(recall);
        Object samples = details.get("ann_recall_samples");
        if (samples instanceof Number count && count.intValue() > 0) {
            text.append(" (top-3, n=").append(count.intValue());
            Object hits = details.get("ann_recall_hits");
            if (hits instanceof Number found) {
                text.append(", hits=").append(found.intValue());
            }
            Object low = details.get("ann_recall_ci_low");
            Object high = details.get("ann_recall_ci_high");
            if (low != null && high != null) {
                text.append(", Wilson 95% CI ").append(low).append("-").append(high);
            }
            Object duration = details.get("ann_recall_duration_ms");
            if (duration instanceof Number elapsed) {
                text.append(", ").append(elapsed.longValue()).append(" ms");
            }
            text.append(")");
        }
        text.append("\n");
    }

    /**
     * Covered chunks per distinct vector. Identical chunk text shares one
     * content-hashed cache row, so a value above 1.0 is deduplication, never a
     * coverage gap; coverage itself is {@code covered_chunks / chunks}.
     */
    /** Locale-independent rendering; the MCP text must not become "1,001". */
    private static String formatDedup(double factor) {
        return String.format(java.util.Locale.ROOT, "%.3f", factor);
    }

    private static double dedupFactor(long coveredChunks, long embeddedVectors) {
        if (embeddedVectors <= 0) {
            return coveredChunks <= 0 ? 1.0 : (double) coveredChunks;
        }
        return Math.round((double) coveredChunks / embeddedVectors * 1000.0) / 1000.0;
    }

    private static String remoteAddress(McpSyncServerExchange exchange) {
        if (exchange == null) {
            return null;
        }
        McpTransportContext context = exchange.transportContext();
        if (context == null) {
            return null;
        }
        Object value = context.get(AdminIngestService.TRANSPORT_REMOTE_ADDRESS);
        return value == null ? null : value.toString();
    }

    private static String searchText(SearchResult result, String zeroHitReason,
            List<String> suggestions, boolean platformAmbiguous) {
        if (result.hits().isEmpty()) {
            StringBuilder text = new StringBuilder("No matches for: ").append(result.query()).append("\n");
            if (zeroHitReason != null) {
                text.append("Reason: ").append(zeroHitReason).append("\n");
            }
            if (!suggestions.isEmpty()) {
                text.append("Suggestions:\n");
                suggestions.forEach(suggestion ->
                        text.append("- ").append(suggestion).append("\n"));
            }
            return text.toString();
        }
        StringBuilder text = new StringBuilder();
        if (!result.answerable()) {
            text.append(NO_RELIABLE_MATCH).append("\n");
            if (!suggestions.isEmpty()) {
                text.append("Suggestions:\n");
                suggestions.forEach(suggestion -> text.append("- ").append(suggestion).append("\n"));
            }
            text.append("\n");
        }
        text.append("Matches: ").append(result.totalMatches())
                .append(" (returned ").append(result.returned())
                .append(" at offset ").append(result.offset()).append(")\n");
        text.append("Latency: ").append(result.timings().totalMs())
                .append(" ms (server search core; excludes MCP transport)\n");
        int index = result.offset() + 1;
        for (SearchHit hit : result.hits()) {
            text.append("\n").append(index++).append(". ").append(hit.title())
                    .append(" ").append(hit.citation());
            if (hit.hasPages()) {
                text.append(" S. ").append(hit.pageRange());
            }
            text.append("\n   chunk_id: ").append(hit.chunkId()).append("\n");
            if (hit.headingPath() != null && !hit.headingPath().isBlank()) {
                text.append("   ").append(hit.headingPath()).append("\n");
            }
            text.append("   ").append(hit.snippet()).append("\n");
            text.append("   uri: ").append(hit.uri()).append("\n");
        }
        Integer nextOffset = nextOffset(result);
        if (nextOffset != null) {
            text.append("\nNext offset: ").append(nextOffset)
                    .append(" (call kb_search with the same query and offset=").append(nextOffset)
                    .append(")\n");
        } else if (result.truncated()) {
            text.append("\nMore matches exist but the paging window (max offset ")
                    .append(SearchRequest.MAX_OFFSET)
                    .append(") is exhausted; refine the query (product, version, exact identifier) ")
                    .append("to narrow the result set.\n");
        }
        if (platformAmbiguous) {
            text.append("\n").append(ProductScope.PLATFORM_AMBIGUITY_SUGGESTION).append("\n");
        }
        text.append("\n").append(CITE);
        return text.toString();
    }

    /** Offset of the next reachable page, or null when this page is the last one. */
    private static Integer nextOffset(SearchResult result) {
        int next = result.offset() + result.returned();
        if (!result.truncated() || result.returned() == 0
                || next >= result.totalMatches() || next > SearchRequest.MAX_OFFSET) {
            return null;
        }
        return next;
    }

    private Map<String, Object> searchStructured(SearchResult result, SearchRequest request,
            String originalQuery, boolean includeHighlights, boolean queryTruncated) {
        Map<String, Object> root = new LinkedHashMap<>();
        // Echo the normalized, truncated forms that actually drove retrieval,
        // never the raw caller input (a 2400-character query would otherwise be
        // duplicated across the response).
        root.put("query", truncateQueryEcho(result.query()));
        root.put("original_query", truncateQueryEcho(originalQuery));
        root.put("expanded_query", truncateQueryEcho(result.expandedQuery()));
        root.put("query_truncated", queryTruncated);
        root.put("requested_mode", request.mode());
        root.put("mode", result.mode());
        root.put("passage_reranked", result.passageReranked());
        String scoreKind = scoreKind(result.mode(), result.passageReranked());
        root.put("score_kind", scoreKind);
        // Product-scoped heading boosts multiply the RRF value; say it once at
        // the root rather than repeating it on every hit.
        root.put("score_note", SCORE_KIND_PASSAGE_RERANK.equals(scoreKind)
                ? "score is the passage-rerank sigmoid; compare it within this query. "
                        + "score_raw/score_boost are omitted because they describe the "
                        + "pre-rerank fusion."
                : "score is boosted per product (IBM heading boost and opt-in table boost); "
                        + "compare score_raw within one query");
        // A snippet is a bounded excerpt of the chunk body, never the full
        // chunk. State it explicitly so callers do not judge parser quality,
        // duplication or content from the snippet alone.
        root.put("snippets_are_excerpts", true);
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("product", request.product());
        filters.put("version", request.version());
        filters.put("lang", request.lang());
        filters.put("license_tag", request.licenseTag());
        root.put("filters", filters);
        root.put("matched_identifiers", List.copyOf(IdentifierExtractor.extractQuery(originalQuery)));
        root.put("hits", result.hits().stream()
                .map(hit -> hitMap(hit, result.expandedQuery(), includeHighlights, scoreKind))
                .toList());
        root.put("total_matches", result.totalMatches());
        root.put("candidate_matches", result.candidateMatches());
        root.put("returned", result.returned());
        root.put("offset", result.offset());
        root.put("next_offset", nextOffset(result));
        root.put("truncated", result.truncated());
        root.put("answerable", result.answerable());
        root.put("confidence", roundConfidence(result.confidence()));
        root.put("coverage_v1", roundConfidence(result.coverageV1()));
        root.put("confidence_basis", result.confidenceBasis());
        // The headline number is the evidence confidence the gate reports; the
        // field exists so callers do not have to infer it from `confidence`.
        root.put("evidence_confidence", roundConfidence(result.confidence()));
        root.put("answerability_method", answerabilityMethod(result));
        root.put("answerability_reason", result.answerabilityReason());
        root.put("platform_ambiguous", platformAmbiguous(request, result));
        root.put("retrieved_at", result.retrievedAt().toString());
        SearchTimings timings = result.timings();
        root.put("latency_ms", timings.totalMs());
        root.put("latency_resolve_ms", timings.resolveMs());
        root.put("latency_embedding_ms", timings.embeddingMs());
        root.put("latency_lucene_ms", timings.luceneMs());
        root.put("latency_passage_rerank_ms", timings.passageRerankMs());
        root.put("latency_cross_encoder_ms", timings.crossEncoderMs());
        root.put("latency_answerability_ms", timings.answerabilityMs());
        root.put("latency_cache_hit", timings.cacheHit());
        root.put("latency_coalesced", timings.coalesced());
        root.put("latency_attempts", timings.attempts());
        putIndexProvenance(root, "kb_search");
        return root;
    }

    /**
     * Index generation and timestamp make stale chunk ids visible. They are only
     * a convenience copy of what {@code kb_stats} already reports; when the
     * stats lookup is unavailable the search result stays valid without them.
     */
    private void putIndexProvenance(Map<String, Object> root, String tool) {
        root.putAll(BuildInfo.asMap());
        long start = System.nanoTime();
        try {
            StatsService.Provenance provenance = statsService.provenance();
            if (provenance == null) {
                return;
            }
            root.put("index_generation", provenance.luceneGen());
            if (provenance.updatedAt() != null) {
                root.put("indexed_at", provenance.updatedAt().toString());
            }
        } catch (RuntimeException e) {
            // Provenance is informative; never fail a search because of it.
        } finally {
            if (metrics != null) {
                metrics.statsRefresh(tool, System.nanoTime() - start);
            }
        }
    }

    private String corpusFingerprint() {
        try {
            return statsService.corpusFingerprint();
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static Map<String, Long> kindNames(Map<io.github.dkruempe.kb.domain.ChunkKind, Long> kinds) {
        if (kinds == null || kinds.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> byKind = new LinkedHashMap<>();
        kinds.forEach((kind, count) -> byKind.put(kind.name().toLowerCase(Locale.ROOT), count));
        return byKind;
    }

    /**
     * Marks a line-only read as exact or as a best-effort overlap. A stale
     * citation must not look like an exact hit after a re-ingest.
     */
    private static String lineRangeAlignment(Map<String, Object> structured,
            DocumentService.DocumentRead detail, Integer[] lines) {
        if (lines == null || detail.focusChunk() == null) {
            return null;
        }
        var focus = detail.focusChunk();
        boolean exact = focus.lineStart() == lines[0] && focus.lineEnd() == lines[1];
        structured.put("line_range_alignment", exact ? "exact" : "overlap");
        structured.put("unaligned_range", !exact);
        structured.put("requested_lines", Map.of("start", lines[0], "end", lines[1]));
        structured.put("resolved_lines",
                Map.of("start", focus.lineStart(), "end", focus.lineEnd()));
        structured.put("resolved_chunk_id", focus.id());
        structured.put("resolved_citation", "[" + focus.docId() + ":L"
                + focus.lineStart() + "-L" + focus.lineEnd() + "]");
        if (exact) {
            return null;
        }
        String note = "NOTE: requested lines L" + lines[0] + "-L" + lines[1]
                + " did not match a chunk exactly; resolved to chunk " + focus.id()
                + " at L" + focus.lineStart() + "-L" + focus.lineEnd() + ".";
        structured.put("line_range_warning", note);
        return note;
    }

    /**
     * An aliased {@code db2} request intentionally covers both platforms. When
     * the returned page mixes them, say so rather than letting the caller read
     * the z/OS catalogue and the LUW manual as one answer.
     */
    private static boolean platformAmbiguous(SearchRequest request, SearchResult result) {
        if (!ProductScope.isDb2Alias(request.product()) || result.hits().isEmpty()) {
            return false;
        }
        Set<String> products = result.hits().stream()
                .map(SearchHit::product)
                .filter(product -> product != null && !product.isBlank())
                .collect(Collectors.toUnmodifiableSet());
        return ProductScope.spansPlatforms(products);
    }

    /** Same bound {@link SearchRequest} applies internally. */
    private static String truncateQueryEcho(String query) {
        if (query == null || query.length() <= SearchRequest.MAX_QUERY_LENGTH) {
            return query;
        }
        int end = SearchRequest.MAX_QUERY_LENGTH;
        if (Character.isHighSurrogate(query.charAt(end - 1))) {
            end--;
        }
        return query.substring(0, end);
    }

    /** Three decimals are enough to compare verdicts without float noise. */
    private static double roundConfidence(double value) {
        return Math.round(value * 1000.0) / 1000.0;
    }

    /** Four decimals keep the ~0.02–0.1 RRF band readable. */
    private static double round4(double value) {
        return Math.round(value * 10000.0) / 10000.0;
    }

    /** Two decimals: the heading boost is a coarse multiplier. */
    private static double round2(double value) {
        return Math.round(value * 100.0) / 100.0;
    }

    private static Map<String, Object> hitMap(SearchHit hit, String query, boolean includeHighlights,
            String scoreKind) {
        Map<String, Object> map = new LinkedHashMap<>();
        // Numeric so it can be passed back as chunk_id without client coercion.
        map.put("id", hit.chunkId());
        map.put("doc_id", hit.docId());
        map.put("title", hit.title());
        map.put("uri", hit.uri());
        putIfPresent(map, "product", hit.product());
        putIfPresent(map, "version", hit.productVersion());
        putIfPresent(map, "source_kind", hit.sourceKind());
        putIfPresent(map, "license_tag", hit.licenseTag());
        putIfPresent(map, "lang", hit.lang());
        map.put("score", hit.score());
        map.put("score_kind", scoreKind);
        if (!SCORE_KIND_PASSAGE_RERANK.equals(scoreKind)) {
            // The heading boost multiplies the fused RRF value (IBM only), so a
            // final score of 1.8 and an unboosted 0.03 are not different scales.
            // score_raw is comparable within one query; score_boost explains the gap.
            map.put("score_raw", round4(hit.effectiveRawScore()));
            map.put("score_boost", round2(hit.scoreBoost()));
        }
        if (SCORE_KIND_VECTOR.equals(scoreKind)) {
            // Lucene reports COSINE similarity as (1 + cos) / 2, so 0.92 is a
            // cosine of 0.84, not 0.92. Expose the inverted value explicitly.
            map.put("similarity", cosineSimilarity(hit.score()));
        }
        map.put("snippet", hit.snippet());
        map.put("heading_path", hit.headingPath());
        // The snippet is an excerpt; chunk_kind and section_ordinal describe
        // what the full chunk actually is. Null means the field is missing from
        // the index (a pre-B1 index needs --kb.mode=rebuild-index).
        map.put("chunk_kind", hit.chunkKind());
        map.put("section_ordinal", hit.sectionOrdinal());
        // Fusion provenance: which branch returned the hit and at what rank.
        // Null means the branch did not contain it (for example vector-only).
        map.put("keyword_rank", hit.keywordRank());
        map.put("vector_rank", hit.vectorRank());
        if (hit.tableRank() != null) {
            map.put("table_rank", hit.tableRank());
        }
        map.put("lines", Map.of("start", hit.lineStart(), "end", hit.lineEnd()));
        map.put("pages", pageRange(hit));
        map.put("citation", hit.citation());
        if (includeHighlights) {
            map.put("highlight_spans", highlightSpans(hit.snippet(), query));
        }
        return map;
    }

    /**
     * Structured page range of a hit. Null when the source is not paginated, so
     * clients can distinguish "unknown" from a real page number.
     */
    private static Map<String, Object> pageRange(SearchHit hit) {
        if (!hit.hasPages()) {
            return null; // NOPMD - null distinguishes "not paginated" from a page number
        }
        Map<String, Object> pages = new LinkedHashMap<>();
        pages.put("from", hit.pageFrom());
        pages.put("to", hit.pageTo());
        return pages;
    }

    /**
     * The scale of the {@code score} field for this result mode. Clients must
     * not compare BM25, RRF and cosine scores with each other. A successful
     * passage rerank replaces the fused score with the cross-encoder sigmoid,
     * so it gets its own scale and omits {@code score_raw}/{@code score_boost}.
     */
    private static String scoreKind(String mode, boolean passageReranked) {
        if (passageReranked) {
            return SCORE_KIND_PASSAGE_RERANK;
        }
        if (mode == null) {
            return SCORE_KIND_BM25;
        }
        return switch (mode.strip().toLowerCase(Locale.ROOT)) {
            case "hybrid", "deep" -> SCORE_KIND_RRF;
            case "vector" -> SCORE_KIND_VECTOR;
            default -> SCORE_KIND_BM25;
        };
    }

    /**
     * Lucene's COSINE similarity is {@code (1 + cos) / 2} in {@code [0,1]};
     * invert it so a reported 0.92 is not read as a cosine of 0.92.
     */
    private static double cosineSimilarity(double score) {
        return Math.max(-1.0, Math.min(1.0, 2.0 * score - 1.0));
    }

    /**
     * Character spans (end exclusive) of case-insensitive query terms in the snippet.
     * Terms come from the glossary-expanded query that actually drove retrieval, so
     * German terms also match their English aliases in the snippet.
     */
    private static List<Map<String, Object>> highlightSpans(String snippet, String query) {
        if (snippet == null || snippet.isEmpty() || query == null || query.isBlank()) {
            return List.of();
        }
        String haystack = snippet.toLowerCase(Locale.ROOT);
        List<Highlight> found = new ArrayList<>();
        for (String term : queryTerms(query)) {
            String needle = term.toLowerCase(Locale.ROOT);
            int from = 0;
            while (from <= haystack.length() - needle.length()) {
                int at = haystack.indexOf(needle, from);
                if (at < 0) {
                    break;
                }
                found.add(new Highlight(at, at + needle.length(), term));
                from = at + needle.length();
            }
        }
        if (found.isEmpty()) {
            return List.of();
        }
        found.sort(Comparator.comparingInt(Highlight::start).thenComparingInt(Highlight::end));
        List<Map<String, Object>> spans = new ArrayList<>();
        Highlight current = found.get(0);
        for (Highlight next : found.subList(1, found.size())) {
            if (next.start() < current.end()) {
                if (next.end() > current.end()) {
                    current = new Highlight(current.start(), next.end(), current.term());
                }
            } else {
                spans.add(spanMap(current));
                current = next;
            }
        }
        spans.add(spanMap(current));
        return List.copyOf(spans);
    }

    private static List<String> queryTerms(String query) {
        Set<String> seen = new HashSet<>();
        Set<String> terms = new LinkedHashSet<>();
        for (String part : query.split("[^\\p{L}\\p{N}]+")) {
            if (part.length() < 2 || !seen.add(part.toLowerCase(Locale.ROOT))) {
                continue;
            }
            terms.add(part);
            if (terms.size() >= 16) {
                break;
            }
        }
        return List.copyOf(terms);
    }

    private static Map<String, Object> spanMap(Highlight span) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("start", span.start());
        map.put("end", span.end());
        map.put("term", span.term());
        return map;
    }

    private record Highlight(int start, int end, String term) {
    }

    private static Map<String, Object> sourceMap(SourceSummary source,
            Map<Long, Long> chunksBySource) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", source.id());
        map.put("name", source.name());
        map.put("kind", source.kind().name());
        putIfPresent(map, "base_uri", UrlRedaction.safe(source.baseUri()));
        map.put("license_tag", source.licenseTag());
        map.put("enabled", source.enabled());
        map.put("documents", source.documentCount());
        map.put("chunks", chunksBySource.getOrDefault(source.id(), 0L));
        map.put("versions", source.versions());
        if (source.lastSyncAt() != null) {
            map.put("last_sync_at", source.lastSyncAt().toString());
        }
        return map;
    }

    private static String documentText(DocumentService.DocumentRead detail,
            boolean neighborsByDefault) {
        var document = detail.document();
        StringBuilder text = new StringBuilder();
        text.append("# ").append(document.title()).append("\n");
        text.append("doc_id: ").append(document.id()).append("\n");
        text.append("uri: ").append(document.uri()).append("\n");
        if (document.product() != null) {
            text.append("product: ").append(document.product());
            if (document.productVersion() != null) {
                text.append(" ").append(document.productVersion());
            }
            text.append("\n");
        }
        if (detail.focusChunk() != null) {
            text.append("focus_chunk_id: ").append(detail.focusChunk().id()).append("\n");
        }
        if (neighborsByDefault && detail.focusChunk() != null && detail.returnedChunks() > 1) {
            text.append("Note: includes adjacent chunks; pass include_neighbors=false for the "
                    + "bare chunk.\n");
        }
        for (DocumentService.SectionDetail section : detail.sections()) {
            if (section.section() == null) {
                continue;
            }
            text.append("\n## [").append(section.section().ordinal()).append("] ")
                    .append(section.section().headingPath()).append("\n");
            if (section.chunks().isEmpty()) {
                text.append("Note: this section has no indexed chunks (empty); pick another "
                        + "section_ordinal or omit it.\n");
            }
            appendChunks(text, section.chunks());
        }
        appendChunks(text, detail.standaloneChunks());
        text.append("\nChunks: ").append(detail.returnedChunks())
                .append(" of ").append(detail.totalChunks())
                .append(" in this document; sections: ").append(detail.totalSections()).append("\n");
        if (detail.truncated()) {
            text.append("TRUNCATED: this is not the full document.\n");
        }
        if (detail.nextSectionOrdinal() != null) {
            text.append("Next section: ").append(detail.nextSectionOrdinal())
                    .append(" (call kb_get_document with section_ordinal=")
                    .append(detail.nextSectionOrdinal()).append(")\n");
        }
        if (detail.nextChunkId() != null) {
            text.append("Continue with chunk_id=").append(detail.nextChunkId())
                    .append(" (call kb_get_document with chunk_id=")
                    .append(detail.nextChunkId()).append(")\n");
        }
        text.append("\n").append(CITE);
        return text.toString();
    }

    private static void appendChunks(StringBuilder text, List<io.github.dkruempe.kb.domain.ChunkRecord> chunks) {
        for (var chunk : chunks) {
            text.append("\n[chunk ").append(chunk.id()).append("] [L")
                    .append(chunk.lineStart()).append("-L").append(chunk.lineEnd()).append("]\n");
            text.append(chunk.text()).append("\n");
        }
    }

    /**
     * A hard budget must bound the whole response, not only the text block:
     * drop the chunk bodies from the structured payload and keep the ids.
     */
    @SuppressWarnings("unchecked")
    private static void stripChunkText(Map<String, Object> root) {
        for (Object section : (List<Object>) root.getOrDefault("sections", List.of())) {
            for (Object chunk : (List<Object>) ((Map<String, Object>) section)
                    .getOrDefault("chunks", List.of())) {
                ((Map<String, Object>) chunk).remove("text");
            }
        }
        for (Object chunk : (List<Object>) root.getOrDefault("standalone_chunks", List.of())) {
            ((Map<String, Object>) chunk).remove("text");
        }
    }

    private static Map<String, Object> documentStructured(DocumentService.DocumentRead detail) {
        var document = detail.document();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("doc_id", document.id());
        root.put("doc_rev", document.rev());
        putIfPresent(root, "content_hash", document.contentHash());
        root.put("title", document.title());
        root.put("uri", document.uri());
        putIfPresent(root, "product", document.product());
        putIfPresent(root, "version", document.productVersion());
        putIfPresent(root, "lang", document.lang());
        putIfPresent(root, "license_tag", document.licenseTag());
        root.put("status", document.status().name());
        if (detail.focusChunk() != null) {
            root.put("focus_chunk_id", detail.focusChunk().id());
        }
        root.put("sections", detail.sections().stream()
                .filter(section -> section.section() != null)
                .map(section -> {
                    Map<String, Object> map = new LinkedHashMap<>();
                    map.put("ordinal", section.section().ordinal());
                    map.put("level", section.section().level());
                    map.put("heading_path", section.section().headingPath());
                    map.put("empty", section.chunks().isEmpty());
                    map.put("chunk_ids", section.chunks().stream()
                            .map(io.github.dkruempe.kb.domain.ChunkRecord::id).toList());
                    map.put("chunks", section.chunks().stream()
                            .map(KbToolCatalog::chunkMap).toList());
                    return map;
                }).toList());
        if (!detail.standaloneChunks().isEmpty()) {
            root.put("standalone_chunks", detail.standaloneChunks().stream()
                    .map(KbToolCatalog::chunkMap).toList());
        }
        root.put("truncated", detail.truncated());
        root.put("next_section_ordinal", detail.nextSectionOrdinal());
        root.put("next_chunk_id", detail.nextChunkId());
        root.put("total_sections", detail.totalSections());
        root.put("returned_chunks", detail.returnedChunks());
        root.put("total_chunks", detail.totalChunks());
        return root;
    }

    private static Map<String, Object> chunkMap(io.github.dkruempe.kb.domain.ChunkRecord chunk) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("chunk_id", chunk.id());
        putIfPresent(map, "chunk_hash", chunk.chunkHash());
        map.put("ordinal", chunk.ordinal());
        map.put("lines", Map.of("start", chunk.lineStart(), "end", chunk.lineEnd()));
        map.put("text", chunk.text());
        return map;
    }

    /**
     * Parses {@code L10889-L10896} / {@code 10889-10896} into a line range.
     * Returns null when absent, {@link #INVALID_LINES} when malformed or empty.
     */
    private static Integer[] parseLines(String value) {
        if (value == null || value.isBlank()) {
            return null; // NOPMD - absent is not the same as malformed (INVALID_LINES)
        }
        var matcher = LINES.matcher(value);
        if (!matcher.matches()) {
            return INVALID_LINES;
        }
        int start;
        int end;
        try {
            start = Integer.parseInt(matcher.group(1));
            end = Integer.parseInt(matcher.group(2));
        } catch (NumberFormatException e) {
            return INVALID_LINES;
        }
        if (start < 1 || end < start) {
            return INVALID_LINES;
        }
        return new Integer[] {start, end};
    }

    static McpSchema.CallToolResult success(String text, Map<String, Object> structured) {
        return McpSchema.CallToolResult.builder()
                .textContent(List.of(text))
                .structuredContent(structured)
                .isError(false)
                .build();
    }

    /**
     * The corpus is English-only, so a non-English document filter can only
     * return nothing. Rejecting it with the indexed languages beats an empty
     * page that looks like "no such document exists".
     */
    private static McpSchema.CallToolResult unsupportedLanguage(String lang) {
        return error("unknown_language", "No documents in lang='" + lang
                + "'. The corpus is English-only; use lang=en or omit the filter.");
    }

    static McpSchema.CallToolResult error(String message) {
        return error(INVALID_ARGUMENT, message);
    }

    /**
     * Structured tool error: the human message stays the text content, the code
     * lets clients branch without parsing it.
     */
    static McpSchema.CallToolResult error(String code, String message) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("code", code);
        structured.put("message", message);
        return McpSchema.CallToolResult.builder()
                .textContent(List.of(message))
                .structuredContent(structured)
                .isError(true)
                .build();
    }

    /**
     * Structured tool error: the text stays human-readable and the structured
     * content carries a stable {@code error} code plus the detail a client needs
     * to retry (for example the valid section range).
     */
    static McpSchema.CallToolResult error(String code, String message,
            Map<String, Object> details) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("error", code);
        structured.put("message", message);
        structured.putAll(details);
        return McpSchema.CallToolResult.builder()
                .textContent(List.of(message))
                .structuredContent(structured)
                .isError(true)
                .build();
    }

    static Map<String, Object> arguments(McpSchema.CallToolRequest request) {
        return request.arguments() == null ? Map.of() : request.arguments();
    }

    static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        schema.put("additionalProperties", false);
        return schema;
    }

    static Map<String, Object> property(String type, String description) {
        Map<String, Object> property = new LinkedHashMap<>();
        property.put("type", type);
        property.put("description", description);
        return property;
    }

    static Map<String, Object> property(String type, String description, int min, int max, int defaultValue) {
        Map<String, Object> property = property(type, description);
        property.put("minimum", min);
        property.put("maximum", max);
        property.put("default", defaultValue);
        return property;
    }

    private static Map<String, Object> booleanProperty(String description, boolean defaultValue) {
        Map<String, Object> property = property("boolean", description);
        property.put("default", defaultValue);
        return property;
    }

    /** Offset-based cursor: base64url of the next zero-based row offset. */
    private static String encodeCursor(int offset) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(Integer.toString(offset).getBytes(StandardCharsets.UTF_8));
    }

    private static int decodeCursor(String cursor) {
        try {
            String decoded = new String(Base64.getUrlDecoder().decode(cursor), StandardCharsets.UTF_8);
            int offset = Integer.parseInt(decoded);
            if (offset < 0) {
                throw new IllegalArgumentException("negative offset");
            }
            return offset;
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid cursor", e);
        }
    }

    static String stringArg(Map<String, Object> args, String key) {
        Object value = args.get(key);
        return value == null ? null : value.toString();
    }

    private static String stringArgOrDefault(Map<String, Object> args, String key, String defaultValue) {
        String value = stringArg(args, key);
        return value == null || value.isBlank() ? defaultValue : value;
    }

    private static int intArg(Map<String, Object> args, String key, int defaultValue) {
        Integer value = intArgOrNull(args, key);
        return value == null ? defaultValue : value;
    }

    private static boolean booleanArg(Map<String, Object> args, String key, boolean defaultValue) {
        Object value = args.get(key);
        if (value == null) {
            return defaultValue;
        }
        if (value instanceof Boolean flag) {
            return flag;
        }
        return Boolean.parseBoolean(value.toString());
    }

    private static Integer intArgOrNull(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.intValue();
        }
        try {
            return Integer.parseInt(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static Long longArg(Map<String, Object> args, String key) {
        Object value = args.get(key);
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            return number.longValue();
        }
        try {
            return Long.parseLong(value.toString());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static void putIfPresent(Map<String, Object> map, String key, String value) {
        if (value != null && !value.isBlank()) {
            map.put(key, value);
        }
    }
}
