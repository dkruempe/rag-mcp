package io.github.dkruempe.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import javax.sql.DataSource;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.store.RankingProfileConflictException;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JdbcRankingProfileRepositoryTest {

    @Test
    void h2RoundTripsCreateUpdateFindAllAndDelete() {
        exerciseRepository(h2Database());
    }

    @Test
    void derbyRoundTripsCreateUpdateFindAllAndDelete() {
        exerciseRepository(derbyDatabase());
    }

    private static void exerciseRepository(DataSource dataSource) {
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        io.github.dkruempe.kb.store.RankingProfileRepository repository =
                new JdbcRankingProfileRepository(JdbcClient.create(dataSource));

        RankingProfileRecord created = repository.upsert("DB2", "{\"version\":1}", 0L, "admin");
        assertThat(created.product()).isEqualTo("db2");
        assertThat(created.rev()).isEqualTo(1L);
        assertThat(created.updatedBy()).isEqualTo("admin");
        assertThat(created.updatedAt()).isNotNull();

        RankingProfileRecord loaded = repository.find("db2").orElseThrow();
        assertThat(loaded.product()).isEqualTo(created.product());
        assertThat(loaded.profileJson()).isEqualTo(created.profileJson());
        assertThat(loaded.rev()).isEqualTo(created.rev());
        assertThat(loaded.updatedBy()).isEqualTo(created.updatedBy());
        assertThat(loaded.updatedAt()).isNotNull();

        RankingProfileRecord updated = repository.upsert("db2",
                "{\"version\":1,\"bm25Operator\":\"OR\"}", 1L, "ops");
        assertThat(updated.rev()).isEqualTo(2L);
        assertThat(updated.updatedBy()).isEqualTo("ops");
        assertThat(repository.find("db2").orElseThrow().profileJson())
                .contains("\"OR\"");

        assertThatThrownBy(() -> repository.upsert("db2", "{\"version\":1}", 1L, "ops"))
                .isInstanceOf(RankingProfileConflictException.class);
        assertThatThrownBy(() -> repository.upsert("cics", "{\"version\":1}", 1L, "ops"))
                .isInstanceOf(RankingProfileConflictException.class);

        assertThat(repository.findAll()).extracting(RankingProfileRecord::product)
                .containsExactly("db2");
        assertThat(repository.delete("db2")).isTrue();
        assertThat(repository.delete("db2")).isFalse();
        assertThat(repository.find("db2")).isEmpty();
    }

    private static DataSource h2Database() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:kb-ranking-profile-" + System.nanoTime()
                + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        return dataSource;
    }

    private static DataSource derbyDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-ranking-profile-" + System.nanoTime()
                + ";create=true");
        return dataSource;
    }
}
