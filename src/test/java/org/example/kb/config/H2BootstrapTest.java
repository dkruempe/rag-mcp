package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;

/**
 * The optional H2 backend must be bootstrapped exactly like Derby: app tables,
 * Spring Batch metadata and the same schema version. Derby stays the default,
 * so this test configures an explicitly in-memory H2 data source.
 */
class H2BootstrapTest {

    @Test
    void createsAppAndBatchTablesAndRecordsSchemaVersion3() throws Exception {
        DataSource dataSource = memoryDatabase();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(tableNames(dataSource)).contains(
                "SOURCE", "DOCUMENT", "SECTION", "CHUNK", "EMBEDDING", "INDEX_STATE",
                "QUERY_LOG", "TERM_ALIAS", "SKIPPED_ITEM", "ADMIN_JOB", "SCHEMA_VERSION",
                "BATCH_JOB_INSTANCE", "BATCH_JOB_EXECUTION", "BATCH_JOB_EXECUTION_CONTEXT",
                "BATCH_JOB_EXECUTION_PARAMS", "BATCH_STEP_EXECUTION",
                "BATCH_STEP_EXECUTION_CONTEXT");
        assertThat(schemaVersion(dataSource)).isEqualTo(3);
        assertThat(count(dataSource, "schema_version")).isEqualTo(1);
        assertThat(count(dataSource, "index_state")).isEqualTo(1);
        assertThat(count(dataSource, "term_alias")).isGreaterThan(100);
    }

    @Test
    void secondBootstrapIsIdempotent() throws Exception {
        DataSource dataSource = memoryDatabase();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(schemaVersion(dataSource)).isEqualTo(3);
        assertThat(count(dataSource, "schema_version")).isEqualTo(1);
        assertThat(count(dataSource, "index_state")).isEqualTo(1);
    }

    private static List<String> tableNames(DataSource dataSource) throws Exception {
        List<String> names = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
                ResultSet tables = connection.getMetaData()
                        .getTables(null, null, null, new String[] {"TABLE"})) {
            while (tables.next()) {
                names.add(tables.getString("TABLE_NAME"));
            }
        }
        return names;
    }

    private static int schemaVersion(DataSource dataSource) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static int count(DataSource dataSource, String table) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM " + table)) {
            rs.next();
            return rs.getInt(1);
        }
    }

    private static DataSource memoryDatabase() {
        // DB_CLOSE_DELAY=-1 keeps the in-memory schema alive between pooled
        // connections for the duration of the JVM.
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:kb-bootstrap-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        return dataSource;
    }
}
