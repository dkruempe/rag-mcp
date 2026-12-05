package io.github.dkruempe.kb;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.eval.EvalReport;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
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
 * End-to-end check of the evaluation path against a real Derby + Lucene
 * pipeline: the gold set must resolve document ids from Derby and match a
 * section inside the Lucene hits.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
class EvalIntegrationTest {

    private static final Path HOME;
    private static final Path DOCS;
    private static final Path EVAL_FILE;

    private static final String MANUAL = """
            <!doctype html>
            <html><head><title>Widget Handbook</title></head>
            <body><main>
            <h1>Widget Handbook</h1>
            <h2 id="locking">LOCK TABLE</h2>
            <p>Use the LOCK TABLE statement to acquire an exclusive lock on a table.</p>
            <pre class="language-sql">LOCK TABLE demo IN EXCLUSIVE MODE;</pre>
            <h2 id="errors">Error codes</h2>
            <p>A duplicate key is reported as SQLCODE -803.</p>
            <table><tr><th>Code</th><th>Meaning</th></tr>
            <tr><td>SQLCODE -803</td><td>Duplicate key</td></tr></table>
            </main></body></html>
            """;

    static {
        try {
            HOME = Files.createTempDirectory("kb-eval-it-");
            Files.createDirectories(HOME.resolve("logs"));
            System.setProperty("KB_LOG_FILE", HOME.resolve("logs/kb.log").toString());
            DOCS = HOME.resolve("docs");
            Files.createDirectories(DOCS);
            Files.writeString(DOCS.resolve("index.html"), MANUAL);
            EVAL_FILE = HOME.resolve("questions.yaml");
            Files.writeString(EVAL_FILE, """
                    version: 1
                    questions:
                      - id: lock-table
                        question: "How do I lock a table explicitly?"
                        category: en-natural
                        source: eval-fixture
                        external_id: index.html
                        heading_contains: "LOCK TABLE"
                        must_contain_terms: ["exclusive"]
                      - id: sqlcode
                        question: "What does SQLCODE -803 mean?"
                        category: identifier
                        source: eval-fixture
                        external_id: index.html
                        heading_contains: "Error codes"
                        must_contain_terms: ["duplicate key"]
                    """);
        } catch (IOException e) {
            throw new ExceptionInInitializerError(e);
        }
    }

    @DynamicPropertySource
    static void properties(DynamicPropertyRegistry registry) {
        registry.add("kb.home", HOME::toString);
        registry.add("kb.db.url", () -> "jdbc:derby:memory:kb-eval-it;create=true");
        registry.add("kb.index.path", () -> HOME.resolve("lucene").toString());
        registry.add("kb.mcp.transport", () -> "none");
        registry.add("kb.mode", () -> "serve");
        registry.add("kb.eval.output-dir", () -> HOME.resolve("eval").toString());
    }

    @Autowired
    private JobLauncher jobLauncher;
    @Autowired
    @Qualifier("ingestJob")
    private Job ingestJob;
    @Autowired
    private SourceRepository sources;
    @Autowired
    private EvalRunner evalRunner;

    @BeforeEach
    void ingestFixture() throws Exception {
        sources.upsert(new SourceRecord(0L, SourceKind.HTML_DIR, "eval-fixture",
                DOCS.toString(), "TEST", "{\"product\":\"demo\",\"lang\":\"en\"}", true, null));
        JobExecution execution = jobLauncher.run(ingestJob, new JobParametersBuilder()
                .addLong("run.id", System.nanoTime())
                .addString("fullRescan", "false")
                .toJobParameters());
        assertThat(execution.getStatus()).isEqualTo(BatchStatus.COMPLETED);
    }

    @Test
    void goldQuestionSetResolvesAndMatchesSections() throws Exception {
        EvalReport report = evalRunner.runAndWrite(EVAL_FILE);

        assertThat(report.totalQuestions()).isEqualTo(2);
        assertThat(report.invalidQuestions()).isZero();
        assertThat(report.recallAtK()).isEqualTo(1.0);
        assertThat(report.mrrAtK()).isEqualTo(1.0);
        assertThat(report.citationChecked()).isEqualTo(2);
        assertThat(report.citationResolvable()).isEqualTo(2);
        assertThat(report.termChecked()).isEqualTo(2);
        assertThat(report.termMatched()).isEqualTo(2);
        assertThat(HOME.resolve("eval/eval-report.md")).exists();
        assertThat(HOME.resolve("eval/eval-report.json")).exists();
    }
}
