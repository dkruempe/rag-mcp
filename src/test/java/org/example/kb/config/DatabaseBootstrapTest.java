package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class DatabaseBootstrapTest {

    @Test
    void recordsCurrentVersionOnceAndStaysIdempotent() throws Exception {
        DataSource dataSource = memoryDatabase();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(1);
            assertThat(rs.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void rejectsAnOlderDatabaseSchemaVersion() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE schema_version SET version = "
                    + (DatabaseBootstrap.CURRENT_SCHEMA_VERSION - 1));
        }

        assertThatThrownBy(() -> new DatabaseBootstrap(dataSource).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("older than this binary");
    }

    @Test
    void baselinesADatabaseCreatedBeforeVersioning() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE skipped_item");
            statement.executeUpdate("DROP TABLE schema_version");
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO skipped_item (doc_id, reason, failed_at) "
                    + "VALUES (1, 'legacy check', CURRENT_TIMESTAMP)");
        }
    }

    @Test
    void topsUpGlossarySeedsWithoutDuplicatingExistingTerms() throws Exception {
        DataSource dataSource = memoryDatabase();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        int firstCount = termAliasCount(dataSource);
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("INSERT INTO term_alias (term_de, term_en, product) "
                    + "VALUES ('eigener begriff', 'custom', NULL)");
        }
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(termAliasCount(dataSource)).isEqualTo(firstCount + 1);
        assertThat(firstCount).isGreaterThan(100);
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM term_alias WHERE term_de = 'eigener begriff'")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(1);
        }
    }

    private static int termAliasCount(DataSource dataSource) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM term_alias")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static DataSource memoryDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-bootstrap-" + System.nanoTime() + ";create=true");
        return dataSource;
    }
}
