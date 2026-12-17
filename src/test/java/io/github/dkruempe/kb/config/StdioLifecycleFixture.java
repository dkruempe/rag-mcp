package io.github.dkruempe.kb.config;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.eval.PassageRerankEvaluator;
import io.github.dkruempe.kb.eval.PiSampler;
import io.github.dkruempe.kb.eval.RerankFormatEvaluator;
import io.github.dkruempe.kb.index.IndexMaintenanceService;
import io.github.dkruempe.kb.ingest.preflight.PreflightService;
import io.github.dkruempe.kb.mcp.KbToolCatalog;
import io.github.dkruempe.kb.mcp.McpStdioConfiguration;
import io.github.dkruempe.kb.ops.BackupService;
import io.github.dkruempe.kb.ops.LoadTestRunner;
import io.github.dkruempe.kb.ops.SnapshotService;
import io.github.dkruempe.kb.ops.SuspiciousTextLint;
import io.github.dkruempe.kb.progress.BatchProgressServer;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;

/**
 * Minimal stdio process used by {@link StdioLifecycleProcessTest}. It exercises
 * KbRuntime's lock/instance bootstrap, the real MCP stdio transport and the
 * ModeRunner wait latch without booting the full ingestion/search context.
 */
public final class StdioLifecycleFixture {

    private StdioLifecycleFixture() {
    }

    public static void main(String[] args) throws Exception {
        KbRuntime.prepare(args);
        ConfigurableApplicationContext context = new SpringApplicationBuilder(MinimalConfig.class)
                .web(WebApplicationType.NONE)
                .properties("kb.mcp.transport=stdio")
                .run(args);
        int code = SpringApplication.exit(context,
                () -> context.getBean(ModeRunner.class).run("stdio"));
        System.exit(code);
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableConfigurationProperties(KbProperties.class)
    @Import(McpStdioConfiguration.class)
    static class MinimalConfig {

        @Bean
        KbToolCatalog kbToolCatalog() {
            KbToolCatalog catalog = mock(KbToolCatalog.class);
            McpSchema.Tool tool = McpSchema.Tool.builder("kb_search")
                    .description("test tool")
                    .inputSchema(Map.of(
                            "type", "object",
                            "properties", Map.of(),
                            "required", List.of(),
                            "additionalProperties", false))
                    .annotations(McpSchema.ToolAnnotations.builder()
                            .readOnlyHint(true)
                            .destructiveHint(false)
                            .idempotentHint(false)
                            .openWorldHint(false)
                            .build())
                    .build();
            McpServerFeatures.SyncToolSpecification spec =
                    McpServerFeatures.SyncToolSpecification.builder()
                            .tool(tool)
                            .callHandler((exchange, request) -> McpSchema.CallToolResult.builder()
                                    .textContent(List.of("ok"))
                                    .isError(false)
                                    .build())
                            .build();
            when(catalog.toolSpecifications()).thenReturn(List.of(spec));
            return catalog;
        }

        @Bean
        ModeRunner modeRunner(KbProperties properties) {
            return new ModeRunner(mock(org.springframework.batch.core.launch.JobLauncher.class),
                    mock(org.springframework.batch.core.job.Job.class), properties,
                    mock(IndexMaintenanceService.class), mock(BackupService.class),
                    mock(SnapshotService.class), mock(EvalRunner.class),
                    mock(RerankFormatEvaluator.class), mock(PassageRerankEvaluator.class),
                    mock(PiSampler.class), mock(RuntimeStatusService.class),
                    mock(SourceRepository.class), mock(DocumentRepository.class),
                    mock(SkippedItemRepository.class), mock(PreflightService.class),
                    mock(BatchProgressServer.class), mock(SuspiciousTextLint.class),
                    mock(LoadTestRunner.class));
        }
    }
}
