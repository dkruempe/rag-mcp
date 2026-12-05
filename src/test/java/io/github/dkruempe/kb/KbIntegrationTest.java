package io.github.dkruempe.kb;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.batch.IngestDigestListener;
import io.github.dkruempe.kb.ingest.connector.ConnectorRegistry;
import io.github.dkruempe.kb.mcp.KbToolCatalog;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.EmbeddingRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

import io.modelcontextprotocol.spec.McpSchema;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class KbIntegrationTest {

    private static final Path HOME;
    private static final Path DOCS;
    private static final String INDEX_PAGE = """
            <!doctype html>
            <html><head><title>Widget Handbook</title></head>
            <body>
            <nav>Home | Products</nav>
            <main>
            <h1>Widget Handbook</h1>
            <p>This handbook explains how to lock a widget table explicitly.</p>
            <h2 id="locking">LOCK TABLE</h2>
            <p>Use the LOCK TABLE statement to acquire an exclusive lock.</p>
            <pre class="language-sql">LOCK TABLE demo
              IN EXCLUSIVE MODE;</pre>
            <h2 id="errors">Error codes</h2>
            <p>A common error is SQLCODE -803, which means a duplicate key.</p>
            <table><tr><th>Code</th><th>Meaning</th></tr>
            <tr><td>SQLCODE -803</td><td>Duplicate key</td></tr></table>
            </main>
            <footer>Copyright demo</footer>
            </body></html>
            """;

    static {
        try {
            HOME = Files.createTempDirectory("kb-it-");
            Files.createDirectories(HOME.resolve("logs"));
            System.setProperty("KB_LOG_FILE", HOME.resolve("logs/kb.log").toString());
            DOCS = HOME.resolve("docs");
            Files.createDirectories(DOCS.resolve("sub"));
            Files.writeString(DOCS.resolve("index.html"), INDEX_PAGE);
            Files.writeString(DOCS.resolve("sub/other.html"), """
                    <html><head><title>Other Manual</title></head><body>
                    <main><h1>Other Manual</h1>
                    <p>This page explains widget configuration and tuning.</p></main>
                    </body></html>
                    """);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("kb.home", HOME::toString);
        registry.add("kb.db.url", () -> "jdbc:derby:memory:kb-it;create=true");
        registry.add("kb.index.path", () -> HOME.resolve("lucene").toString());
        registry.add("kb.mcp.transport", () -> "none");
        registry.add("kb.mode", () -> "serve");
    }

    @Autowired
    private JobLauncher jobLauncher;
    @Autowired
    @Qualifier("ingestJob")
    private Job ingestJob;
    @Autowired
    private SourceRepository sources;
    @Autowired
    private DocumentRepository documents;
    @Autowired
    private ChunkRepository chunks;
    @Autowired
    private SearchService searchService;
    @Autowired
    private DocumentService documentService;
    @Autowired
    private StatsService statsService;
    @Autowired
    private EmbeddingRepository embeddingRepository;
    @Autowired
    private KbToolCatalog tools;
    @Autowired
    private ConnectorRegistry connectors;

    @Test
    void everySourceKindResolvesToAConnector() {
        for (SourceKind kind : SourceKind.values()) {
            assertThat(connectors.connectorFor(kind)).isNotNull();
        }
    }

    @Test
    void storesAndReadsEmbeddingVectorsInDerby() {
        float[] vector = {0.1f, -0.2f, 0.3f};
        embeddingRepository.save("integration-hash", "test-model", vector);

        assertThat(embeddingRepository.find("integration-hash", "test-model"))
                .hasValueSatisfying(stored -> assertThat(stored).containsExactly(vector));
        assertThat(embeddingRepository.find("integration-hash", "other-model")).isEmpty();
    }

    @Test
    void ingestsSearchesCitesAndIsIdempotent() throws Exception {
        long sourceId = sources.upsert(new SourceRecord(0L, SourceKind.HTML_DIR, "fixture",
                DOCS.toString(), "TEST", "{\"product\":\"demo\",\"lang\":\"en\"}", true, null));
        assertThat(sourceId).isPositive();

        JobExecution first = runIngest();
        assertThat(first.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(digest(first)).isEqualTo(
                "ingest-digest: candidates=2 deleted=0 changed=2 unchanged=0 failed=0"
                        + " skipped=0 active=2 failed_docs=0 pending=0 deleted_docs=0");
        assertThat(documents.count()).isEqualTo(2);
        long chunksAfterFirst = chunks.count();
        assertThat(chunksAfterFirst).isGreaterThanOrEqualTo(3);
        long revAfterFirst = documents.maxRev();

        SearchResult result = searchService.search(
                new SearchRequest("explicit lock table", 5, "keyword", "demo", "en", null, 300));
        assertThat(result.hits()).isNotEmpty();
        var hit = result.hits().get(0);
        assertThat(hit.citation()).matches("\\[\\d+:L\\d+-L\\d+\\]");
        assertThat(hit.snippet()).doesNotContain("<b>");
        assertThat(hit.headingPath()).doesNotContain("Widget Handbook > Widget Handbook");

        // Every hit must be resolvable through kb_get_document.
        assertThat(documentService.get(hit.docId(), null, 2000)).isPresent();

        var searchSpec = toolSpec("kb_search");
        McpSchema.CallToolResult searchResult = searchSpec.callHandler().apply(null,
                new McpSchema.CallToolRequest("kb_search",
                        Map.of("query", "SQLCODE -803", "top_k", 3), null));
        assertThat(searchResult.isError()).isFalse();
        assertThat(searchResult.structuredContent()).isInstanceOf(Map.class);
        @SuppressWarnings("unchecked")
        Map<String, Object> structured = (Map<String, Object>) searchResult.structuredContent();
        assertThat((List<?>) structured.get("hits")).isNotEmpty();

        var documentSpec = toolSpec("kb_get_document");
        McpSchema.CallToolResult documentResult = documentSpec.callHandler().apply(null,
                new McpSchema.CallToolRequest("kb_get_document", Map.of("doc_id", hit.docId()), null));
        assertThat(documentResult.isError()).isFalse();
        assertThat(documentResult.structuredContent()).isInstanceOf(Map.class);

        StatsService.KbStats stats = statsService.stats();
        assertThat(stats.documents()).isEqualTo(2);
        assertThat(stats.indexedChunks()).isEqualTo(chunksAfterFirst);

        var healthSpec = toolSpec("kb_health");
        McpSchema.CallToolResult healthResult = healthSpec.callHandler().apply(null,
                new McpSchema.CallToolRequest("kb_health", Map.of(), null));
        assertThat(healthResult.isError()).isFalse();
        @SuppressWarnings("unchecked")
        Map<String, Object> healthStructured = (Map<String, Object>) healthResult.structuredContent();
        assertThat(healthStructured).containsKeys("status", "reasons", "next_step", "details");
        assertThat(healthStructured.get("status")).isIn("READY", "DEGRADED");
        @SuppressWarnings("unchecked")
        Map<String, Object> healthDetails = (Map<String, Object>) healthStructured.get("details");
        assertThat(healthDetails).containsKeys(
                "derby", "chunks", "indexed_chunks", "derby_rev", "max_document_rev");

        // Second run: content unchanged -> no revision bump, no chunk rewrite.
        JobExecution second = runIngest();
        assertThat(second.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(digest(second)).isEqualTo(
                "ingest-digest: candidates=2 deleted=0 changed=0 unchanged=2 failed=0"
                        + " skipped=0 active=2 failed_docs=0 pending=0 deleted_docs=0");
        assertThat(documents.maxRev()).isEqualTo(revAfterFirst);
        assertThat(chunks.count()).isEqualTo(chunksAfterFirst);

        // Changed content -> new revision and searchable new text.
        Files.writeString(DOCS.resolve("index.html"), INDEX_PAGE.replace(
                "which means a duplicate key", "which means a duplicate key (SQLSTATE 23505)"));
        JobExecution third = runIngest();
        assertThat(third.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(digest(third)).isEqualTo(
                "ingest-digest: candidates=2 deleted=0 changed=1 unchanged=1 failed=0"
                        + " skipped=0 active=2 failed_docs=0 pending=0 deleted_docs=0");
        assertThat(documents.maxRev()).isGreaterThan(revAfterFirst);
        SearchResult changed = searchService.search(
                new SearchRequest("SQLSTATE 23505", 5, "keyword", null, null, null, 300));
        assertThat(changed.hits()).isNotEmpty();
        assertThat(statsService.stats().indexedChunks()).isEqualTo(chunks.count());

        // Removal upstream -> document DELETED and no longer searchable.
        Files.delete(DOCS.resolve("index.html"));
        JobExecution fourth = runIngest();
        assertThat(fourth.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        assertThat(digest(fourth)).isEqualTo(
                "ingest-digest: candidates=1 deleted=1 changed=0 unchanged=1 failed=0"
                        + " skipped=0 active=1 failed_docs=0 pending=0 deleted_docs=1");
        assertThat(documents.findById(hit.docId()).orElseThrow().status())
                .isEqualTo(DocumentStatus.DELETED);
        SearchResult deleted = searchService.search(
                new SearchRequest("SQLSTATE 23505", 5, "keyword", null, null, null, 300));
        assertThat(deleted.hits()).isEmpty();
    }

    private JobExecution runIngest() throws Exception {
        return jobLauncher.run(ingestJob, new JobParametersBuilder()
                .addLong("run.id", System.nanoTime())
                .addString("fullRescan", "false")
                .toJobParameters());
    }

    private static String digest(JobExecution execution) {
        Object value = execution.getExecutionContext().get(IngestDigestListener.DIGEST_KEY);
        return value instanceof String line ? line : null;
    }

    private io.modelcontextprotocol.server.McpServerFeatures.SyncToolSpecification toolSpec(String name) {
        return tools.toolSpecifications().stream()
                .filter(spec -> spec.tool().name().equals(name))
                .findFirst()
                .orElseThrow();
    }
}
