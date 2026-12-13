package io.github.dkruempe.kb.mcp;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

import com.fasterxml.jackson.annotation.JsonInclude;

import io.github.dkruempe.kb.admin.AdminAudit;
import io.github.dkruempe.kb.admin.AdminEvalService;
import io.github.dkruempe.kb.admin.AdminEvalSetService;
import io.github.dkruempe.kb.admin.OptimizerEligibility;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.eval.EvalQuestion;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import io.github.dkruempe.kb.eval.EvalTargetResolver;
import io.github.dkruempe.kb.search.ProductScope;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Admin-gated MCP surface for eval sets: list files and coverage, inspect one
 * set, and append a validated gold question to a runtime-local home set.
 *
 * <p>Read tools need {@code kb.admin.enabled} and {@code kb.admin.eval-enabled}.
 * The write tool additionally needs {@code kb.admin.eval-write-enabled} and a
 * non-blank MCP bearer token, so a token-less loopback instance never exposes a
 * write path. Bundled classpath sets stay read-only regardless of any home copy
 * the admin UI or optimizer materialised earlier.
 */
@Component
public class AdminEvalTools {

    private static final Pattern SAFE_SET_NAME = Pattern.compile("[A-Za-z0-9._-]+\\.ya?ml");

    private final Optional<AdminEvalService> evalService;
    private final Optional<AdminEvalSetService> evalSetService;
    private final EvalSetLoader loader;
    private final KbProperties properties;
    private final AdminAudit audit;
    private final EvalTargetResolver resolver;
    private final Optional<Path> homeEval;
    private final YAMLMapper yaml;

    public AdminEvalTools(Optional<AdminEvalService> evalService,
            Optional<AdminEvalSetService> evalSetService, EvalSetLoader loader,
            SourceRepository sources, DocumentRepository documents, KbProperties properties,
            AdminAudit audit) {
        this.evalService = evalService;
        this.evalSetService = evalSetService;
        this.loader = loader;
        this.properties = properties;
        this.audit = audit;
        this.resolver = new EvalTargetResolver(sources, documents);
        this.homeEval = evalSetService.map(AdminEvalSetService::directory);
        this.yaml = YAMLMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .changeDefaultPropertyInclusion(inclusion ->
                        inclusion.withValueInclusion(JsonInclude.Include.NON_NULL))
                .disable(tools.jackson.dataformat.yaml.YAMLWriteFeature.WRITE_DOC_START_MARKER)
                .build();
    }

    private boolean readEnabled() {
        return properties.getAdmin().isEnabled()
                && properties.getAdmin().isEvalEnabled()
                && evalService.isPresent();
    }

    private boolean writeEnabled() {
        String token = properties.getMcp().getToken();
        return readEnabled()
                && properties.getAdmin().isEvalWriteEnabled()
                && evalSetService.isPresent()
                && token != null
                && !token.isBlank();
    }

    /** Tools this surface contributes; empty when the eval flags are off. */
    public List<McpServerFeatures.SyncToolSpecification> toolSpecifications() {
        if (!readEnabled()) {
            return List.of();
        }
        List<McpServerFeatures.SyncToolSpecification> tools = new ArrayList<>();
        tools.add(evalSetsTool());
        tools.add(evalQuestionsTool());
        if (writeEnabled()) {
            tools.add(evalQuestionAddTool());
        }
        return List.copyOf(tools);
    }

    private McpServerFeatures.SyncToolSpecification evalSetsTool() {
        McpSchema.Tool tool = McpSchema.Tool.builder("kb_eval_sets",
                KbToolCatalog.schema(new LinkedHashMap<>(), List.of()))
                .title("List eval sets and product coverage (admin)")
                .description("""
                        Admin only. List the eval YAML files visible to this instance (home,
                        dev and bundled) and, for runnable sets, the tune/validate coverage per
                        product as OptimizerEligibility computes it. Read-only. Requires
                        kb.admin.enabled=true and kb.admin.eval-enabled=true.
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
                    AdminEvalService service = evalService.orElseThrow();
                    try {
                        List<AdminEvalService.EvalFile> files = service.files();
                        List<Map<String, Object>> rows = new ArrayList<>();
                        StringBuilder text = new StringBuilder("Eval sets: ")
                                .append(files.size()).append('\n');
                        for (AdminEvalService.EvalFile file : files) {
                            Map<String, Object> row = new LinkedHashMap<>();
                            row.put("name", file.name());
                            row.put("runnable", file.runnable());
                            List<Map<String, Object>> coverage = List.of();
                            if (file.runnable()) {
                                try {
                                    coverage = coverage(service.questions(file.name()));
                                } catch (IOException | RuntimeException e) {
                                    row.put("error", e.getMessage());
                                }
                            }
                            row.put("products", coverage);
                            rows.add(row);
                            text.append("- ").append(file.name())
                                    .append(file.runnable() ? " (runnable)" : " (probe-only)")
                                    .append('\n');
                            for (Map<String, Object> product : coverage) {
                                text.append("  - ").append(product.get("product"))
                                        .append(": total=").append(product.get("total"))
                                        .append(", tune=").append(product.get("tune"))
                                        .append(", validate=").append(product.get("validate"))
                                        .append(", eligible=").append(product.get("eligible"))
                                        .append(", exploratory=").append(product.get("exploratory"))
                                        .append('\n');
                            }
                        }
                        Map<String, Object> structured = new LinkedHashMap<>();
                        structured.put("files", rows);
                        return KbToolCatalog.success(text.toString(), structured);
                    } catch (IOException e) {
                        return KbToolCatalog.error("eval_read_failed",
                                "Could not list eval sets: " + e.getMessage());
                    }
                })
                .build();
    }

    private McpServerFeatures.SyncToolSpecification evalQuestionsTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("file", KbToolCatalog.property("string",
                "Eval set file name, e.g. questions-ibm.yaml. Must match "
                        + "[A-Za-z0-9._-]+.yaml; paths are rejected."));
        properties.put("product", KbToolCatalog.property("string",
                "Optional product filter, e.g. cics, db2 (both platforms) or spring-boot."));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_eval_questions",
                KbToolCatalog.schema(properties, List.of("file")))
                .title("List questions of one eval set (admin)")
                .description("""
                        Admin only. Return the questions of one eval set (home, dev or bundled;
                        bundled files are read in place, never copied) with id, question, source,
                        product, expected target, heading and terms, plus the product coverage.
                        Read-only. Requires kb.admin.enabled=true and kb.admin.eval-enabled=true.
                        Pass product to filter the list (the db2 alias covers both platforms).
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
                    AdminEvalService service = evalService.orElseThrow();
                    Map<String, Object> args = KbToolCatalog.arguments(request);
                    String file = KbToolCatalog.stringArg(args, "file");
                    if (file == null || file.isBlank()) {
                        return KbToolCatalog.error("file is required");
                    }
                    EvalQuestionSet set;
                    try {
                        set = service.questions(file);
                    } catch (IllegalArgumentException e) {
                        return KbToolCatalog.error("invalid_argument", e.getMessage());
                    } catch (IOException e) {
                        return KbToolCatalog.error("eval_read_failed",
                                "Could not read eval set: " + e.getMessage());
                    } catch (RuntimeException e) {
                        return KbToolCatalog.error("invalid_eval_set",
                                "Could not parse eval set: " + e.getMessage());
                    }
                    String product = blankToNull(KbToolCatalog.stringArg(args, "product"));
                    List<EvalQuestion> selected = product == null
                            ? set.questions()
                            : set.questions().stream()
                                    .filter(question -> question.product() != null
                                            && ProductScope.appliesToScope(
                                                    question.product(), product))
                                    .toList();
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("file", file);
                    structured.put("product", product == null
                            ? null : ProductScope.normalize(product));
                    structured.put("returned", selected.size());
                    structured.put("questions", selected.stream()
                            .map(AdminEvalTools::questionMap).toList());
                    structured.put("products", coverage(set));
                    if (product != null) {
                        structured.put("coverage", coverageMap(OptimizerEligibility.evaluate(
                                set.questions(), product, RankingOptimizationPolicy.defaults())));
                    }
                    StringBuilder text = new StringBuilder("Eval set: ").append(file)
                            .append(" (").append(selected.size()).append(" questions)\n");
                    for (EvalQuestion question : selected) {
                        text.append("- ").append(question.id()).append(": ")
                                .append(question.question()).append('\n');
                    }
                    return KbToolCatalog.success(text.toString(), structured);
                })
                .build();
    }

    private McpServerFeatures.SyncToolSpecification evalQuestionAddTool() {
        Map<String, Object> properties = new LinkedHashMap<>();
        properties.put("file", KbToolCatalog.property("string",
                "Target set under KB_HOME/eval, e.g. questions-cics-agent.yaml. Bundled "
                        + "classpath names are read-only; create a new name instead."));
        properties.put("id", KbToolCatalog.property("string",
                "Unique question id within the target set."));
        properties.put("question", KbToolCatalog.property("string",
                "English gold question."));
        properties.put("source", KbToolCatalog.property("string",
                "Source name from kb_list_sources, e.g. ibm-cics."));
        properties.put("external_id", KbToolCatalog.property("string",
                "Document external id. Pass exactly one of external_id or title_regex."));
        properties.put("title_regex", KbToolCatalog.property("string",
                "Case-insensitive title regex. Pass exactly one of external_id or title_regex; "
                        + "the add path requires exactly one matching active document."));
        properties.put("product", KbToolCatalog.property("string",
                "Optional product scope, e.g. cics, db2 or spring-boot."));
        properties.put("category", KbToolCatalog.property("string",
                "Optional category: identifier, en-natural, de-paraphrase, table, code, error, "
                        + "multi-page, syntax or heading. Defaults to en-natural."));
        properties.put("heading_contains", KbToolCatalog.property("string",
                "Optional section heading the gold answer must be in."));
        properties.put("must_contain_terms", KbToolCatalog.property("array",
                "Optional literal terms the matching chunk must contain."));
        properties.put("activate_via", KbToolCatalog.property("string",
                "Optional activation mode: lookup, identifier or cell."));

        McpSchema.Tool tool = McpSchema.Tool.builder("kb_eval_question_add",
                KbToolCatalog.schema(properties,
                        List.of("file", "id", "question", "source")))
                .title("Append a validated eval question (admin)")
                .description("""
                        Admin-only write. Append one gold question to a runtime-local set under
                        KB_HOME/eval. Bundled classpath names are always read-only
                        (bundled_name_read_only), even when a home copy exists; create a new set
                        name instead. The target must be a known source, the question id must be
                        unused in the home set, and exactly one active document must match the
                        external_id or title_regex. Existing content and comments are preserved;
                        the new question block is appended after the last list entry. Every add is
                        audited. Requires kb.admin.enabled=true, kb.admin.eval-enabled=true,
                        kb.admin.eval-write-enabled=true and a non-empty MCP token.
                        """)
                .annotations(McpSchema.ToolAnnotations.builder()
                        .readOnlyHint(false)
                        .destructiveHint(false)
                        .idempotentHint(false)
                        .openWorldHint(false)
                        .build())
                .build();

        return McpServerFeatures.SyncToolSpecification.builder()
                .tool(tool)
                .callHandler((exchange, request) -> {
                    if (!writeEnabled()) {
                        return KbToolCatalog.error("eval_write_disabled",
                                "Eval writes need kb.admin.eval-enabled, "
                                        + "kb.admin.eval-write-enabled and a non-empty MCP token.");
                    }
                    AdminEvalSetService setService = evalSetService.orElseThrow();
                    Map<String, Object> args = KbToolCatalog.arguments(request);
                    String file = KbToolCatalog.stringArg(args, "file");
                    if (file == null || !SAFE_SET_NAME.matcher(file.strip()).matches()
                            || file.contains("/") || file.contains("\\") || file.contains("..")) {
                        return KbToolCatalog.error("invalid_argument",
                                "file must match [A-Za-z0-9._-]+.yaml");
                    }
                    String safeFile = file.strip();
                    if (new ClassPathResource("eval/" + safeFile).exists()) {
                        return KbToolCatalog.error("bundled_name_read_only",
                                "Bundled eval sets are read-only: " + safeFile
                                        + ". Create a new set name for agent additions.");
                    }
                    EvalQuestion question;
                    try {
                        question = buildQuestion(args);
                    } catch (IllegalArgumentException e) {
                        return KbToolCatalog.error("invalid_argument", e.getMessage());
                    }
                    Path homeFile = homeEval.orElseThrow().resolve(safeFile);
                    String content = null;
                    if (Files.isRegularFile(homeFile)) {
                        EvalQuestionSet existing;
                        try {
                            content = Files.readString(homeFile);
                            existing = loader.load(homeFile);
                        } catch (IOException e) {
                            return KbToolCatalog.error("eval_read_failed",
                                    "Target set cannot be read: " + e.getMessage());
                        } catch (RuntimeException e) {
                            return KbToolCatalog.error("invalid_eval_set",
                                    "Target set cannot be read: " + e.getMessage());
                        }
                        // Friendly pre-check only; AdminEvalSetService.append rechecks
                        // under its lock, so a concurrent add cannot slip past.
                        boolean duplicate = existing.questions().stream()
                                .anyMatch(item -> item.id().equals(question.id()));
                        if (duplicate) {
                            return KbToolCatalog.error("duplicate_id",
                                    "Question id already exists in " + safeFile + ": "
                                            + question.id());
                        }
                    }
                    EvalTargetResolver.Resolution resolution;
                    try {
                        resolution = resolver.resolve(question, true);
                    } catch (RuntimeException e) {
                        return KbToolCatalog.error("eval_target_failed",
                                "Target lookup failed: " + e.getMessage());
                    }
                    if (!resolution.valid()) {
                        return KbToolCatalog.error("unresolved_target", resolution.reason());
                    }
                    try {
                        setService.append(safeFile, question.id(),
                                questionBlock(question, detectIndent(content == null ? "" : content)));
                    } catch (IllegalArgumentException e) {
                        return KbToolCatalog.error("invalid_argument", e.getMessage());
                    } catch (IOException e) {
                        return KbToolCatalog.error("eval_write_failed",
                                "Could not write eval set: " + e.getMessage());
                    }
                    audit.record("mcp-agent", "optimizer.eval.question.add",
                            safeFile + ":" + question.id(), "ADDED");
                    EvalQuestionSet saved;
                    try {
                        saved = loader.load(homeFile);
                    } catch (RuntimeException e) {
                        Map<String, Object> structured = new LinkedHashMap<>();
                        structured.put("file", safeFile);
                        structured.put("id", question.id());
                        structured.put("status", "ADDED");
                        structured.put("read_error", e.getMessage());
                        return KbToolCatalog.success("Added " + question.id() + " to "
                                + safeFile + " (coverage unavailable: "
                                + e.getMessage() + ").", structured);
                    }
                    Map<String, Object> structured = new LinkedHashMap<>();
                    structured.put("file", safeFile);
                    structured.put("id", question.id());
                    structured.put("status", "ADDED");
                    structured.put("products", coverage(saved));
                    Boolean eligible = null;
                    if (question.product() != null) {
                        OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                                saved.questions(), question.product(),
                                RankingOptimizationPolicy.defaults());
                        structured.put("coverage", coverageMap(coverage));
                        eligible = coverage.eligible();
                    }
                    structured.put("eligible", eligible);
                    return KbToolCatalog.success("Added " + question.id() + " to " + safeFile
                            + " (coverage updated).", structured);
                })
                .build();
    }

    private EvalQuestion buildQuestion(Map<String, Object> args) {
        String id = KbToolCatalog.stringArg(args, "id");
        String question = KbToolCatalog.stringArg(args, "question");
        String source = KbToolCatalog.stringArg(args, "source");
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException("id is required");
        }
        String categoryArg = blankToNull(KbToolCatalog.stringArg(args, "category"));
        return new EvalQuestion(
                id.strip(),
                question,
                categoryArg == null ? null : EvalQuestion.Category.from(categoryArg),
                source,
                KbToolCatalog.stringArg(args, "product"),
                blankToNull(KbToolCatalog.stringArg(args, "external_id")),
                blankToNull(KbToolCatalog.stringArg(args, "title_regex")),
                KbToolCatalog.stringArg(args, "heading_contains"),
                terms(args.get("must_contain_terms")),
                KbToolCatalog.stringArg(args, "activate_via"));
    }

    private static List<String> terms(Object raw) {
        if (raw == null) {
            return List.of();
        }
        if (!(raw instanceof List<?> list)) {
            throw new IllegalArgumentException("must_contain_terms must be an array of strings");
        }
        List<String> terms = new ArrayList<>();
        for (Object item : list) {
            if (item == null || item.toString().isBlank()) {
                continue;
            }
            terms.add(item.toString().strip());
        }
        return List.copyOf(terms);
    }

    /**
     * Leading-space count of the first list item under {@code questions:}.
     * Repository-style sets keep the marker at column 0; a set created by this
     * tool indents by default two spaces. Anything without a list item (a new
     * or empty set) also defaults to two.
     */
    static int detectIndent(String content) {
        if (content == null || content.isBlank()) {
            return 2;
        }
        boolean inQuestions = false;
        for (String line : content.split("\n", -1)) {
            if (line.isBlank()) {
                continue;
            }
            String stripped = line.stripLeading();
            if (!inQuestions) {
                inQuestions = stripped.startsWith("questions:");
                continue;
            }
            if (stripped.startsWith("#")) {
                continue;
            }
            if (stripped.startsWith("-")) {
                return line.length() - stripped.length();
            }
            return 2;
        }
        return 2;
    }

    /**
     * Serialises exactly one list entry and prefixes the whole block with
     * {@code indent} spaces so it nests under {@code questions:}. The caller's
     * existing text is never re-serialised, so comments and formatting survive.
     */
    private String questionBlock(EvalQuestion question, int indent) {
        String prefix = " ".repeat(Math.max(0, indent));
        String serialized = yaml.writeValueAsString(List.of(question)).stripTrailing();
        StringBuilder block = new StringBuilder();
        for (String line : serialized.split("\n", -1)) {
            block.append(prefix).append(line).append('\n');
        }
        return block.toString();
    }

    private static List<Map<String, Object>> coverage(EvalQuestionSet set) {
        return OptimizerEligibility.coverage(set, RankingOptimizationPolicy.defaults()).stream()
                .map(AdminEvalTools::coverageMap)
                .toList();
    }

    private static Map<String, Object> coverageMap(OptimizerEligibility.Coverage coverage) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("product", coverage.product());
        map.put("total", coverage.total());
        map.put("tune", coverage.tune());
        map.put("validate", coverage.validate());
        map.put("eligible", coverage.eligible());
        map.put("exploratory", coverage.exploratory());
        if (coverage.reason() != null) {
            map.put("reason", coverage.reason());
        }
        return map;
    }

    private static Map<String, Object> questionMap(EvalQuestion question) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("id", question.id());
        map.put("question", question.question());
        map.put("source", question.source());
        map.put("product", question.product());
        map.put("expected", question.expectedDescription());
        map.put("heading", question.headingContains());
        map.put("terms", question.mustContainTerms());
        return map;
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }
}
