package org.example.kb.mcp;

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

import org.example.kb.config.RuntimeStatus;
import org.example.kb.config.RuntimeStatusService;
import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.domain.SourceSummary;
import org.example.kb.index.IdentifierExtractor;
import org.example.kb.search.DocumentService;
import org.example.kb.search.SearchService;
import org.example.kb.search.StatsService;
import org.example.kb.search.ZeroHitDiagnosis;
import org.example.kb.store.SourceRepository;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.common.McpTransportContext;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.server.McpSyncServerExchange;
import io.modelcontextprotocol.spec.McpSchema;

/**
 * MCP tool surface. The server only returns evidence; the calling model writes
 * the answer. Every hit carries a stable [doc_id:Lx-Ly] citation.
 */
@Component
public class KbToolCatalog {

    private static final String CITE = "Cite every claim as [doc_id:Lx-Ly].";

    private final SearchService searchService;
    private final DocumentService documentService;
    private final StatsService statsService;
    private final SourceRepository sources;
    private final RuntimeStatusService runtimeStatus;
    private final Optional<AdminIngestService> adminIngest;

    public KbToolCatalog(SearchService searchService, DocumentService documentService,
            StatsService statsService, SourceRepository sources, RuntimeStatusService runtimeStatus,
            Optional<AdminIngestService> adminIngest) {
        this.searchService = searchService;
        this.documentService = documentService;
        this.statsService = statsService;
        this.sources = sources;
        this.runtimeStatus = runtimeStatus;
        this.adminIngest = adminIngest;
    }

    public List<McpServerFeatures.SyncToolSpecification> toolSpecifications() {
        List<McpServerFeatures.SyncToolSpecification> tools = new ArrayList<>(
                List.of(searchTool(), getDocumentTool(), listSourcesTool(), statsTool(), healthTool()));
        adminIngest.filter(AdminIngestService::isEnabled)
                .map(this::ingestTool)
                .ifPresent(tools::add);
        return List.copyOf(tools);
    }

    private McpServerFeatures.SyncToolSpecification searchTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("query", property("string", "Natural-language question or technical identifier."));
        properties.put("top_k", property("integer", "Maximum number of hits (1-20).", 1, 20, 8));
        properties.put("mode", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "keyword (BM25), hybrid (BM25+vector RRF) or vector. "
                        + "Falls back to keyword when no embedding model is installed.",
                "enum", List.of("keyword", "hybrid", "vector"),
                "default", "hybrid")));
        properties.put("product", property("string", "Optional product filter, e.g. db2, cics, spring-boot."));
        properties.put("lang", new LinkedHashMap<>(Map.of(
                "type", "string",
                "description", "Optional document language filter.",
                "enum", List.of("en", "de"))));
        properties.put("license_tag", property("string",
                "Optional license filter, e.g. APACHE2, IBM_INTERNAL, COMPANY_INTERNAL."));
        properties.put("max_snippet_tokens", property("integer", "Snippet budget per hit.", 40, 1000, 300));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_search", schema(properties, List.of("query")))
                .title("Search the local knowledge base")
                .description("""
                        Search the local technical knowledge base (handbooks, manuals, internal docs).
                        Returns ranked evidence passages with line ranges. %s
                        Start with one focused query; only call this tool again with a refined query if the
                        first result set is insufficient. Use kb_get_document to expand a promising hit.
                        """.formatted(CITE))
                .annotations(readOnlyAnnotations())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    Map<String, Object> args = arguments(request);
                    String query = stringArg(args, "query");
                    if (query == null || query.isBlank()) {
                        return error("query is required");
                    }
                    SearchRequest searchRequest = new SearchRequest(
                            query,
                            intArg(args, "top_k", 8),
                            stringArgOrDefault(args, "mode", "hybrid"),
                            stringArg(args, "product"),
                            stringArg(args, "lang"),
                            stringArg(args, "license_tag"),
                            intArg(args, "max_snippet_tokens", 300));
                    SearchResult result = searchService.search(searchRequest);
                    ZeroHitDiagnosis diagnosis = null;
                    Map<String, Object> structured = searchStructured(result, searchRequest, query);
                    if (result.hits().isEmpty()) {
                        diagnosis = ZeroHitDiagnosis.diagnose(
                                statsService.stats().documents(), searchRequest);
                        structured.put("zero_hit_reason", diagnosis.reason());
                        structured.put("suggestions", diagnosis.suggestions());
                    }
                    return success(searchText(result, diagnosis), structured);
                })
                .build();
    }

    private McpServerFeatures.SyncToolSpecification getDocumentTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("doc_id", property("integer", "Document id from a kb_search hit."));
        properties.put("section_ordinal", property("integer", "Optional section ordinal to narrow the result."));
        properties.put("max_tokens", property("integer", "Text budget for the returned document.", 100, 20000, 2000));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_get_document", schema(properties, List.of("doc_id")))
                .title("Read a knowledge base document")
                .description("""
                        Return the stored text of a document, with section headings and line ranges.
                        Use after kb_search to verify a statement before answering. %s
                        """.formatted(CITE))
                .annotations(readOnlyAnnotations())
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
                    int maxTokens = intArg(args, "max_tokens", 2000);
                    Optional<DocumentService.DocumentDetail> detail = documentService.get(
                            docId, sectionOrdinal, maxTokens);
                    if (detail.isEmpty()) {
                        return error("No document with id " + docId);
                    }
                    return success(documentText(detail.get()), documentStructured(detail.get()));
                })
                .build();
    }

    private McpServerFeatures.SyncToolSpecification listSourcesTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("limit", property("integer", "Maximum number of sources.", 1, 200, 50));
        properties.put("cursor", property("string",
                "Opaque cursor from a previous kb_list_sources response (next_cursor)."));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_list_sources", schema(properties, List.of()))
                .title("List knowledge base sources")
                .description("""
                        List configured sources, their product scope and document counts.
                        Results are ordered by source name and id. Pass next_cursor as cursor to
                        fetch the next page; next_cursor is null on the last page.
                        """)
                .annotations(readOnlyAnnotations())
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
                    List<SourceSummary> all = sources.findAllSummaries().stream()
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
                                .append(source.licenseTag()).append(")\n");
                    }
                    if (nextCursor != null) {
                        text.append("Next cursor: ").append(nextCursor).append("\n");
                    }
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("sources", selected.stream().map(KbToolCatalog::sourceMap).toList());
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
                .description("Return document, chunk, index and source statistics.")
                .annotations(readOnlyAnnotations())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    StatsService.KbStats stats = statsService.stats();
                    String text = """
                            Documents: %d
                            Chunks in Derby: %d
                            Chunks in Lucene: %d
                            Derby revision: %d
                            Lucene generation: %d
                            Indexed at: %s
                            Embeddings: %d (%s, available=%s)
                            Sources: %d
                            """.formatted(stats.documents(), stats.chunks(), stats.indexedChunks(),
                            stats.derbyRev(), stats.luceneGen(), stats.indexedAt(),
                            stats.embeddedChunks(), stats.embeddingModel(), stats.embeddingAvailable(),
                            stats.sources().size());
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("documents", stats.documents());
                    structured.put("chunks", stats.chunks());
                    structured.put("indexed_chunks", stats.indexedChunks());
                    structured.put("derby_rev", stats.derbyRev());
                    structured.put("lucene_gen", stats.luceneGen());
                    structured.put("indexed_at", stats.indexedAt().toString());
                    structured.put("query_count", stats.queryCount());
                    structured.put("embedded_chunks", stats.embeddedChunks());
                    structured.put("embedding_model", stats.embeddingModel());
                    structured.put("embedding_available", stats.embeddingAvailable());
                    structured.put("sources", stats.sources().stream().map(KbToolCatalog::sourceMap).toList());
                    return success(text, structured);
                })
                .build();
    }

    private McpServerFeatures.SyncToolSpecification healthTool() {
        McpSchema.Tool tool = McpSchema.Tool.builder("kb_health", schema(new LinkedHashMap<>(), List.of()))
                .title("Knowledge base runtime status")
                .description("""
                        Return whether the knowledge base is ready to answer: Derby and Lucene
                        consistency, index lag, reasons and the next step. Read-only; no query.
                        """)
                .annotations(readOnlyAnnotations())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    RuntimeStatus status = runtimeStatus.status();
                    StringBuilder text = new StringBuilder("Status: ")
                            .append(status.status().name()).append("\n");
                    if (status.reasons().isEmpty()) {
                        text.append("Reasons: none\n");
                    } else {
                        text.append("Reasons:\n");
                        status.reasons().forEach(reason -> text.append("- ").append(reason).append("\n"));
                    }
                    text.append("Next step: ").append(status.nextStep()).append("\n");
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("status", status.status().name());
                    structured.put("reasons", status.reasons());
                    structured.put("next_step", status.nextStep());
                    structured.put("details", status.details());
                    return success(text.toString(), structured);
                })
                .build();
    }

    /**
     * Admin-only, additive tool. Only reachable when an enabled
     * {@link AdminIngestService} exists; the server therefore omits it from
     * {@code tools/list} when {@code kb.admin.enabled=false}.
     */
    private McpServerFeatures.SyncToolSpecification ingestTool(AdminIngestService admin) {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("source", property("string",
                "Optional source name. Omit to ingest all enabled sources."));
        properties.put("full_rescan", booleanProperty(
                "Force a full rescan instead of the hash/conditional-GET fast path.", false));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_ingest", schema(properties, List.of()))
                .title("Start an ingest run (admin)")
                .description("""
                        Admin only. Start the ingest job asynchronously for all enabled sources or one
                        source and return its Spring Batch execution id. Ingest is additive: it fetches,
                        parses and indexes documents; it does not delete configured sources. Requires
                        kb.admin.enabled=true. Every call is audited (source, full_rescan, execution id).
                        """)
                .annotations(adminAnnotations())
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

    private static String searchText(SearchResult result, ZeroHitDiagnosis diagnosis) {
        if (result.hits().isEmpty()) {
            StringBuilder text = new StringBuilder("No matches for: ").append(result.query()).append("\n");
            if (diagnosis != null) {
                text.append("Reason: ").append(diagnosis.reason()).append("\n");
                text.append("Suggestions:\n");
                diagnosis.suggestions().forEach(suggestion ->
                        text.append("- ").append(suggestion).append("\n"));
            }
            return text.toString();
        }
        StringBuilder text = new StringBuilder();
        text.append("Matches: ").append(result.totalMatches())
                .append(" (returned ").append(result.returned()).append(")\n");
        int index = 1;
        for (SearchHit hit : result.hits()) {
            text.append("\n").append(index++).append(". ").append(hit.title())
                    .append(" ").append(hit.citation());
            if (hit.hasPages()) {
                text.append(" S. ").append(hit.pageRange());
            }
            text.append("\n");
            if (hit.headingPath() != null && !hit.headingPath().isBlank()) {
                text.append("   ").append(hit.headingPath()).append("\n");
            }
            text.append("   ").append(hit.snippet()).append("\n");
            text.append("   uri: ").append(hit.uri()).append("\n");
        }
        text.append("\n").append(CITE);
        return text.toString();
    }

    private static Map<String, Object> searchStructured(SearchResult result, SearchRequest request,
            String originalQuery) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("query", result.query());
        root.put("original_query", originalQuery);
        root.put("expanded_query", result.expandedQuery());
        root.put("requested_mode", request.mode());
        root.put("mode", result.mode());
        Map<String, Object> filters = new LinkedHashMap<>();
        filters.put("product", request.product());
        filters.put("lang", request.lang());
        filters.put("license_tag", request.licenseTag());
        root.put("filters", filters);
        root.put("matched_identifiers", List.copyOf(IdentifierExtractor.extractQuery(originalQuery)));
        root.put("hits", result.hits().stream()
                .map(hit -> hitMap(hit, result.expandedQuery()))
                .toList());
        root.put("total_matches", result.totalMatches());
        root.put("returned", result.returned());
        root.put("truncated", result.truncated());
        root.put("retrieved_at", result.retrievedAt().toString());
        return root;
    }

    private static Map<String, Object> hitMap(SearchHit hit, String query) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", Long.toString(hit.chunkId()));
        map.put("doc_id", hit.docId());
        map.put("title", hit.title());
        map.put("uri", hit.uri());
        putIfPresent(map, "product", hit.product());
        putIfPresent(map, "version", hit.productVersion());
        putIfPresent(map, "source_kind", hit.sourceKind());
        putIfPresent(map, "license_tag", hit.licenseTag());
        putIfPresent(map, "lang", hit.lang());
        map.put("score", hit.score());
        map.put("snippet", hit.snippet());
        map.put("heading_path", hit.headingPath());
        map.put("lines", Map.of("start", hit.lineStart(), "end", hit.lineEnd()));
        map.put("pages", pageRange(hit));
        map.put("citation", hit.citation());
        map.put("highlight_spans", highlightSpans(hit.snippet(), query));
        return map;
    }

    /**
     * Structured page range of a hit. Null when the source is not paginated, so
     * clients can distinguish "unknown" from a real page number.
     */
    private static Map<String, Object> pageRange(SearchHit hit) {
        if (!hit.hasPages()) {
            return null;
        }
        Map<String, Object> pages = new LinkedHashMap<>();
        pages.put("from", hit.pageFrom());
        pages.put("to", hit.pageTo());
        return pages;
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

    private static Map<String, Object> sourceMap(SourceSummary source) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", source.id());
        map.put("name", source.name());
        map.put("kind", source.kind().name());
        putIfPresent(map, "base_uri", source.baseUri());
        map.put("license_tag", source.licenseTag());
        map.put("enabled", source.enabled());
        map.put("documents", source.documentCount());
        if (source.lastSyncAt() != null) {
            map.put("last_sync_at", source.lastSyncAt().toString());
        }
        return map;
    }

    private static String documentText(DocumentService.DocumentDetail detail) {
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
        for (DocumentService.SectionDetail section : detail.sections()) {
            text.append("\n## [").append(section.section().ordinal()).append("] ")
                    .append(section.section().headingPath()).append("\n");
            for (var chunk : section.chunks()) {
                text.append("\n[L").append(chunk.lineStart()).append("-L").append(chunk.lineEnd()).append("]\n");
                text.append(chunk.text()).append("\n");
            }
        }
        text.append("\n").append(CITE);
        return text.toString();
    }

    private static Map<String, Object> documentStructured(DocumentService.DocumentDetail detail) {
        var document = detail.document();
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("doc_id", document.id());
        root.put("title", document.title());
        root.put("uri", document.uri());
        putIfPresent(root, "product", document.product());
        putIfPresent(root, "version", document.productVersion());
        putIfPresent(root, "lang", document.lang());
        putIfPresent(root, "license_tag", document.licenseTag());
        root.put("status", document.status().name());
        root.put("sections", detail.sections().stream().map(section -> {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("ordinal", section.section().ordinal());
            map.put("level", section.section().level());
            map.put("heading_path", section.section().headingPath());
            map.put("chunks", section.chunks().stream().map(chunk -> Map.of(
                    "chunk_id", chunk.id(),
                    "ordinal", chunk.ordinal(),
                    "lines", Map.of("start", chunk.lineStart(), "end", chunk.lineEnd()),
                    "text", chunk.text())).toList());
            return map;
        }).toList());
        return root;
    }

    private static McpSchema.ToolAnnotations readOnlyAnnotations() {
        return McpSchema.ToolAnnotations.builder()
                .readOnlyHint(true)
                .idempotentHint(true)
                .openWorldHint(false)
                .destructiveHint(false)
                .build();
    }

    /**
     * Ingest writes to Derby/Lucene and is not idempotent (each call starts a new
     * job execution). It is still non-destructive because it only adds/updates
     * documents. openWorldHint is true because connectors reach external systems.
     */
    private static McpSchema.ToolAnnotations adminAnnotations() {
        return McpSchema.ToolAnnotations.builder()
                .readOnlyHint(false)
                .idempotentHint(false)
                .openWorldHint(true)
                .destructiveHint(false)
                .build();
    }

    private static McpSchema.CallToolResult success(String text, Map<String, Object> structured) {
        return McpSchema.CallToolResult.builder()
                .textContent(List.of(text))
                .structuredContent(structured)
                .isError(false)
                .build();
    }

    private static McpSchema.CallToolResult error(String message) {
        return McpSchema.CallToolResult.builder()
                .textContent(List.of(message))
                .isError(true)
                .build();
    }

    private static Map<String, Object> arguments(McpSchema.CallToolRequest request) {
        return request.arguments() == null ? Map.of() : request.arguments();
    }

    private static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        schema.put("required", required);
        schema.put("additionalProperties", false);
        return schema;
    }

    private static Map<String, Object> property(String type, String description) {
        Map<String, Object> property = new LinkedHashMap<>();
        property.put("type", type);
        property.put("description", description);
        return property;
    }

    private static Map<String, Object> property(String type, String description, int min, int max, int defaultValue) {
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

    private static String stringArg(Map<String, Object> args, String key) {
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
