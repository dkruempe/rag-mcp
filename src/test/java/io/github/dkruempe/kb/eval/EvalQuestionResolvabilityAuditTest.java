package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.store.jdbc.JdbcDocumentRepository;
import io.github.dkruempe.kb.store.jdbc.JdbcSourceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Live-database audit for the bundled coverage sets. It proves that every
 * question resolves to exactly one active document through the shared
 * {@link EvalTargetResolver}: the same contract the MCP write path enforces.
 *
 * <p>Opt-in only: it reads the real {@code ./data} Derby store and therefore
 * must not run while {@code serve} holds the single-process lock. Enable it
 * with {@code -Dkb.audit.eval=true}: stop {@code serve} so the Derby file
 * lock is released (the audit uses AUTO_SERVER).</p>
 */
@EnabledIfSystemProperty(named = "kb.audit.eval", matches = "true")
class EvalQuestionResolvabilityAuditTest {

    private static final Path EVAL_DIR = Path.of("src/test/resources/eval");

    /**
     * Coverage sets plus the canonical per-product sets that were extended to a
     * 10/10 tune/validate split on 2026-12-13. Together they carry every gold
     * question the optimizer can select for a product outside the IBM and
     * Spring Boot benchmarks.
     */
    private static final List<String> AUDITED_SETS = List.of(
            "questions-clean-code-coverage.yaml",
            "questions-db2-zos-coverage.yaml",
            "questions-docker-coverage.yaml",
            "questions-gradle-coverage.yaml",
            "questions-hlasm-coverage.yaml",
            "questions-home-assistant-coverage.yaml",
            "questions-junit-coverage.yaml",
            "questions-kubernetes-coverage.yaml",
            "questions-maven-coverage.yaml",
            "questions-postgresql-coverage.yaml",
            "questions-spring-batch-coverage.yaml",
            "questions-typescript-coverage.yaml",
            "questions-clean-code.yaml",
            "questions-docker.yaml",
            "questions-gradle.yaml",
            "questions-home-assistant.yaml",
            "questions-junit.yaml",
            "questions-kubernetes.yaml",
            "questions-maven.yaml",
            "questions-postgresql.yaml",
            "questions-spring-batch.yaml",
            "questions-typescript.yaml");

    @Test
    void everyAuditedQuestionResolvesToOneActiveDocument() {
        // Spring Boot's embedded-Database defaults connect as "sa"; the checked-in
        // ./data store was created that way, so its tables live in the SA schema.
        DriverManagerDataSource dataSource = new DriverManagerDataSource(
                "jdbc:derby:./data/derby/kb;AUTO_SERVER=TRUE");
        dataSource.setUsername("sa");
        JdbcClient jdbc = JdbcClient.create(dataSource);
        EvalTargetResolver resolver = new EvalTargetResolver(
                new JdbcSourceRepository(jdbc), new JdbcDocumentRepository(jdbc));
        EvalSetLoader loader = new EvalSetLoader();

        List<String> failures = new ArrayList<>();
        int checked = 0;
        for (String name : AUDITED_SETS) {
            EvalQuestionSet set = loader.load(EVAL_DIR.resolve(name));
            for (EvalQuestion question : set.questions()) {
                checked++;
                EvalTargetResolver.Resolution resolution = resolver.resolve(question, true);
                if (!resolution.valid()) {
                    failures.add(name + " [" + question.id() + "]: " + resolution.reason());
                }
            }
        }

        assertThat(failures)
                .as("resolvable audit questions (checked %d)", checked)
                .isEmpty();
    }
}
