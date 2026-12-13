package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.admin.AdminAudit;
import io.github.dkruempe.kb.admin.AdminEvalService;
import io.github.dkruempe.kb.admin.AdminEvalSetService;
import io.github.dkruempe.kb.admin.AdminJobService;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.KbReadCache;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.dao.DataAccessResourceFailureException;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Contract of the admin-eval MCP surface: flag and token gates, read output,
 * validated home-set appends (comments preserved) and the checked-in manifest.
 */
class AdminEvalToolsTest {

    @TempDir
    Path home;

    private KbProperties properties;
    private SourceRepository sources;
    private DocumentRepository documents;
    private EvalSetLoader loader;
    private AdminAudit audit;
    private AdminEvalService evalService;
    private AdminEvalSetService evalSetService;
    private AdminEvalTools tools;

    @BeforeEach
    void setUp() {
        properties = new KbProperties();
        properties.setHome(home.toString());
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setEvalEnabled(true);
        properties.getMcp().setToken("test-token");
        sources = mock(SourceRepository.class);
        when(sources.findByName("docs")).thenReturn(Optional.of(new SourceRecord(
                1L, SourceKind.GIT_REPO, "docs", null, "APACHE2", "{}", true, null)));
        documents = mock(DocumentRepository.class);
        when(documents.findBySourceAndExternalId(1L, "docs/a.adoc"))
                .thenReturn(Optional.of(document(10L, "docs/a.adoc", "Locking Manual")));
        loader = new EvalSetLoader();
        audit = mock(AdminAudit.class);
        evalService = new AdminEvalService(properties, mock(AdminJobService.class), documents,
                loader);
        evalSetService = new AdminEvalSetService(properties);
        tools = new AdminEvalTools(Optional.of(evalService), Optional.of(evalSetService), loader,
                sources, documents, properties, audit);
    }

    @Test
    void disabledFlagsOmitTheWholeSurface() {
        properties.getAdmin().setEvalEnabled(false);

        assertThat(tools.toolSpecifications()).isEmpty();
    }

    @Test
    void evalFlagExposesTheReadPair() {
        assertThat(toolNames(tools.toolSpecifications()))
                .containsExactlyInAnyOrder("kb_eval_sets", "kb_eval_questions");
    }

    @Test
    void writeNeedsTheWriteFlagAndAToken() {
        properties.getAdmin().setEvalWriteEnabled(true);
        properties.getMcp().setToken("");
        assertThat(toolNames(tools.toolSpecifications())).hasSize(2);

        properties.getMcp().setToken("test-token");
        assertThat(toolNames(tools.toolSpecifications())).hasSize(3);
    }

    @Test
    void addHandlerRejectsWhenTheTokenDisappearsAfterRegistration() {
        properties.getAdmin().setEvalWriteEnabled(true);
        McpServerFeatures.SyncToolSpecification add = tools.toolSpecifications().stream()
                .filter(spec -> spec.tool().name().equals("kb_eval_question_add"))
                .findFirst().orElseThrow();
        properties.getMcp().setToken("");

        McpSchema.CallToolResult result = call(add, Map.of(
                "file", "agent.yaml", "id", "q1", "question", "What is it?",
                "source", "docs", "external_id", "docs/a.adoc"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "eval_write_disabled");
    }

    @Test
    void evalSetsReportsRunnableFilesAndProductCoverage() throws Exception {
        writeSet("agent.yaml", """
                version: 1
                questions:
                  - id: c1
                    question: "What is a COMMAREA?"
                    category: en-natural
                    source: docs
                    product: cics
                    external_id: docs/a.adoc
                  - id: c2
                    question: "How does CICS handle locks?"
                    category: en-natural
                    source: docs
                    product: cics
                    external_id: docs/a.adoc
                  - id: d1
                    question: "How do I build an image?"
                    category: en-natural
                    source: docs
                    product: docker
                    external_id: docs/a.adoc
                """);

        McpSchema.CallToolResult result = call("kb_eval_sets", Map.of());

        assertThat(result.isError()).isFalse();
        List<?> files = (List<?>) structured(result).get("files");
        Map<String, Object> agent = files.stream()
                .map(AdminEvalToolsTest::asMap)
                .filter(file -> file.get("name").equals("agent.yaml"))
                .findFirst().orElseThrow();
        assertThat(agent).containsEntry("runnable", true);
        assertThat((List<?>) agent.get("products"))
                .map(AdminEvalToolsTest::asMap)
                .anySatisfy(product -> assertThat(product)
                        .containsEntry("product", "cics")
                        .containsEntry("total", 2));
    }

    @Test
    void evalQuestionsFiltersByProductAndReportsCoverage() throws Exception {
        writeSet("agent.yaml", twoProductSet());

        McpSchema.CallToolResult result = call("kb_eval_questions",
                Map.of("file", "agent.yaml", "product", "cics"));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("file", "agent.yaml")
                .containsEntry("product", "cics")
                .containsEntry("returned", 2);
        assertThat((List<?>) structured.get("questions"))
                .allSatisfy(item -> assertThat(asMap(item)).containsEntry("product", "cics"));
        assertThat(asMap(structured.get("coverage")))
                .containsEntry("product", "cics")
                .containsEntry("total", 2);
    }

    @Test
    void evalQuestionsReturnsAStructuredErrorForAProbeOnlySet() {
        McpSchema.CallToolResult result = call("kb_eval_questions",
                Map.of("file", "answerability-negatives.yaml"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "invalid_eval_set");
    }

    @Test
    void addRespectsAnUnindentedHomeSet() throws Exception {
        properties.getAdmin().setEvalWriteEnabled(true);
        Path file = writeSet("agent.yaml", """
                version: 1
                questions:
                - id: q1
                  question: "What is a COMMAREA?"
                  category: en-natural
                  source: docs
                  product: cics
                  external_id: docs/a.adoc
                """);

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "agent.yaml", "id", "q2",
                "question", "How does CICS handle locks?",
                "source", "docs", "product", "cics",
                "external_id", "docs/a.adoc"));

        assertThat(result.isError()).as(text(result)).isFalse();
        assertThat(Files.readString(file)).contains("\n- id: \"q2\"");
        EvalQuestionSet saved = loader.load(file);
        assertThat(saved.questions()).extracting(question -> question.id())
                .containsExactly("q1", "q2");
    }

    @Test
    void concurrentAddsSerializeAndKeepBothQuestions() throws Exception {
        properties.getAdmin().setEvalWriteEnabled(true);
        McpServerFeatures.SyncToolSpecification add = spec("kb_eval_question_add");
        int count = 2;
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<McpSchema.CallToolResult>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                String id = "q" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return call(add, Map.of("file", "agent.yaml", "id", id,
                            "question", "Question " + id + "?", "source", "docs",
                            "external_id", "docs/a.adoc"));
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<McpSchema.CallToolResult> future : futures) {
                McpSchema.CallToolResult result = future.get(30, TimeUnit.SECONDS);
                assertThat(result.isError()).as(text(result)).isFalse();
            }
        } finally {
            pool.shutdownNow();
        }

        EvalQuestionSet saved = loader.load(home.resolve("eval/agent.yaml"));
        assertThat(saved.questions()).extracting(question -> question.id())
                .containsExactlyInAnyOrder("q0", "q1");
        verify(audit).record("mcp-agent", "optimizer.eval.question.add", "agent.yaml:q0",
                "ADDED");
        verify(audit).record("mcp-agent", "optimizer.eval.question.add", "agent.yaml:q1",
                "ADDED");
        verify(audit, times(2)).record(anyString(), anyString(), anyString(), anyString());
    }

    @Test
    void evalQuestionsRejectsATraversalName() {
        McpSchema.CallToolResult result = call("kb_eval_questions",
                Map.of("file", "../questions.yaml"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "invalid_argument");
    }

    @Test
    void addAppendsAfterTheLastEntryAndPreservesComments() throws Exception {
        properties.getAdmin().setEvalWriteEnabled(true);
        Path file = writeSet("agent.yaml", """
                # Produkt: CICS
                version: 1
                questions:
                  - id: q1
                    question: "What is a COMMAREA?"
                    category: en-natural
                    source: docs
                    product: cics
                    external_id: docs/a.adoc
                """);

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "agent.yaml",
                "id", "q2",
                "question", "How does CICS handle locks?",
                "source", "docs",
                "product", "cics",
                "external_id", "docs/a.adoc",
                "heading_contains", "Locking",
                "must_contain_terms", List.of("lock")));

        assertThat(result.isError()).as(text(result)).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsEntry("file", "agent.yaml")
                .containsEntry("id", "q2")
                .containsEntry("status", "ADDED");
        assertThat(asMap(structured.get("coverage"))).containsEntry("total", 2);

        String content = Files.readString(file);
        assertThat(content).contains("# Produkt: CICS").contains("id: \"q2\"")
                .contains("heading_contains: \"Locking\"").contains("must_contain_terms");
        EvalQuestionSet saved = loader.load(file);
        assertThat(saved.questions()).extracting(question -> question.id())
                .containsExactly("q1", "q2");
        verify(audit).record("mcp-agent", "optimizer.eval.question.add", "agent.yaml:q2",
                "ADDED");
    }

    @Test
    void addCreatesANewHomeSet() throws Exception {
        properties.getAdmin().setEvalWriteEnabled(true);

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "brand-new.yaml", "id", "q1", "question", "What is it?",
                "source", "docs", "external_id", "docs/a.adoc"));

        assertThat(result.isError()).as(text(result)).isFalse();
        String content = Files.readString(home.resolve("eval/brand-new.yaml"));
        assertThat(content).startsWith("version: 1\nquestions:\n  - id: \"q1\"");
        assertThat(structured(result).get("eligible")).isNull();
    }

    @Test
    void addListAndReadAgreeOnAYmlSuffix() throws Exception {
        properties.getAdmin().setEvalWriteEnabled(true);

        McpSchema.CallToolResult added = call("kb_eval_question_add", Map.of(
                "file", "agent-extra.yml", "id", "q1", "question", "What is it?",
                "source", "docs", "external_id", "docs/a.adoc"));
        assertThat(added.isError()).as(text(added)).isFalse();
        assertThat(structured(added)).containsEntry("file", "agent-extra.yml")
                .containsEntry("id", "q1")
                .containsEntry("status", "ADDED");
        assertThat(Files.readString(home.resolve("eval/agent-extra.yml")))
                .startsWith("version: 1\nquestions:\n  - id: \"q1\"");

        McpSchema.CallToolResult sets = call("kb_eval_sets", Map.of());
        assertThat(sets.isError()).as(text(sets)).isFalse();
        assertThat((List<?>) structured(sets).get("files"))
                .map(AdminEvalToolsTest::asMap)
                .anySatisfy(file -> assertThat(file)
                        .containsEntry("name", "agent-extra.yml")
                        .containsEntry("runnable", true));

        McpSchema.CallToolResult questions = call("kb_eval_questions",
                Map.of("file", "agent-extra.yml"));
        assertThat(questions.isError()).as(text(questions)).isFalse();
        assertThat((List<?>) structured(questions).get("questions"))
                .singleElement()
                .satisfies(question -> assertThat(asMap(question)).containsEntry("id", "q1"));
    }

    @Test
    void addRejectsABundledNameEvenWhenAHomeCopyExists() throws Exception {
        properties.getAdmin().setEvalWriteEnabled(true);
        writeSet("questions-ibm.yaml", twoProductSet());

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "questions-ibm.yaml", "id", "q9", "question", "What is it?",
                "source", "docs", "external_id", "docs/a.adoc"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "bundled_name_read_only");
        verifyNoAudit();
    }

    @Test
    void addRejectsADuplicateId() throws Exception {
        properties.getAdmin().setEvalWriteEnabled(true);
        writeSet("agent.yaml", twoProductSet());

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "agent.yaml", "id", "c1", "question", "What is it?",
                "source", "docs", "external_id", "docs/a.adoc"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "duplicate_id");
        verifyNoAudit();
    }

    @Test
    void addRejectsAnUnknownSource() {
        properties.getAdmin().setEvalWriteEnabled(true);
        when(sources.findByName("missing")).thenReturn(Optional.empty());

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "agent.yaml", "id", "q1", "question", "What is it?",
                "source", "missing", "external_id", "docs/a.adoc"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "unresolved_target");
        assertThat(String.valueOf(structured(result).get("message")))
                .contains("unknown source");
        verifyNoAudit();
    }

    @Test
    void addReportsATargetLookupFailureWithoutEscaping() {
        properties.getAdmin().setEvalWriteEnabled(true);
        when(documents.findBySourceAndExternalId(1L, "docs/a.adoc"))
                .thenThrow(new DataAccessResourceFailureException("database unavailable"));

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "agent.yaml", "id", "q1", "question", "What is it?",
                "source", "docs", "external_id", "docs/a.adoc"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "eval_target_failed");
        assertThat(String.valueOf(structured(result).get("message")))
                .contains("database unavailable");
        verifyNoAudit();
    }

    @Test
    void addRejectsAMultiMatchTitle() {
        properties.getAdmin().setEvalWriteEnabled(true);
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(10L, "a.adoc", "Locking Manual"),
                document(11L, "b.adoc", "Locking Guide")));

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "agent.yaml", "id", "q1", "question", "What is it?",
                "source", "docs", "title_regex", "Locking.*"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "unresolved_target");
        assertThat(String.valueOf(structured(result).get("message")))
                .contains("ambiguous title_regex");
    }

    @Test
    void addRejectsATraversalName() {
        properties.getAdmin().setEvalWriteEnabled(true);

        McpSchema.CallToolResult result = call("kb_eval_question_add", Map.of(
                "file", "../evil.yaml", "id", "q1", "question", "What is it?",
                "source", "docs", "external_id", "docs/a.adoc"));

        assertThat(result.isError()).isTrue();
        assertThat(structured(result)).containsEntry("code", "invalid_argument");
    }

    @Test
    void toolAnnotationsAndDescriptionsMatchThePolicy() {
        properties.getAdmin().setEvalWriteEnabled(true);
        Map<String, McpServerFeatures.SyncToolSpecification> byName = tools.toolSpecifications()
                .stream().collect(Collectors.toMap(spec -> spec.tool().name(), spec -> spec));

        for (String name : List.of("kb_eval_sets", "kb_eval_questions")) {
            McpSchema.ToolAnnotations annotations = byName.get(name).tool().annotations();
            assertThat(annotations.readOnlyHint()).as(name).isTrue();
            assertThat(annotations.destructiveHint()).as(name).isFalse();
            assertThat(annotations.idempotentHint()).as(name).isTrue();
            assertThat(annotations.openWorldHint()).as(name).isFalse();
        }
        McpSchema.ToolAnnotations add = byName.get("kb_eval_question_add").tool().annotations();
        assertThat(add.readOnlyHint()).isFalse();
        assertThat(add.destructiveHint()).isFalse();
        assertThat(add.idempotentHint()).isFalse();
        assertThat(add.openWorldHint()).isFalse();
        assertThat(byName.get("kb_eval_question_add").tool().description())
                .contains("kb.admin.eval-enabled", "kb.admin.eval-write-enabled")
                .contains("bundled_name_read_only");
    }

    @Test
    void checkedInManifestDeclaresTheAdminEvalSurface() throws Exception {
        properties.getAdmin().setEvalWriteEnabled(true);
        Map<String, McpServerFeatures.SyncToolSpecification> byName = tools.toolSpecifications()
                .stream().collect(Collectors.toMap(spec -> spec.tool().name(), spec -> spec));

        JsonNode manifest = new ObjectMapper()
                .readTree(Files.readAllBytes(Path.of("mcp-tools.json")));
        Map<String, JsonNode> declared = new HashMap<>();
        for (JsonNode tool : manifest.path("tools")) {
            if ("admin-eval".equals(tool.path("surface").asText())) {
                declared.put(tool.path("name").asText(), tool.path("annotations"));
            }
        }
        assertThat(declared.keySet()).containsExactlyInAnyOrderElementsOf(byName.keySet());
        for (Map.Entry<String, McpServerFeatures.SyncToolSpecification> entry : byName.entrySet()) {
            JsonNode annotations = declared.get(entry.getKey());
            assertThat(annotations).as(entry.getKey()).isNotNull();
            McpSchema.ToolAnnotations actual = entry.getValue().tool().annotations();
            assertThat(annotations.path("readOnlyHint").asBoolean())
                    .as(entry.getKey()).isEqualTo(actual.readOnlyHint());
            assertThat(annotations.path("destructiveHint").asBoolean())
                    .as(entry.getKey()).isEqualTo(actual.destructiveHint());
            assertThat(annotations.path("idempotentHint").asBoolean())
                    .as(entry.getKey()).isEqualTo(actual.idempotentHint());
            assertThat(annotations.path("openWorldHint").asBoolean())
                    .as(entry.getKey()).isEqualTo(actual.openWorldHint());
        }
    }

    @Test
    void surfaceMatrixIsSixSixEightNine() {
        KbProperties off = new KbProperties();
        off.setHome(home.toString());
        AdminEvalTools disabled = new AdminEvalTools(Optional.empty(), Optional.empty(), loader,
                sources, documents, off, audit);
        assertThat(catalog(off, Optional.of(disabled)).toolSpecifications()).hasSize(6);

        off.getAdmin().setEnabled(true);
        assertThat(catalog(off, Optional.of(disabled)).toolSpecifications()).hasSize(6);

        assertThat(catalog(properties, Optional.of(tools)).toolSpecifications()).hasSize(8);

        properties.getAdmin().setEvalWriteEnabled(true);
        assertThat(catalog(properties, Optional.of(tools)).toolSpecifications()).hasSize(9);
    }

    @Test
    void surfaceMatrixAddsIngestToEleven() {
        properties.getAdmin().setEvalWriteEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        AdminIngestService ingest = mock(AdminIngestService.class);
        when(ingest.isEnabled()).thenReturn(true);

        KbToolCatalog catalog = new KbToolCatalog(mock(SearchService.class),
                mock(DocumentService.class), mock(StatsService.class), mock(SourceRepository.class),
                mock(DocumentRepository.class), mock(RuntimeStatusService.class),
                Optional.of(ingest), Optional.of(tools), properties,
                new KbMetrics(new SimpleMeterRegistry()),
                new KbReadCache(mock(StatsService.class), mock(RuntimeStatusService.class),
                        mock(IndexStateRepository.class), mock(DocumentRepository.class), properties));

        assertThat(catalog.toolSpecifications()).hasSize(11);
    }

    private KbToolCatalog catalog(KbProperties props, Optional<AdminEvalTools> adminEval) {
        return new KbToolCatalog(mock(SearchService.class), mock(DocumentService.class),
                mock(StatsService.class), mock(SourceRepository.class),
                mock(DocumentRepository.class), mock(RuntimeStatusService.class),
                Optional.empty(), adminEval, props,
                new KbMetrics(new SimpleMeterRegistry()),
                new KbReadCache(mock(StatsService.class), mock(RuntimeStatusService.class),
                        mock(IndexStateRepository.class), mock(DocumentRepository.class), props));
    }

    private Path writeSet(String name, String content) throws Exception {
        Path eval = Files.createDirectories(home.resolve("eval"));
        Path file = eval.resolve(name);
        Files.writeString(file, content);
        return file;
    }

    private void verifyNoAudit() {
        verify(audit, org.mockito.Mockito.never()).record(anyString(), anyString(), anyString(),
                anyString());
    }

    private static String twoProductSet() {
        return """
                version: 1
                questions:
                  - id: c1
                    question: "What is a COMMAREA?"
                    category: en-natural
                    source: docs
                    product: cics
                    external_id: docs/a.adoc
                  - id: c2
                    question: "How does CICS handle locks?"
                    category: en-natural
                    source: docs
                    product: cics
                    external_id: docs/a.adoc
                  - id: d1
                    question: "How do I build an image?"
                    category: en-natural
                    source: docs
                    product: docker
                    external_id: docs/a.adoc
                """;
    }

    private static DocumentRecord document(long id, String externalId, String title) {
        return new DocumentRecord(id, 1L, externalId, "uri", title, "product", "1.0", "en",
                "text/asciidoc", "APACHE2", "hash", null, null, null, 1L,
                DocumentStatus.ACTIVE, Instant.EPOCH, Instant.EPOCH);
    }

    private static Set<String> toolNames(
            List<McpServerFeatures.SyncToolSpecification> specifications) {
        return specifications.stream()
                .map(spec -> spec.tool().name())
                .collect(Collectors.toSet());
    }

    private McpSchema.CallToolResult call(String name, Map<String, Object> arguments) {
        return call(spec(name), arguments);
    }

    private static McpSchema.CallToolResult call(McpServerFeatures.SyncToolSpecification spec,
            Map<String, Object> arguments) {
        return spec.callHandler().apply(null,
                new McpSchema.CallToolRequest(spec.tool().name(), arguments, null));
    }

    private McpServerFeatures.SyncToolSpecification spec(String name) {
        return tools.toolSpecifications().stream()
                .filter(spec -> spec.tool().name().equals(name))
                .findFirst().orElseThrow();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(McpSchema.CallToolResult result) {
        assertThat(result.structuredContent()).isInstanceOf(Map.class);
        return (Map<String, Object>) result.structuredContent();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object value) {
        return (Map<String, Object>) value;
    }

    private static String text(McpSchema.CallToolResult result) {
        return result.content().stream()
                .filter(McpSchema.TextContent.class::isInstance)
                .map(McpSchema.TextContent.class::cast)
                .map(McpSchema.TextContent::text)
                .collect(Collectors.joining("\n"));
    }
}
