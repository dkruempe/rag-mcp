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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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

    private static final Logger log = LoggerFactory.getLogger(KbToolCatalog.class);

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
    private final java.util.Optional<io.github.dkruempe.kb.answer.AnswerService> answerService;

    public KbToolCatalog(SearchService searchService, DocumentService documentService,
            StatsService statsService, SourceRepository sources, DocumentRepository documents,
            RuntimeStatusService runtimeStatus, Optional<AdminIngestService> adminIngest,
            Optional<AdminEvalTools> adminEval, KbProperties properties, KbMetrics metrics,
            KbReadCache readCache) {
        this(searchService, documentService, statsService, sources, documents, runtimeStatus,
                adminIngest, adminEval, properties, metrics, readCache,
                java.util.Optional.empty());
    }

    @org.springframework.beans.factory.annotation.Autowired
    public KbToolCatalog(SearchService searchService, DocumentService documentService,
            StatsService statsService, SourceRepository sources, DocumentRepository documents,
            RuntimeStatusService runtimeStatus, Optional<AdminIngestService> adminIngest,
            Optional<AdminEvalTools> adminEval, KbProperties properties, KbMetrics metrics,
            KbReadCache readCache,
            java.util.Optional<io.github.dkruempe.kb.answer.AnswerService> answerService) {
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
        this.answerService = answerService == null ? java.util.Optional.empty() : answerService;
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
        answerService.filter(io.github.dkruempe.kb.answer.AnswerService::available)
                .ifPresent(service -> tools.add(answerTool()));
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
                    } catch (RuntimeException e) {
                        outcome = "exception";
                        log.error("MCP tool {} failed", toolName, e);
                        return error("internal_error",
                                "The request failed. Check the server log.");
                    } catch (Error e) {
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
        properties.put("query", property("string", "English question or identifier."));
        properties.put("top_k", property("integer", "Max hits.", 1, 20, 8));
        properties.put("mode", new LinkedHashMap<>(Map.of(
                "type", "string", "enum", List.of("keyword", "hybrid", "vector", "auto", "deep"),
                "default", "auto")));
        properties.put("product", property("string", "Optional product."));
        properties.put("lang", property("string", "Only en."));
        properties.put("license_tag", property("string"));
        properties.put("version", property("string", "Optional version."));
        properties.put("offset", property("integer", "Pass next_offset.", 0, 180, 0));
        properties.put("include_highlights", booleanProperty("Highlights.", false));
        properties.put("max_snippet_tokens", property("integer", "Snippet budget.",
                40, 1000, 300));
        properties.put("format", new LinkedHashMap<>(Map.of(
                "type", "string",
                "enum", List.of("structured", "text", "both"),
                "default", "structured")));
        properties.put("profile", new LinkedHashMap<>(Map.of(
                "type", "string",
                "enum", List.of("brief", "full"),
                "default", "brief")));
        properties.put("diagnostics", booleanProperty("Diagnostics.", false));
        properties.put("expand", booleanProperty(
                "Expand the query with the German→English glossary and product-scoped canonical "
                        + "terms. Disable for literal matching of an exact phrase.", true));
        properties.put("planner", booleanProperty(
                "Return a deterministic query plan (language, products, platform, intents, "
                        + "entities, sub-questions, ambiguities) under `plan`. Default true.", true));
        properties.put("clusters", booleanProperty(
                "Group hits into document/section evidence clusters with lexical support and "
                        + "metadata conflict markers. Default false (adds payload).", false));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_search", schema(properties, List.of("query")))
                .description("""
                        Search the local English-only knowledge base; return ranked evidence with
                        citation and pages. Set product when named. Check answerability_status before
                        trusting hits; when false verify with kb_get_document. Snippets are verbatim excerpts, not the chunk; Do not judge parser quality from a snippet;
                        call kb_get_document with the chunk_id. Page with offset=next_offset. %s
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
                    if (malformedInteger(args.get("top_k"))
                            || malformedInteger(args.get("offset"))
                            || malformedInteger(args.get("max_snippet_tokens"))) {
                        return error(INVALID_ARGUMENT,
                                "top_k, offset and max_snippet_tokens must be integers");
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
                    boolean includeHighlights = booleanArg(args, "include_highlights", false);
                    String format = stringArgOrDefault(args, "format", "structured").strip()
                            .toLowerCase(Locale.ROOT);
                    if (!List.of("structured", "text", "both").contains(format)) {
                        return error("invalid_argument",
                                "format must be structured, text or both");
                    }
                    String profile = stringArgOrDefault(args, "profile", "brief").strip()
                            .toLowerCase(Locale.ROOT);
                    if (!List.of("brief", "full").contains(profile)) {
                        return error("invalid_argument", "profile must be brief or full");
                    }
                    boolean brief = "brief".equals(profile);
                    boolean diagnostics = booleanArg(args, "diagnostics", false);
                    boolean planner = booleanArg(args, "planner", true);
                    boolean clusters = booleanArg(args, "clusters", false);
                    io.github.dkruempe.kb.search.QueryPlanner.Plan plan = planner
                            ? io.github.dkruempe.kb.search.QueryPlanner.plan(query) : null;
                    SearchResult result;
                    try {
                        result = searchService.search(searchRequest);
                    } catch (SearchException e) {
                        return error(e.code(), e.getMessage());
                    }
                    boolean queryTruncated = query.length() > SearchRequest.MAX_QUERY_LENGTH;
                    Map<String, Object> structured = searchStructured(result, searchRequest,
                            searchRequest.query(), includeHighlights, queryTruncated, brief,
                            diagnostics);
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
                    Object productCandidates = structured.get("product_candidates");
                    if (!platformAmbiguous && productCandidates instanceof List<?> candidates
                            && candidates.size() > 1) {
                        List<String> merged = new ArrayList<>(suggestions);
                        merged.add("Multiple products match (" + candidates.stream()
                                .map(String::valueOf).collect(Collectors.joining(", "))
                                + "); set product= to narrow the search.");
                        suggestions = List.copyOf(merged);
                        structured.put("suggestions", suggestions);
                    }
                    if ("db2-zos".equals(ProductScope.normalize(result.effectiveProduct()))) {
                        // Coverage, not a completeness claim: the product holds
                        // the Db2 12 for z/OS Codes manual only.
                        Map<String, Object> coverage = new LinkedHashMap<>();
                        coverage.put("scope", "codes_only");
                        coverage.put("note", "product=db2-zos indexes the Db2 12 for z/OS "
                                + "Codes manual only; administration, SQL reference, "
                                + "performance and security guides are not in this corpus.");
                        structured.put("coverage", coverage);
                    }
                    if (diagnostics) {
                        // Per-product term statistics explain an unscoped
                        // decision; diagnostic-only because it costs one
                        // posting-list intersection per query term on a cold
                        // cache.
                        io.github.dkruempe.kb.search.ProductEvidence.Decision evidence =
                                searchService.productEvidence(query, searchRequest.product());
                        if (evidence != null) {
                            structured.put("product_evidence", evidence.toMap(5));
                        }
                    }
                    if (plan != null) {
                        structured.put("plan", planMap(plan, brief));
                    }
                    List<io.github.dkruempe.kb.search.EvidenceClusters.Cluster> evidenceClusters =
                            io.github.dkruempe.kb.search.EvidenceClusters.build(
                                    result.hits(), query);
                    if (clusters) {
                        structured.put("clusters", clusterMap(evidenceClusters));
                    }
                    // Conflicts are surfaced even when the full cluster payload
                    // is not requested. The empty case adds no fields.
                    List<Map<String, Object>> conflictRows = conflictSummary(evidenceClusters);
                    if (!conflictRows.isEmpty()) {
                        structured.put("evidence_conflicts", conflictRows);
                        structured.put("evidence_conflict_count", (long) conflictRows.size());
                    }
                    // A question that names two products is split into scoped
                    // sub-questions. The main unscoped page stays the primary
                    // evidence; the sub-questions make the second product's
                    // evidence reachable instead of refusing the whole question.
                    List<String> detectedProducts = plan != null
                            ? plan.products()
                            : ProductScope.detectProducts(searchRequest.query());
                    io.github.dkruempe.kb.search.MultiProductEvidence.Aggregate aggregate = null;
                    // An explicit product filter is authoritative: never expand
                    // a scoped search to a product the caller excluded.
                    if (detectedProducts.size() > 1
                            && (searchRequest.product() == null
                                    || searchRequest.product().isBlank())) {
                        List<io.github.dkruempe.kb.search.MultiProductEvidence.SubEvidence> subs =
                                new ArrayList<>();
                        for (String product : detectedProducts) {
                            SearchRequest subRequest = new SearchRequest(
                                    searchRequest.query(), Math.min(5, searchRequest.topK()),
                                    searchRequest.mode(), product, searchRequest.lang(),
                                    searchRequest.licenseTag(), searchRequest.maxSnippetTokens(),
                                    0, searchRequest.version(), searchRequest.expand());
                            try {
                                SearchResult sub = searchService.search(subRequest, null,
                                        false, false);
                                subs.add(io.github.dkruempe.kb.search.MultiProductEvidence.sub(
                                        product, sub.query(), sub));
                            } catch (SearchException e) {
                                subs.add(io.github.dkruempe.kb.search.MultiProductEvidence.failed(
                                        product, searchRequest.query(), e.code()));
                            }
                        }
                        aggregate = io.github.dkruempe.kb.search.MultiProductEvidence.aggregate(
                                result.answerable(), subs);
                        structured.put("multi_product", true);
                        structured.put("comparison", looksLikeComparison(searchRequest.query()));
                        structured.put("primary_answerable", result.answerable());
                        structured.put("sub_questions", subs.stream()
                                .map(KbToolCatalog::subQuestionMap).toList());
                        structured.put("sub_questions_covered", (long) aggregate.covered());
                        structured.put("sub_questions_with_hits", (long) aggregate.withHits());
                        structured.put("sub_questions_total", (long) aggregate.total());
                        // A partial answer is not a complete answer: the status
                        // names the gap and missing_sub_questions lists it.
                        structured.put("multi_product_complete", aggregate.complete());
                        structured.put("sub_questions_complete",
                                aggregate.subQuestions().stream()
                                        .allMatch(io.github.dkruempe.kb.search.MultiProductEvidence
                                                .SubEvidence::answerable));
                        structured.put("missing_sub_questions", aggregate.missingProducts());
                        if (!aggregate.complete()) {
                            // Partial evidence is never a full answer, whether the
                            // gap is in the primary result or in one product.
                            structured.put("answerability_status", aggregate.status());
                            structured.put("answerable", false);
                            structured.put("answerability_reason", aggregate.partial()
                                    ? "multi_product_partial" : "multi_product_insufficient");
                        } else {
                            structured.put("answerable", true);
                        }
                    }
                    // One unified follow-up list from every source (empty page,
                    // verdict, platform, product candidates, planner ambiguities,
                    // uncovered sub-questions). Duplicates and the same product
                    // hint twice are collapsed.
                    List<io.github.dkruempe.kb.search.FollowUps.FollowUp> followUps =
                            new ArrayList<>(
                                    io.github.dkruempe.kb.search.FollowUps.unifyStrings(suggestions));
                    if (aggregate != null) {
                        for (io.github.dkruempe.kb.search.MultiProductEvidence.SubEvidence sub
                                : aggregate.subQuestions()) {
                            if (sub.answerable()) {
                                continue;
                            }
                            if ("error".equals(sub.status())) {
                                followUps.add(new io.github.dkruempe.kb.search.FollowUps.FollowUp(
                                        io.github.dkruempe.kb.search.FollowUps.ACTION_SEARCH,
                                        "Sub-search for product=" + sub.product() + " failed ("
                                                + sub.reason() + "); retry or narrow the query."));
                            } else {
                                followUps.add(new io.github.dkruempe.kb.search.FollowUps.FollowUp(
                                        io.github.dkruempe.kb.search.FollowUps.ACTION_SET_PRODUCT,
                                        "No answerable evidence for product=" + sub.product()
                                                + "; search that product explicitly or provide"
                                                + " more context."));
                            }
                        }
                    }
                    if (plan != null && (!result.answerable() || result.hits().isEmpty()
                            || plan.products().size() > 1)) {
                        for (String ambiguity : plan.ambiguities()) {
                            // An explicit product answers the generic-Db2
                            // ambiguity; repeating it would be noise.
                            if (searchRequest.product() != null
                                    && ambiguity.startsWith("Generic Db2")) {
                                continue;
                            }
                            followUps.add(io.github.dkruempe.kb.search.FollowUps.classify(ambiguity));
                        }
                    }
                    followUps = io.github.dkruempe.kb.search.FollowUps.unify(followUps);
                    if (!followUps.isEmpty()) {
                        suggestions = io.github.dkruempe.kb.search.FollowUps.render(followUps);
                        structured.put("suggestions", suggestions);
                        structured.put("follow_ups",
                                io.github.dkruempe.kb.search.FollowUps.toMaps(followUps));
                    }
                    boolean effectiveAnswerable = Boolean.TRUE.equals(
                            structured.get("answerable"));
                    String text = "structured".equals(format)
                            ? searchSummaryText(result, zeroHitReason, suggestions,
                                    effectiveAnswerable, aggregate, conflictRows)
                            : searchText(result, zeroHitReason, suggestions, effectiveAnswerable,
                                    aggregate, brief, diagnostics, conflictRows);
                    return success(text, structured, format);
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
        properties.put("doc_id", property("integer", "Document id."));
        properties.put("chunk_id", property("integer",
                "Cited chunk id."));
        properties.put("lines", property("string",
                "Line range."));
        properties.put("section_ordinal", property("integer",
                "Section ordinal."));
        properties.put("include_neighbors", property("boolean",
                "Add neighbours."));
        properties.put("max_tokens", property("integer",
                "Soft text budget. The focus chunk is always returned complete.", 100, 20000, 2000));
        properties.put("hard_budget", booleanProperty(
                "Cut at budget.",
                false));
        properties.put("profile", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "brief|full.",
                "enum", List.of("brief", "full"),
                "default", "brief")));
        properties.put("format", new LinkedHashMap<>(Map.of(
                "type", "string",
                "enum", List.of("structured", "text", "both"),
                "default", "both")));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_get_document", schema(properties, List.of("doc_id")))
                .description("""
                        Return stored document text. A chunk read is COMPLETE. Pass exactly one selector: chunk_id, lines (no
                        overlap returns lines_out_of_range) or section_ordinal (unknown returns
                        available_section_ordinals). max_tokens is a SOFT budget: the focus chunk is
                        always complete. hard_budget=true cuts text, so citations may be partial. %s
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
                    if (malformedLong(args.get("doc_id"))
                            || malformedLong(args.get("chunk_id"))
                            || malformedInteger(args.get("section_ordinal"))
                            || malformedInteger(args.get("max_tokens"))) {
                        return error(INVALID_ARGUMENT,
                                "doc_id, chunk_id, section_ordinal and max_tokens must be integers");
                    }
                    Long docId = longArg(args, "doc_id");
                    if (docId == null) {
                        return error("doc_id is required");
                    }
                    Integer sectionOrdinal = intArgOrNull(args, "section_ordinal");
                    Long chunkId = longArg(args, "chunk_id");
                    String docProfile = stringArgOrDefault(args, "profile", "brief").strip()
                            .toLowerCase(Locale.ROOT);
                    if (!List.of("brief", "full").contains(docProfile)) {
                        return error(INVALID_ARGUMENT, "profile must be brief or full");
                    }
                    String docFormat = stringArgOrDefault(args, "format", "both").strip()
                            .toLowerCase(Locale.ROOT);
                    if (!List.of("structured", "text", "both").contains(docFormat)) {
                        return error(INVALID_ARGUMENT,
                                "format must be structured, text or both");
                    }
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
                    String profile = docProfile;
                    // "More from this section": the ordered remainder of the
                    // focus section plus its adjacent sections. Chunks already in
                    // this read are excluded, so the list is a real continuation.
                    Integer focusSection = detail.get().focusChunk() != null
                            ? sectionOrdinalOf(detail.get(), detail.get().focusChunk())
                            : sectionOrdinal;
                    java.util.Set<Long> returnedIds = new java.util.HashSet<>();
                    for (var section : detail.get().sections()) {
                        section.chunks().forEach(chunk -> returnedIds.add(chunk.id()));
                    }
                    detail.get().standaloneChunks().forEach(chunk -> returnedIds.add(chunk.id()));
                    DocumentService.SectionContext sectionContext = documentService.sectionContext(
                            docId, focusSection, returnedIds, 20);
                    if (sectionContext == null) {
                        sectionContext = DocumentService.SectionContext.EMPTY;
                    }
                    boolean focusedSelector = chunkId != null || lines != null;
                    Map<String, Object> structured = documentStructured(detail.get(),
                            "full".equals(profile), sectionContext, focusedSelector);
                    if (!sectionContext.alsoIn().isEmpty()) {
                        text = text + "\nMore in section "
                                + sectionContext.sectionOrdinal() + " (chunk_id): "
                                + sectionContext.alsoIn().stream().map(String::valueOf)
                                        .collect(Collectors.joining(", ")) + "\n";
                    }
                    if (!sectionContext.neighbours().isEmpty()) {
                        text = text + "Adjacent sections: "
                                + sectionContext.neighbours().stream()
                                        .map(section -> section.ordinal() + " ("
                                                + section.headingPath() + ")")
                                        .collect(Collectors.joining("; ")) + "\n";
                    }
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
                    if ("structured".equals(docFormat)) {
                        text = "Document " + detail.get().document().id() + " read: "
                                + detail.get().returnedChunks() + " chunk(s); "
                                + "see structuredContent for text and citations.";
                    }
                    return success(text, structured, docFormat);
                })
                .build();
    }

    /**
     * Read-only corpus browsing: document metadata only, never text. Callers
     * use {@code doc_id} with {@link #getDocumentTool()} to read a document.
     */
    private McpServerFeatures.SyncToolSpecification listDocumentsTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("source", property("string", "Optional source."));
        properties.put("product", property("string", "Optional product."));
        properties.put("lang", property("string", "Document language. Only en is indexed."));
        properties.put("status", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "Status filter.",
                "enum", List.of("ACTIVE", "PENDING", "FAILED", "DISABLED", "DELETED", "ALL"),
                "default", "ACTIVE")));
        properties.put("limit", property("integer", "Page size.", 1, 50, 20));
        properties.put("offset", property("integer",
                "Pass next_offset.", 0, 5000, 0));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_list_documents",
                schema(properties, List.of()))
                .description("""
                        List document metadata, ordered by title. Filters: source, product, lang,
                        status. Returns no text; read with kb_get_document. Page with next_offset.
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
                    if (malformedInteger(args.get("limit"))
                            || malformedInteger(args.get("offset"))) {
                        return error(INVALID_ARGUMENT,
                                "limit and offset must be integers");
                    }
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
        details.put("valid_section_range", error.minOrdinal() == null ? null
                : Map.of("min", error.minOrdinal(), "max", error.maxOrdinal()));
        // Stored ordinals are original document ordinals and may have gaps, so
        // the exact list is the actionable retry path.
        details.put("available_section_ordinals", error.availableOrdinals());
        return error("unknown_section", error.getMessage(), details);
    }

    private McpServerFeatures.SyncToolSpecification listSourcesTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("limit", property("integer", "Page size.", 1, 200, 50));
        properties.put("cursor", property("string",
                "Next cursor."));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_list_sources", schema(properties, List.of()))
                .description("""
                        List sources with counts, products and versions. Page with cursor=next_cursor.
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
                    if (malformedInteger(args.get("limit"))) {
                        return error(INVALID_ARGUMENT, "limit must be an integer");
                    }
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
                    Map<Long, List<String>> productsBySource = documents.findProductsBySource();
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
                        List<String> products = productsBySource.getOrDefault(source.id(), List.of());
                        if (!products.isEmpty()) {
                            text.append(", products: ").append(String.join(", ", products));
                        }
                        text.append(")\n");
                    }
                    if (nextCursor != null) {
                        text.append("Next cursor: ").append(nextCursor).append("\n");
                    }
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("sources", selected.stream()
                            .map(source -> sourceMap(source, chunksBySource, productsBySource))
                            .toList());
                    structured.put("returned", selected.size());
                    structured.put("total", all.size());
                    structured.put("next_cursor", nextCursor);
                    return success(text.toString(), structured);
                })
                .build();
    }

    private McpServerFeatures.SyncToolSpecification statsTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("detail", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "brief (default) returns documents, chunks, coverage, health and "
                        + "the corpus fingerprint; full adds stage/MCP timings, per-product query "
                        + "metrics, build provenance and the deprecated aliases.",
                "enum", List.of("brief", "full"),
                "default", "brief")));
        McpSchema.Tool tool = McpSchema.Tool.builder("kb_stats", schema(properties, List.of()))
                .description("""
                        Return corpus totals, embedding coverage, failed documents, answerability and
                        sources. detail=full adds stage timings, per-product metrics and provenance.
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
                    Map<String, Object> args = arguments(request);
                    String detail = stringArgOrDefault(args, "detail", "brief").strip()
                            .toLowerCase(Locale.ROOT);
                    if (!List.of("brief", "full").contains(detail)) {
                        return error("invalid_argument", "detail must be brief or full");
                    }
                    KbReadCache.CachedStats cached = readCache.stats();
                    StatsService.KbStats stats = cached.stats();
                    QueryLogRepository.AnswerabilityFillRate fillRate = cached.fillRate();
                    StatsService.OnlineMetrics online = stats.onlineMetrics();
                    StatsService.StageMetrics stages = online.stages();
                    Map<Long, Long> chunksBySource = cached.chunksBySource();
                    Map<Long, List<String>> productsBySource = documents.findProductsBySource();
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
                            .map(source -> sourceMap(source, chunksBySource, productsBySource))
                            .toList());
                    if (!chunksByKind.isEmpty()) {
                        structured.put("chunks_by_kind", chunksByKind);
                    }
                    structured.putAll(BuildInfo.asMap());
                    if (corpusFingerprint != null) {
                        structured.put("corpus_fingerprint", corpusFingerprint);
                    }
                    if ("brief".equals(detail)) {
                        Map<String, Object> brief = new LinkedHashMap<>();
                        for (String key : List.of("documents", "chunks", "indexed_chunks",
                                "embedded_vectors", "covered_chunks",
                                "embedding_coverage_ratio", "failed_documents",
                                "unresolved_skipped_items", "query_count", "answerable_rate",
                                "latency_p50_ms", "latency_p95_ms", "embedding_model",
                                "embedding_available", "derby_rev", "lucene_gen",
                                "corpus_fingerprint")) {
                            if (structured.containsKey(key)) {
                                brief.put(key, structured.get(key));
                            }
                        }
                        brief.put("sources", stats.sources().size());
                        String briefText = "Documents: " + stats.documents()
                                + ", chunks: " + stats.indexedChunks()
                                + ", embedding coverage: " + formatRate(
                                        stats.embeddingCoverageRatio())
                                + ", failed: " + stats.failedDocuments()
                                + ", sources: " + stats.sources().size()
                                + (corpusFingerprint == null ? ""
                                        : ", fingerprint: " + corpusFingerprint);
                        return success(briefText, brief);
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
                .description("""
                        Return readiness: Derby/Lucene consistency, embedding coverage, ANN
                        self-recall, ONNX self-test and index lag.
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
                    if (malformedLong(args.get("execution_id"))) {
                        return error(INVALID_ARGUMENT, "execution_id must be an integer");
                    }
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

    /**
     * Compact text for {@code format=structured}: the client reads the hit data
     * from structuredContent, so repeating every hit here would double the
     * payload. The verdict, the reason and the actionable suggestions stay so a
     * text-only log still explains a refusal.
     */
    private static List<Map<String, Object>> clusterMap(
            List<io.github.dkruempe.kb.search.EvidenceClusters.Cluster> evidenceClusters) {
        List<Map<String, Object>> clusters = new ArrayList<>();
        for (io.github.dkruempe.kb.search.EvidenceClusters.Cluster evidence : evidenceClusters) {
            Map<String, Object> cluster = new LinkedHashMap<>();
            cluster.put("key", evidence.key());
            cluster.put("doc_id", evidence.docId());
            putIfPresent(cluster, "product", evidence.product());
            putIfPresent(cluster, "version", evidence.version());
            cluster.put("heading_path", evidence.headingPath());
            cluster.put("chunk_ids", evidence.chunkIds());
            cluster.put("also_in", evidence.alsoIn());
            cluster.put("best_citation", evidence.bestCitation());
            cluster.put("support", evidence.support());
            // "conflict" stays the single metadata marker of the original
            // contract; "conflicts" is the additive list (metadata + value).
            io.github.dkruempe.kb.search.EvidenceClusters.Conflict metadata =
                    evidence.firstOfType("metadata");
            if (metadata != null) {
                Map<String, Object> legacy = new LinkedHashMap<>();
                legacy.put("type", metadata.type());
                legacy.put("with", metadata.with());
                legacy.put("reason", metadata.reason());
                cluster.put("conflict", legacy);
            }
            if (!evidence.conflicts().isEmpty()) {
                cluster.put("conflicts", evidence.conflicts().stream()
                        .map(KbToolCatalog::conflictMap).toList());
            }
            clusters.add(cluster);
        }
        return clusters;
    }

    /** Compact conflict row shared by clusters[] and the always-on summary. */
    private static Map<String, Object> conflictMap(
            io.github.dkruempe.kb.search.EvidenceClusters.Conflict conflict) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("type", conflict.type());
        putIfPresent(row, "entity", conflict.entity());
        putIfPresent(row, "value", conflict.value());
        row.put("with", conflict.with());
        if (!conflict.otherValues().isEmpty()) {
            row.put("other_values", conflict.otherValues());
        }
        row.put("context", conflict.context());
        row.put("reason", conflict.reason());
        row.put("resolved", false);
        return row;
    }

    /** Flat conflict summary across clusters; duplicates by exact row are dropped. */
    private static List<Map<String, Object>> conflictSummary(
            List<io.github.dkruempe.kb.search.EvidenceClusters.Cluster> evidenceClusters) {
        List<Map<String, Object>> rows = new ArrayList<>();
        Set<Map<String, Object>> seen = new LinkedHashSet<>();
        for (io.github.dkruempe.kb.search.EvidenceClusters.Cluster cluster : evidenceClusters) {
            for (io.github.dkruempe.kb.search.EvidenceClusters.Conflict conflict
                    : cluster.conflicts()) {
                Map<String, Object> row = conflictMap(conflict);
                if (seen.add(row)) {
                    rows.add(row);
                }
            }
        }
        return rows;
    }

    /** One short warning line for text renderers, or null when no conflict exists. */
    private static String conflictWarning(List<Map<String, Object>> conflicts) {
        if (conflicts == null || conflicts.isEmpty()) {
            return null;
        }
        Map<String, Object> first = conflicts.get(0);
        StringBuilder text = new StringBuilder("Evidence conflicts: ");
        text.append(conflicts.size()).append(" unresolved (");
        text.append(first.get("type"));
        Object entity = first.get("entity");
        if (entity != null) {
            text.append(" ").append(entity);
        }
        Object value = first.get("value");
        if (value != null) {
            text.append(" ").append(value);
        }
        Object otherValues = first.get("other_values");
        if (otherValues instanceof Map<?, ?> map && !map.isEmpty()) {
            text.append(" vs ")
                    .append(map.values().stream().map(String::valueOf)
                            .collect(Collectors.joining(", ")));
        }
        text.append("); verify with kb_get_document.\n");
        return text.toString();
    }

    private static Map<String, Object> planMap(
            io.github.dkruempe.kb.search.QueryPlanner.Plan plan, boolean brief) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("language", plan.language());
        map.put("products", plan.products());
        if (!plan.platforms().isEmpty()) {
            map.put("platforms", plan.platforms());
        }
        if (plan.db2Platform() != null) {
            map.put("db2_platform", plan.db2Platform());
        }
        if (!plan.versions().isEmpty()) {
            map.put("versions", plan.versions());
        }
        if (!plan.documentTypes().isEmpty()) {
            map.put("document_types", plan.documentTypes());
        }
        map.put("scope_strategy", plan.scopeStrategy());
        map.put("intents", plan.intents());
        if (!brief) {
            map.put("entities", plan.entities());
        }
        map.put("sub_questions", plan.subQuestions().stream()
                .map(sub -> Map.of("product", sub.product(), "query", sub.query()))
                .toList());
        map.put("ambiguities", plan.ambiguities());
        map.put("comparison", plan.comparison());
        return map;
    }

    private static Map<String, Object> subQuestionMap(
            io.github.dkruempe.kb.search.MultiProductEvidence.SubEvidence sub) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("product", sub.product());
        map.put("query", sub.query());
        map.put("answerable", sub.answerable());
        map.put("answerability_status", sub.status());
        map.put("answerability_reason", sub.reason());
        map.put("coverage", round4(sub.coverage()));
        map.put("hits", sub.references().stream().limit(3).map(reference -> {
            Map<String, Object> compact = new LinkedHashMap<>();
            compact.put("chunk_id", reference.chunkId());
            compact.put("doc_id", reference.docId());
            compact.put("title", reference.title());
            compact.put("heading_path", reference.headingPath());
            compact.put("citation", reference.citation());
            return compact;
        }).toList());
        return map;
    }

    private static boolean looksLikeComparison(String query) {
        String lower = query.toLowerCase(Locale.ROOT);
        return List.of(" vs ", " versus ", "difference", "differ", "compare",
                "comparison", "unterschied", "vergleich").stream().anyMatch(lower::contains);
    }

    private static String searchSummaryText(SearchResult result, String zeroHitReason,
            List<String> suggestions, boolean answerable,
            io.github.dkruempe.kb.search.MultiProductEvidence.Aggregate aggregate,
            List<Map<String, Object>> conflicts) {
        boolean partialMulti = aggregate != null && aggregate.partial();
        StringBuilder text = new StringBuilder();
        if (result.hits().isEmpty() && !partialMulti) {
            text.append("No matches for: ").append(result.query()).append("\n");
            if (zeroHitReason != null) {
                text.append("Reason: ").append(zeroHitReason).append("\n");
            }
        } else if (result.hits().isEmpty()) {
            text.append(multiProductSummary(aggregate));
        } else {
            if (!answerable) {
                text.append(NO_RELIABLE_MATCH).append("\n");
            }
            text.append("Matches: ").append(result.totalMatches())
                    .append(" (returned ").append(result.returned())
                    .append(" at offset ").append(result.offset()).append(")\n");
            if (partialMulti) {
                text.append(multiProductSummary(aggregate));
            }
        }
        String warning = conflictWarning(conflicts);
        if (warning != null) {
            text.append(warning);
        }
        if (!suggestions.isEmpty()) {
            text.append("Suggestions:\n");
            suggestions.forEach(suggestion -> text.append("- ").append(suggestion).append("\n"));
        }
        text.append(CITE);
        return text.toString();
    }

    private static String multiProductSummary(
            io.github.dkruempe.kb.search.MultiProductEvidence.Aggregate aggregate) {
        StringBuilder text = new StringBuilder();
        text.append("Partial multi-product evidence: ").append(aggregate.covered())
                .append(" of ").append(aggregate.total()).append(" products covered");
        if (!aggregate.primaryAnswerable()) {
            text.append(" (primary question not answerable)");
        }
        if (!aggregate.missingProducts().isEmpty()) {
            text.append(" (missing: ").append(String.join(", ", aggregate.missingProducts()))
                    .append(")");
        }
        text.append(".\n");
        return text.toString();
    }

    private static void appendMultiProductEvidence(StringBuilder text,
            io.github.dkruempe.kb.search.MultiProductEvidence.Aggregate aggregate) {
        if (aggregate == null) {
            return;
        }
        for (io.github.dkruempe.kb.search.MultiProductEvidence.SubEvidence sub
                : aggregate.subQuestions()) {
            if (sub.references().isEmpty()) {
                text.append("- ").append(sub.product()).append(": ")
                        .append("error".equals(sub.status()) ? "search failed (" + sub.reason() + ")"
                                : "no evidence (" + sub.reason() + ")")
                        .append("\n");
                continue;
            }
            for (io.github.dkruempe.kb.search.MultiProductEvidence.Reference reference
                    : sub.references()) {
                text.append("- ").append(sub.product()).append(": ")
                        .append(reference.title()).append(" ").append(reference.citation())
                        .append("\n");
            }
        }
    }

    private static String searchText(SearchResult result, String zeroHitReason,
            List<String> suggestions, boolean answerable,
            io.github.dkruempe.kb.search.MultiProductEvidence.Aggregate aggregate,
            boolean brief, boolean diagnostics, List<Map<String, Object>> conflicts) {
        boolean partialMulti = aggregate != null && aggregate.partial();
        if (result.hits().isEmpty()) {
            StringBuilder text = new StringBuilder();
            if (partialMulti) {
                text.append(multiProductSummary(aggregate));
                appendMultiProductEvidence(text, aggregate);
            } else {
                text.append("No matches for: ").append(result.query()).append("\n");
                if (zeroHitReason != null) {
                    text.append("Reason: ").append(zeroHitReason).append("\n");
                }
            }
            String warning = conflictWarning(conflicts);
            if (warning != null) {
                text.append(warning);
            }
            if (!suggestions.isEmpty()) {
                text.append("Suggestions:\n");
                suggestions.forEach(suggestion ->
                        text.append("- ").append(suggestion).append("\n"));
            }
            return text.toString();
        }
        StringBuilder text = new StringBuilder();
        if (!answerable) {
            text.append(NO_RELIABLE_MATCH).append("\n");
            if (!suggestions.isEmpty()) {
                text.append("Suggestions:\n");
                suggestions.forEach(suggestion -> text.append("- ").append(suggestion).append("\n"));
            }
            text.append("\n");
        } else if (partialMulti) {
            text.append(multiProductSummary(aggregate));
            appendMultiProductEvidence(text, aggregate);
        }
        text.append("Matches: ").append(result.totalMatches())
                .append(" (returned ").append(result.returned())
                .append(" at offset ").append(result.offset()).append(")\n");
        String warning = conflictWarning(conflicts);
        if (warning != null) {
            text.append(warning);
        }
        if (diagnostics) {
            text.append("Latency: ").append(result.timings().totalMs())
                    .append(" ms (server search core; excludes MCP transport)\n");
        }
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
            String originalQuery, boolean includeHighlights, boolean queryTruncated,
            boolean brief, boolean diagnostics) {
        Map<String, Object> root = new LinkedHashMap<>();
        // Echo the normalized, truncated forms that actually drove retrieval,
        // never the raw caller input (a 2400-character query would otherwise be
        // duplicated across the response).
        root.put("query", truncateQueryEcho(result.query()));
        if (!brief) {
            root.put("original_query", truncateQueryEcho(originalQuery));
        }
        // Expansion transparency matters when the query was actually expanded.
        if (!brief || !java.util.Objects.equals(result.query(), result.expandedQuery())) {
            root.put("expanded_query", truncateQueryEcho(result.expandedQuery()));
        }
        if (!brief) {
            root.put("query_truncated", queryTruncated);
            root.put("requested_mode", request.mode());
        }
        root.put("mode", result.mode());
        if (!brief) {
            root.put("passage_reranked", result.passageReranked());
        }
        String scoreKind = scoreKind(result.mode(), result.passageReranked());
        root.put("score_kind", scoreKind);
        if (!brief) {
            // Product-scoped heading boosts multiply the RRF value; say it once at
            // the root rather than repeating it on every hit.
            root.put("score_note", SCORE_KIND_PASSAGE_RERANK.equals(scoreKind)
                    ? "score is the passage-rerank sigmoid; compare it within this query. "
                            + "score_raw/score_boost are omitted because they describe the "
                            + "pre-rerank fusion."
                    : "score is boosted per product (IBM heading boost and opt-in table boost); "
                            + "compare score_raw within one query");
        }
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
        List<io.github.dkruempe.kb.search.MultiQueryPlanner.Variant> variants =
                searchService.plannedVariants(request.query(), request.product(), request.mode());
        if (!variants.isEmpty()) {
            List<String> executed = new ArrayList<>();
            executed.add(io.github.dkruempe.kb.search.MultiQueryPlanner.ORIGINAL);
            variants.forEach(variant -> executed.add(variant.id()));
            root.put("query_variants", List.copyOf(executed));
        }
        root.put("hits", result.hits().stream()
                .map(hit -> hitMap(hit, result.expandedQuery(), includeHighlights, scoreKind, brief))
                .toList());
        root.put("total_matches", result.totalMatches());
        if (!brief && diagnostics) {
            root.put("candidate_matches", result.candidateMatches());
        }
        root.put("returned", result.returned());
        root.put("offset", result.offset());
        root.put("next_offset", nextOffset(result));
        root.put("truncated", result.truncated());
        root.put("answerable", result.answerable());
        // Stable, branchable category. `answerable` stays the boolean alias so
        // existing clients keep working.
        root.put("answerability_status", result.answerabilityStatus());
        root.put("confidence", roundConfidence(result.confidence()));
        if (!brief) {
            root.put("coverage_v1", roundConfidence(result.coverageV1()));
            root.put("confidence_basis", result.confidenceBasis());
            // The headline number is the evidence confidence the gate reports; the
            // field exists so callers do not have to infer it from `confidence`.
            root.put("evidence_confidence", roundConfidence(result.confidence()));
            root.put("answerability_method", answerabilityMethod(result));
        }
        root.put("answerability_reason", result.answerabilityReason());
        if (result.calibrationDegraded()) {
            root.put("answerability_calibration_degraded", true);
        }
        // Effective scope is what retrieval actually applied (including auto
        // scope); `filters` above is the caller's request.
        putIfPresent(root, "effective_product", result.effectiveProduct());
        putIfPresent(root, "effective_version", result.effectiveVersion());
        putIfPresent(root, "scope_strategy", result.scopeStrategy());
        putIfPresent(root, "scope_reason", result.scopeReason());
        root.put("platform_ambiguous", platformAmbiguous(request, result));
        if (result.effectiveProduct() == null) {
            List<String> candidates = result.hits().stream()
                    .map(SearchHit::product)
                    .filter(product -> product != null && !product.isBlank())
                    .distinct()
                    .toList();
            if (candidates.size() > 1) {
                root.put("product_ambiguous", true);
                root.put("product_candidates", candidates);
            }
        }
        if (diagnostics) {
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
        }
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
     * An aliased {@code db2} effective scope intentionally covers both
     * platforms. Read the warning from the effective scope, not from the raw
     * request: with auto-scope the request has no product, yet the evidence can
     * still mix LUW and z/OS. An unscoped search that returns both platforms is
     * ambiguous too, so the caller is never left to read one manual as the
     * other.
     */
    private static boolean platformAmbiguous(SearchRequest request, SearchResult result) {
        if (result.hits().isEmpty()) {
            return false;
        }
        String effective = result.effectiveProduct();
        if (effective == null) {
            effective = request.product();
        }
        // Only an aliased (`db2`) or unscoped effective scope can legitimately
        // mix platforms. An explicit platform request must never be flagged.
        if (effective != null && !ProductScope.isDb2Alias(effective)) {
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
            String scoreKind, boolean brief) {
        Map<String, Object> map = new LinkedHashMap<>();
        // Numeric so it can be passed back as chunk_id without client coercion.
        map.put("id", hit.chunkId());
        map.put("doc_id", hit.docId());
        map.put("title", hit.title());
        if (!brief) {
            map.put("uri", hit.uri());
        }
        putIfPresent(map, "product", hit.product());
        putIfPresent(map, "version", hit.productVersion());
        if (!brief) {
            putIfPresent(map, "source_kind", hit.sourceKind());
            putIfPresent(map, "license_tag", hit.licenseTag());
            putIfPresent(map, "lang", hit.lang());
        }
        if (!brief) {
            map.put("score", hit.score());
            map.put("score_kind", scoreKind);
        }
        if (!brief && !SCORE_KIND_PASSAGE_RERANK.equals(scoreKind)) {
            // The heading boost multiplies the fused RRF value (IBM only), so a
            // final score of 1.8 and an unboosted 0.03 are not different scales.
            // score_raw is comparable within one query; score_boost explains the gap.
            map.put("score_raw", round4(hit.effectiveRawScore()));
            map.put("score_boost", round2(hit.scoreBoost()));
        }
        if (!brief && SCORE_KIND_VECTOR.equals(scoreKind)) {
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
        if (!brief) {
            map.put("keyword_rank", hit.keywordRank());
            map.put("vector_rank", hit.vectorRank());
            if (hit.tableRank() != null) {
                map.put("table_rank", hit.tableRank());
            }
        }
        // Multi-query provenance: which variant found the chunk, at what rank,
        // and whether several variants agreed. Absent on the single-query path.
        SearchHit.VariantProvenance provenance = hit.variantProvenance();
        if (provenance != null) {
            map.put("matched_variant", provenance.matchedVariant());
            map.put("matched_variants", provenance.variants());
            map.put("variant_ranks", provenance.ranks());
            map.put("multi_variant", provenance.agreement());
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
            Map<Long, Long> chunksBySource, Map<Long, List<String>> productsBySource) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", source.id());
        map.put("name", source.name());
        map.put("kind", source.kind().name());
        putIfPresent(map, "base_uri", UrlRedaction.safe(source.baseUri()));
        map.put("license_tag", source.licenseTag());
        map.put("enabled", source.enabled());
        map.put("documents", source.documentCount());
        map.put("chunks", chunksBySource.getOrDefault(source.id(), 0L));
        map.put("products", productsBySource.getOrDefault(source.id(), List.of()));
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

    /** Stored ordinal of the section a chunk belongs to, null for standalone chunks. */
    private static Integer sectionOrdinalOf(DocumentService.DocumentRead detail,
            io.github.dkruempe.kb.domain.ChunkRecord chunk) {
        if (chunk.sectionId() == null) {
            return null;
        }
        for (DocumentService.SectionDetail section : detail.sections()) {
            if (section.section() != null && section.section().id() == chunk.sectionId()
                    .longValue()) {
                return section.section().ordinal();
            }
        }
        return null;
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

    private static Map<String, Object> documentStructured(DocumentService.DocumentRead detail,
            boolean fullProfile, DocumentService.SectionContext sectionContext,
            boolean focusedSelector) {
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
        // Full, discoverable section list (independent of the read window). The
        // stored ordinal is the original document ordinal, so gaps are real.
        List<DocumentService.SectionInfo> overview = detail.sectionOverview();
        int briefLimit = focusedSelector ? 20 : 200;
        int overviewLimit = fullProfile ? overview.size() : Math.min(overview.size(), briefLimit);
        List<DocumentService.SectionInfo> visible = overview.subList(0, overviewLimit);
        root.put("section_overview", visible.stream().map(section -> {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("ordinal", section.ordinal());
            map.put("level", section.level());
            map.put("heading_path", section.headingPath());
            map.put("chunks", section.chunks());
            map.put("empty", section.empty());
            return map;
        }).toList());
        root.put("section_overview_truncated", overviewLimit < overview.size());
        root.put("available_section_ordinals",
                visible.stream().map(DocumentService.SectionInfo::ordinal).toList());
        if (!overview.isEmpty()) {
            root.put("valid_section_range", Map.of(
                    "min", overview.get(0).ordinal(),
                    "max", overview.get(overview.size() - 1).ordinal()));
        }
        if (!detail.standaloneChunks().isEmpty()) {
            root.put("standalone_chunks", detail.standaloneChunks().stream()
                    .map(KbToolCatalog::chunkMap).toList());
        }
        if (sectionContext != null && sectionContext.sectionOrdinal() != null) {
            root.put("also_in", sectionContext.alsoIn());
            root.put("section_chunk_count", sectionContext.sectionChunkCount());
            root.put("neighbour_sections", sectionContext.neighbours().stream().map(section -> {
                Map<String, Object> map = new LinkedHashMap<>();
                map.put("ordinal", section.ordinal());
                map.put("level", section.level());
                map.put("heading_path", section.headingPath());
                map.put("empty", section.empty());
                return map;
            }).toList());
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

    private McpServerFeatures.SyncToolSpecification answerTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("question", property("string", "English question. Required."));
        properties.put("top_k", property("integer", "Evidence passages to use (1-10).", 1, 10, 5));
        properties.put("product", property("string"));
        McpSchema.Tool tool = McpSchema.Tool.builder("kb_answer",
                schema(properties, List.of("question")))
                .description("""
                        Generate a citation-verified answer from retrieved evidence. Requires a
                        configured local provider. Every sentence must cite [doc:Lx-Ly] and every
                        number/identifier must occur in the cited chunk; otherwise the result is an
                        explicit INSUFFICIENT_EVIDENCE abstention with the evidence attached.
                        Read-only; the deterministic kb_search remains the fallback.
                        """)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(true)
                        .destructiveHint(false)
                        .idempotentHint(false)
                        .openWorldHint(true)
                        .build())
                .build();
        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = arguments(request);
                    String question = stringArg(args, "question");
                    if (question == null || question.isBlank()) {
                        return error(INVALID_ARGUMENT, "question is required");
                    }
                    if (malformedInteger(args.get("top_k"))) {
                        return error(INVALID_ARGUMENT, "top_k must be an integer");
                    }
                    io.github.dkruempe.kb.answer.AnswerService service = answerService.orElseThrow();
                    io.github.dkruempe.kb.answer.AnswerResult result = service.answer(question,
                            intArg(args, "top_k", 5), stringArg(args, "product"));
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("answerable", result.answerable());
                    structured.put("insufficient", result.insufficient());
                    structured.put("answer", result.answer());
                    structured.put("citations", result.citations());
                    structured.put("provider", result.provider());
                    putIfPresent(structured, "model", result.model());
                    structured.put("latency_ms", result.latencyMs());
                    Map<String, Object> verification = new LinkedHashMap<>();
                    verification.put("passed", result.verification().passed());
                    verification.put("citation_precision",
                            round4(result.verification().citationPrecision()));
                    verification.put("unsupported_sentences",
                            result.verification().unsupportedSentences());
                    verification.put("reasons", result.verification().reasons());
                    structured.put("verification", verification);
                    structured.put("evidence", result.evidence().stream().map(row -> {
                        Map<String, Object> evidence = new LinkedHashMap<>();
                        evidence.put("chunk_id", row.chunkId());
                        evidence.put("doc_id", row.docId());
                        evidence.put("title", row.title());
                        evidence.put("citation", row.citation());
                        return evidence;
                    }).toList());
                    String text = result.answer();
                    if (!result.citations().isEmpty()) {
                        text = text + "\n\nCitations: " + String.join(", ", result.citations());
                    }
                    return success(text, structured);
                })
                .build();
    }

    static McpSchema.CallToolResult success(String text, Map<String, Object> structured) {
        return success(text, structured, "both");
    }

    /**
     * Response format selected by the caller: {@code structured} keeps the text
     * to a compact summary, {@code text} drops structuredContent, {@code both}
     * returns both (legacy behaviour).
     */
    static McpSchema.CallToolResult success(String text, Map<String, Object> structured,
            String format) {
        boolean wantStructured = !"text".equals(format);
        McpSchema.CallToolResult.Builder builder = McpSchema.CallToolResult.builder()
                .isError(false)
                // The compact summary stays in content[] so text-only logs and
                // clients that ignore structuredContent still see the verdict.
                .textContent(List.of(text));
        if (wantStructured) {
            builder.structuredContent(structured);
        }
        return builder.build();
    }

    /**
     * The corpus is English-only, so a non-English document filter can only
     * return nothing. Rejecting it with the indexed languages beats an empty
     * page that looks like "no such document exists".
     */
    private static McpSchema.CallToolResult unsupportedLanguage(String lang) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("requested_language", lang);
        details.put("supported", List.of("en"));
        return error("unsupported_language", "No documents in lang='" + lang
                + "'. The corpus is English-only; use lang=en or omit the filter.", details);
    }

    static McpSchema.CallToolResult error(String message) {
        return error(INVALID_ARGUMENT, message);
    }

    /**
     * Structured tool error: one envelope for every code. {@code error} is the
     * stable branch key, {@code code} is kept as an alias for older clients,
     * the detail fields stay flattened at the root (backwards compatible) and
     * are also grouped under {@code details} so a client can read one object.
     */
    static McpSchema.CallToolResult error(String code, String message) {
        return error(code, message, Map.of());
    }

    static McpSchema.CallToolResult error(String code, String message,
            Map<String, Object> details) {
        Map<String, Object> structured = new LinkedHashMap<>();
        structured.put("error", code);
        structured.put("code", code);
        structured.put("message", message);
        structured.put("details", details);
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

    /** Type-only property where the name already explains the field. */
    static Map<String, Object> property(String type) {
        Map<String, Object> property = new LinkedHashMap<>();
        property.put("type", type);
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
        Long parsed = exactLong(value);
        if (parsed == null || parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE) {
            return null;
        }
        return parsed.intValue();
    }

    private static Long longArg(Map<String, Object> args, String key) {
        return exactLong(args.get(key));
    }

    private static boolean malformedInteger(Object value) {
        if (value == null) {
            return false;
        }
        Long parsed = exactLong(value);
        return parsed == null || parsed < Integer.MIN_VALUE || parsed > Integer.MAX_VALUE;
    }

    private static boolean malformedLong(Object value) {
        return value != null && exactLong(value) == null;
    }

    /**
     * Exact integral conversion shared by validation and argument parsing:
     * rejects booleans, containers, fractional/non-finite numbers, whitespace
     * strings and int/long overflow instead of truncating or defaulting.
     */
    private static Long exactLong(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof Number number) {
            try {
                java.math.BigDecimal decimal = new java.math.BigDecimal(number.toString());
                return decimal.toBigIntegerExact().longValueExact();
            } catch (NumberFormatException | ArithmeticException e) {
                return null;
            }
        }
        if (value instanceof String text) {
            if (!text.matches("-?\\d+")) {
                return null;
            }
            try {
                return Long.parseLong(text);
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return null;
    }

    private static void putIfPresent(Map<String, Object> map, String key, String value) {
        if (value != null && !value.isBlank()) {
            map.put(key, value);
        }
    }
}
