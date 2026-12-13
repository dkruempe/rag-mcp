package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.search.KbReadCache;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.mockito.ArgumentCaptor;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.launch.JobExecutionAlreadyRunningException;
import org.springframework.batch.core.repository.JobRepository;

import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Security contract of the admin-only {@code kb_ingest} tool: absent by default,
 * launched with unique parameters when enabled, non-read-only annotations and
 * no exception details on the MCP wire.
 */
class AdminIngestToolTest {

    private KbProperties properties;
    private JobLauncher jobLauncher;
    private Job ingestJob;
    private JobExplorer jobExplorer;
    private JobRepository jobRepository;
    private SourceRepository sources;
    private AdminIngestService adminIngest;

    @BeforeEach
    void setUp() {
        properties = new KbProperties();
        jobLauncher = mock(JobLauncher.class);
        ingestJob = mock(Job.class);
        when(ingestJob.getName()).thenReturn("ingestJob");
        jobExplorer = mock(JobExplorer.class);
        jobRepository = mock(JobRepository.class);
        sources = mock(SourceRepository.class);
        when(sources.findByName(anyString())).thenAnswer(invocation -> Optional.of(
                new SourceRecord(1L, SourceKind.HTML_DIR, invocation.getArgument(0), null,
                        "APACHE2", "{}", true, null)));
        adminIngest = new AdminIngestService(jobLauncher, ingestJob, jobExplorer, jobRepository,
                sources, properties);
    }

    @Test
    void disabledByDefaultOmitsToolAndRejectsLaunch() {
        assertThat(properties.getAdmin().isEnabled()).isFalse();
        assertThat(properties.getAdmin().isIngestEnabled()).isFalse();
        KbToolCatalog catalog = catalog(Optional.of(adminIngest));

        assertThat(toolNames(catalog)).doesNotContain("kb_ingest", "kb_ingest_status");
        assertThat(toolNames(catalog)).containsExactlyInAnyOrder(
                "kb_search", "kb_get_document", "kb_list_documents", "kb_list_sources",
                "kb_stats", "kb_health");

        assertThatThrownBy(() -> adminIngest.launch("db2", false, "127.0.0.1"))
                .isInstanceOf(AdminIngestException.class)
                .hasMessageContaining("admin disabled");
        verifyNoInteractions(jobLauncher);
    }

    @Test
    void adminWithoutIngestFlagKeepsTheReadOnlySurface() {
        properties.getAdmin().setEnabled(true);

        KbToolCatalog catalog = catalog(Optional.of(adminIngest));

        assertThat(catalog.toolSpecifications()).hasSize(6);
        assertThat(toolNames(catalog)).doesNotContain("kb_ingest", "kb_ingest_status");
        // The admin subsystem itself is still on; only the MCP ingest pair is gated.
        assertThat(adminIngest.isEnabled()).isTrue();
    }

    @Test
    void bothFlagsExposeTheIngestPair() {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);

        KbToolCatalog catalog = catalog(Optional.of(adminIngest));

        assertThat(catalog.toolSpecifications()).hasSize(8);
        assertThat(toolNames(catalog)).contains("kb_ingest", "kb_ingest_status");
    }

    @Test
    void missingAdminServiceAlsoOmitsTool() {
        assertThat(toolNames(catalog(Optional.empty()))).doesNotContain("kb_ingest");
    }

    @Test
    void enabledRegistersToolLaunchesJobAndReturnsExecutionId() throws Exception {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        KbToolCatalog catalog = catalog(Optional.of(adminIngest));
        assertThat(toolNames(catalog)).contains("kb_ingest");
        when(jobLauncher.run(any(Job.class), any(JobParameters.class)))
                .thenAnswer(invocation -> new JobExecution(77L, new JobInstance(77L, "ingestJob"), invocation.getArgument(1)));

        McpSchema.CallToolResult result = call(catalog, "kb_ingest",
                Map.of("source", "ibm-db2", "full_rescan", true));

        assertThat(result.isError()).isFalse();
        Map<String, Object> structured = structured(result);
        assertThat(structured).containsOnlyKeys("executionId", "status", "source");
        assertThat(structured.get("executionId")).isEqualTo(77L);
        assertThat(structured.get("status")).isEqualTo("STARTED");
        assertThat(structured.get("source")).isEqualTo("ibm-db2");

        ArgumentCaptor<JobParameters> parameters = ArgumentCaptor.forClass(JobParameters.class);
        verify(jobLauncher).run(eq(ingestJob), parameters.capture());
        JobParameters captured = parameters.getValue();
        assertThat(captured.getString("source")).isEqualTo("ibm-db2");
        assertThat(captured.getString("fullRescan")).isEqualTo("true");
        assertThat(captured.getLong("run.id")).isNotNull();
        verify(sources).findByName("ibm-db2");
    }

    @Test
    void rejectsLaunchWhileAnotherIngestIsRunning() {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        when(jobExplorer.findRunningJobExecutions("ingestJob"))
                .thenReturn(Set.of(mock(JobExecution.class)));
        KbToolCatalog catalog = catalog(Optional.of(adminIngest));

        assertThatThrownBy(() -> adminIngest.launch(null, false, "127.0.0.1"))
                .isInstanceOf(AdminIngestException.class)
                .hasMessageContaining("already running");

        McpSchema.CallToolResult result = call(catalog, "kb_ingest", Map.of());
        assertThat(result.isError()).isTrue();
        assertThat(text(result)).contains("already running");
        verifyNoInteractions(jobLauncher);
    }

    @Test
    void staleExecutionFromPreviousProcessDoesNotBlockLaunch() throws Exception {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        JobExecution stale = new JobExecution(99L, new JobInstance(99L, "ingestJob"), new JobParameters());
        stale.setStatus(BatchStatus.STARTED);
        stale.setStartTime(LocalDateTime.now().minusHours(1));
        // First call: the orphaned row. Second call, after recovery: nothing runs.
        when(jobExplorer.findRunningJobExecutions("ingestJob"))
                .thenReturn(Set.of(stale), Set.of());
        when(jobLauncher.run(any(Job.class), any(JobParameters.class)))
                .thenAnswer(invocation -> new JobExecution(100L, new JobInstance(100L, "ingestJob"), invocation.getArgument(1)));

        AdminIngestService.IngestLaunch launch = adminIngest.launch("ibm-cics", false, "127.0.0.1");

        assertThat(launch.executionId()).isEqualTo(100L);
        assertThat(stale.getStatus()).isEqualTo(BatchStatus.FAILED);
        verify(jobRepository).update(stale);
        verify(jobLauncher).run(eq(ingestJob), any(JobParameters.class));
    }

    @Test
    void recoveryLeavesAnExecutionStartedByThisProcessAlone() {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        JobExecution live = new JobExecution(98L, new JobInstance(98L, "ingestJob"), new JobParameters());
        live.setStatus(BatchStatus.STARTED);
        live.setStartTime(LocalDateTime.now());
        when(jobExplorer.findRunningJobExecutions("ingestJob")).thenReturn(Set.of(live));

        assertThat(adminIngest.recoverStaleExecutions()).isZero();
        assertThat(live.getStatus()).isEqualTo(BatchStatus.STARTED);
        verifyNoInteractions(jobRepository);
    }

    @Test
    void rejectsUnknownSourceWithoutLaunching() {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        when(sources.findByName("missing")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> adminIngest.launch("missing", false, "127.0.0.1"))
                .isInstanceOf(AdminIngestException.class)
                .hasMessage("Unknown source: missing");
        verifyNoInteractions(jobLauncher);
    }

    @Test
    void defaultsToAllSourcesIncrementalAndUniqueRunIds() throws Exception {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        KbToolCatalog catalog = catalog(Optional.of(adminIngest));
        when(jobLauncher.run(any(Job.class), any(JobParameters.class)))
                .thenAnswer(invocation -> new JobExecution(1L, new JobInstance(1L, "ingestJob"), invocation.getArgument(1)));

        McpSchema.CallToolResult first = call(catalog, "kb_ingest", Map.of());
        assertThat(first.isError()).isFalse();
        assertThat(structured(first).get("source")).isNull();

        call(catalog, "kb_ingest", Map.of());

        ArgumentCaptor<JobParameters> parameters = ArgumentCaptor.forClass(JobParameters.class);
        verify(jobLauncher, times(2)).run(eq(ingestJob), parameters.capture());
        JobParameters firstParameters = parameters.getAllValues().get(0);
        JobParameters secondParameters = parameters.getAllValues().get(1);
        assertThat(firstParameters.getString("source")).isEmpty();
        assertThat(firstParameters.getString("fullRescan")).isEqualTo("false");
        assertThat(firstParameters.getLong("run.id"))
                .isNotEqualTo(secondParameters.getLong("run.id"));
    }

    @Test
    void checkedInManifestMatchesCatalogAnnotations() throws Exception {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        KbToolCatalog catalog = catalog(Optional.of(adminIngest));

        JsonNode manifest = new ObjectMapper()
                .readTree(Files.readAllBytes(Path.of("mcp-tools.json")));
        Map<String, JsonNode> byName = new HashMap<>();
        for (JsonNode tool : manifest.path("tools")) {
            // The admin-eval surface is owned by AdminEvalToolsTest; this
            // catalog is the admin+ingest surface only.
            if ("admin-eval".equals(tool.path("surface").asText())) {
                continue;
            }
            byName.put(tool.path("name").asText(), tool.path("annotations"));
        }

        assertThat(byName.keySet()).containsExactlyInAnyOrderElementsOf(toolNames(catalog));
        for (McpServerFeatures.SyncToolSpecification spec : catalog.toolSpecifications()) {
            McpSchema.ToolAnnotations annotations = spec.tool().annotations();
            JsonNode declared = byName.get(spec.tool().name());
            assertThat(declared).as(spec.tool().name()).isNotNull();
            for (String hint : List.of("readOnlyHint", "destructiveHint", "idempotentHint",
                    "openWorldHint")) {
                assertThat(declared.path(hint).isBoolean())
                        .as("%s.%s must be an explicit boolean", spec.tool().name(), hint)
                        .isTrue();
            }
            assertThat(declared.path("readOnlyHint").asBoolean())
                    .as(spec.tool().name()).isEqualTo(annotations.readOnlyHint());
            assertThat(declared.path("destructiveHint").asBoolean())
                    .as(spec.tool().name()).isEqualTo(annotations.destructiveHint());
            assertThat(declared.path("idempotentHint").asBoolean())
                    .as(spec.tool().name()).isEqualTo(annotations.idempotentHint());
            assertThat(declared.path("openWorldHint").asBoolean())
                    .as(spec.tool().name()).isEqualTo(annotations.openWorldHint());
        }
    }

    @Test
    void ingestIsWriteOnlyWhileReadToolsStayReadOnly() {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        KbToolCatalog catalog = catalog(Optional.of(adminIngest));

        McpSchema.ToolAnnotations ingest = spec(catalog, "kb_ingest").tool().annotations();
        assertThat(ingest.readOnlyHint()).isFalse();
        assertThat(ingest.idempotentHint()).isFalse();
        assertThat(ingest.destructiveHint()).isFalse();
        assertThat(ingest.openWorldHint()).isTrue();

        for (McpServerFeatures.SyncToolSpecification spec : catalog.toolSpecifications()) {
            if (spec.tool().name().equals("kb_ingest")) {
                continue;
            }
            McpSchema.ToolAnnotations annotations = spec.tool().annotations();
            assertThat(annotations.readOnlyHint()).as(spec.tool().name()).isTrue();
            boolean volatilePayload = java.util.Set.of("kb_search", "kb_stats", "kb_health")
                    .contains(spec.tool().name());
            assertThat(annotations.idempotentHint()).as(spec.tool().name())
                    .isEqualTo(!volatilePayload);
            assertThat(annotations.destructiveHint()).as(spec.tool().name()).isFalse();
            assertThat(annotations.openWorldHint()).as(spec.tool().name()).isFalse();
        }
    }

    @Test
    void launchFailureReturnsGenericErrorWithoutExceptionDetails() throws Exception {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        KbToolCatalog catalog = catalog(Optional.of(adminIngest));
        when(jobLauncher.run(any(Job.class), any(JobParameters.class)))
                .thenThrow(new JobExecutionAlreadyRunningException(
                        "token=secret-value /home/user/private"));

        McpSchema.CallToolResult result = call(catalog, "kb_ingest", Map.of("source", "db2"));

        assertThat(result.isError()).isTrue();
        String text = text(result);
        assertThat(text).contains("could not be started");
        assertThat(text).doesNotContain("secret-value").doesNotContain("/home/user/private");
        // Structured errors carry only a code and a generic message; the
        // exception text must never leak into either channel.
        assertThat(result.structuredContent()).isNotNull();
        assertThat(String.valueOf(result.structuredContent()))
                .contains("invalid_argument")
                .doesNotContain("secret-value")
                .doesNotContain("/home/user/private");
    }

    @Test
    void sourceValidationRejectsControlCharactersAndLongNames() {
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setIngestEnabled(true);
        KbToolCatalog catalog = catalog(Optional.of(adminIngest));

        assertThat(call(catalog, "kb_ingest", Map.of("source", "db2\ninjected")).isError()).isTrue();
        assertThat(call(catalog, "kb_ingest", Map.of("source", "x".repeat(201))).isError()).isTrue();
        verifyNoInteractions(jobLauncher);
    }

    private KbToolCatalog catalog(Optional<AdminIngestService> adminIngest) {
        return new KbToolCatalog(mock(SearchService.class), mock(DocumentService.class),
                mock(StatsService.class), mock(SourceRepository.class),
                mock(DocumentRepository.class), mock(RuntimeStatusService.class), adminIngest,
                Optional.empty(), properties, new KbMetrics(new SimpleMeterRegistry()),
                new KbReadCache(mock(StatsService.class), mock(RuntimeStatusService.class),
                        mock(IndexStateRepository.class), mock(io.github.dkruempe.kb.store.DocumentRepository.class),
                        properties));
    }

    private static Set<String> toolNames(KbToolCatalog catalog) {
        return catalog.toolSpecifications().stream()
                .map(spec -> spec.tool().name())
                .collect(Collectors.toSet());
    }

    private static McpServerFeatures.SyncToolSpecification spec(KbToolCatalog catalog, String name) {
        return catalog.toolSpecifications().stream()
                .filter(spec -> spec.tool().name().equals(name))
                .findFirst()
                .orElseThrow();
    }

    private static McpSchema.CallToolResult call(KbToolCatalog catalog, String name,
            Map<String, Object> arguments) {
        return spec(catalog, name).callHandler().apply(null,
                new McpSchema.CallToolRequest(name, arguments, null));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> structured(McpSchema.CallToolResult result) {
        assertThat(result.structuredContent()).isInstanceOf(Map.class);
        return (Map<String, Object>) result.structuredContent();
    }

    private static String text(McpSchema.CallToolResult result) {
        List<McpSchema.Content> content = result.content();
        return content.stream()
                .filter(McpSchema.TextContent.class::isInstance)
                .map(McpSchema.TextContent.class::cast)
                .map(McpSchema.TextContent::text)
                .collect(Collectors.joining("\n"));
    }
}
