package io.github.dkruempe.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.util.List;

import javax.sql.DataSource;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.store.OptimizerCandidateRecord;
import io.github.dkruempe.kb.store.OptimizerConflictException;
import io.github.dkruempe.kb.store.OptimizerPolicyRecord;
import io.github.dkruempe.kb.store.OptimizerRepository;
import io.github.dkruempe.kb.store.OptimizerRunRecord;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JdbcOptimizerRepositoryTest {

    @Test
    void h2RoundTripsPoliciesRunsCandidatesAndPrune() {
        exercise(h2Database());
    }

    @Test
    void derbyRoundTripsPoliciesRunsCandidatesAndPrune() {
        exercise(derbyDatabase());
    }

    private static void exercise(DataSource dataSource) {
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        OptimizerRepository repository = new JdbcOptimizerRepository(JdbcClient.create(dataSource));

        OptimizerPolicyRecord policy = repository.upsertPolicy("Default", "{\"version\":1}",
                0L, "admin");
        assertThat(policy.name()).isEqualTo("default");
        assertThat(policy.rev()).isEqualTo(1L);
        assertThatThrownBy(() -> repository.upsertPolicy("default", "{}", 0L, "admin"))
                .isInstanceOf(OptimizerConflictException.class);
        assertThat(repository.policies()).hasSize(1);

        Instant now = Instant.now();
        OptimizerRunRecord run = run("run-1", "maven", now);
        repository.insertRun(run);
        assertThat(repository.run("run-1").orElseThrow().product()).isEqualTo("maven");

        OptimizerRunRecord completed = new OptimizerRunRecord(run.id(), run.product(),
                run.evalFile(), run.policyJson(), "{\"mrr\":0.8}", 0L, null, "hash", "COMPLETED",
                "job-1", "fp", "admin", now, now, now, null, null, null, null, null, null, null,
                1L);
        repository.updateRun(completed);
        assertThat(repository.run("run-1").orElseThrow().status()).isEqualTo("COMPLETED");
        assertThat(repository.recentRuns(10)).hasSize(1);

        OptimizerCandidateRecord candidate = repository.insertCandidate(
                new OptimizerCandidateRecord(null, "run-1", 1, "SCREEN", "{\"version\":1}",
                        "{\"mrr\":0.8}", true, 0.7, "ok", now));
        assertThat(candidate.id()).isNotNull();
        assertThat(repository.candidates("run-1")).hasSize(1);

        int pruned = repository.prune(now.plusSeconds(1), 1);
        assertThat(pruned).isEqualTo(1);
        assertThat(repository.run("run-1")).isEmpty();
        assertThat(repository.candidates("run-1")).isEmpty();
    }

    private static OptimizerRunRecord run(String id, String product, Instant now) {
        return new OptimizerRunRecord(id, product, "questions.yaml", "{\"version\":1}", null, 0L,
                null, "hash", "RUNNING", null, null, "admin", now, null, null, null, null, null,
                null, null, null, null, 0L);
    }

    private static DataSource h2Database() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:kb-optimizer-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        return dataSource;
    }

    private static DataSource derbyDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-optimizer-" + System.nanoTime() + ";create=true");
        return dataSource;
    }
}
