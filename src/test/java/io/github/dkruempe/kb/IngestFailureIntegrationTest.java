package io.github.dkruempe.kb;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.batch.IngestDigestListener;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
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

/**
 * A skipped document must not stay PENDING: it becomes FAILED, shows up in
 * skipped_item, and retry-failed makes it PENDING again.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class IngestFailureIntegrationTest {

    private static final Path HOME;
    private static final Path DOCS;

    static {
        try {
            HOME = Files.createTempDirectory("kb-failure-it-");
            Files.createDirectories(HOME.resolve("logs"));
            System.setProperty("KB_LOG_FILE", HOME.resolve("logs/kb.log").toString());
            DOCS = HOME.resolve("docs");
            Files.createDirectories(DOCS);
            // No heading, no paragraph: the HTML parser rejects this document.
            Files.writeString(DOCS.resolve("empty.html"),
                    "<html><head><title>Empty</title></head><body></body></html>");
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("kb.home", HOME::toString);
        registry.add("kb.db.url", () -> "jdbc:derby:memory:kb-failure-it;create=true");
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
    private SkippedItemRepository skippedItems;

    @Test
    void skippedDocumentBecomesFailedAndCanBeRetried() throws Exception {
        long sourceId = sources.upsert(new SourceRecord(0L, SourceKind.HTML_DIR, "failing",
                DOCS.toString(), "TEST", "{\"product\":\"demo\",\"lang\":\"en\"}", true, null));

        JobExecution execution = jobLauncher.run(ingestJob, new JobParametersBuilder()
                .addLong("run.id", System.nanoTime())
                .addString("fullRescan", "false")
                .toJobParameters());

        // The skip is tolerated (skipLimit 50), but it must be visible.
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
        Object digest = execution.getExecutionContext().get(IngestDigestListener.DIGEST_KEY);
        assertThat(digest).isInstanceOf(String.class);
        assertThat((String) digest)
                .contains("candidates=1", "deleted=0", "changed=0", "unchanged=0",
                        "failed=1", "skipped=1", "active=0", "failed_docs=1",
                        "pending=0", "deleted_docs=0");
        DocumentRecord document = documents.findBySourceAndExternalId(sourceId, "empty.html").orElseThrow();
        assertThat(document.status()).isEqualTo(DocumentStatus.FAILED);
        assertThat(skippedItems.findUnresolved(sourceId)).singleElement()
                .satisfies(item -> {
                    assertThat(item.docId()).isEqualTo(document.id());
                    assertThat(item.reason()).contains("no extractable content");
                    assertThat(item.failedAt()).isBeforeOrEqualTo(Instant.now());
                });

        assertThat(documents.resetFailed(sourceId)).isEqualTo(1);
        assertThat(documents.findById(document.id()).orElseThrow().status())
                .isEqualTo(DocumentStatus.PENDING);
        assertThat(skippedItems.markResolved(sourceId)).isEqualTo(1);
        assertThat(skippedItems.countUnresolved()).isZero();
    }
}
