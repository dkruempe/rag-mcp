package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.infrastructure.item.ExecutionContext;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;

/**
 * The optional H2 backend must be bootstrapped exactly like Derby: app tables,
 * Spring Batch metadata and the same schema version. Derby stays the default,
 * so this test configures an explicitly in-memory H2 data source.
 */
class H2BootstrapTest {

    @Test
    void createsAppAndBatchTablesAndRecordsCurrentSchemaVersion() throws Exception {
        DataSource dataSource = memoryDatabase();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(tableNames(dataSource)).contains(
                "SOURCE", "DOCUMENT", "SECTION", "CHUNK", "EMBEDDING", "INDEX_STATE",
                "QUERY_LOG", "TERM_ALIAS", "SKIPPED_ITEM", "ADMIN_JOB", "SCHEMA_VERSION",
                "DOCUMENT_ASSET", "METRIC_SNAPSHOT", "RANKING_PROFILE", "OPTIMIZER_POLICY",
                "OPTIMIZER_RUN", "OPTIMIZER_CANDIDATE",
                "BATCH_JOB_INSTANCE", "BATCH_JOB_EXECUTION", "BATCH_JOB_EXECUTION_CONTEXT",
                "BATCH_JOB_EXECUTION_PARAMS", "BATCH_STEP_EXECUTION",
                "BATCH_STEP_EXECUTION_CONTEXT");
        assertThat(columnNames(dataSource, "CHUNK")).contains(
                "SOURCE_LINE_START", "SOURCE_LINE_END", "PRESENTATION");
        assertThat(schemaVersion(dataSource))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        assertThat(count(dataSource, "schema_version"))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        assertThat(count(dataSource, "index_state")).isEqualTo(1);
        assertThat(count(dataSource, "term_alias")).isGreaterThan(100);
    }

    @Test
    void jdbcJobRepositoryUsesTheH2Sequences() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        JobRepository repository = new BatchRepositoryConfiguration()
                .jdbcJobRepository(dataSource, new DataSourceTransactionManager(dataSource));
        JobParameters parameters = new JobParameters();
        JobInstance instance = repository.createJobInstance("h2-job", parameters);

        assertThat(instance.getInstanceId()).isPositive();
        assertThat(repository.createJobExecution(instance, parameters, new ExecutionContext())
                .getId()).isPositive();
    }

    @Test
    void secondBootstrapIsIdempotent() throws Exception {
        DataSource dataSource = memoryDatabase();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(schemaVersion(dataSource))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        assertThat(count(dataSource, "schema_version"))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        assertThat(count(dataSource, "index_state")).isEqualTo(1);
        assertThat(indexExists(dataSource, "QUERY_LOG", "IX_QUERY_LOG_TS")).isTrue();
    }

    @Test
    void migratesV11ToV12WithQueryLogTimestampIndexOnH2() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP INDEX ix_query_log_ts");
            statement.executeUpdate("DELETE FROM schema_version");
            statement.executeUpdate("INSERT INTO schema_version (version, applied_at, "
                    + "description) VALUES (11, CURRENT_TIMESTAMP, 'test downgrade')");
        }
        assertThat(indexExists(dataSource, "QUERY_LOG", "IX_QUERY_LOG_TS")).isFalse();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(indexExists(dataSource, "QUERY_LOG", "IX_QUERY_LOG_TS")).isTrue();
        assertThat(schemaVersion(dataSource))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        assertThat(count(dataSource, "schema_version"))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
    }

    @Test
    void upgradesAnOldQueryLogOnH2AsWell() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            for (String column : List.of("product", "answerable", "confidence",
                    "answerability_method", "top_chunk_id", "expanded_query", "top_score",
                    "result_mode")) {
                statement.executeUpdate("ALTER TABLE query_log DROP COLUMN " + column);
            }
            statement.executeUpdate("""
                    INSERT INTO query_log (ts, query_text, mode, hit_count)
                    VALUES (CURRENT_TIMESTAMP, 'legacy', 'keyword', 1)
                    """);
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(columnNames(dataSource, "QUERY_LOG")).contains(
                "PRODUCT", "ANSWERABLE", "CONFIDENCE", "ANSWERABILITY_METHOD",
                "TOP_CHUNK_ID", "EXPANDED_QUERY", "TOP_SCORE", "RESULT_MODE");
        assertThat(schemaVersion(dataSource))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT query_text, product, answerable FROM query_log")) {
            rs.next();
            assertThat(rs.getString("query_text")).isEqualTo("legacy");
            assertThat(rs.getObject("product")).isNull();
            assertThat(rs.getObject("answerable")).isNull();
        }
    }

    @Test
    void migratesV5ToV6WithMetricSnapshotTable() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE metric_snapshot");
            statement.executeUpdate("DELETE FROM schema_version");
            statement.executeUpdate("INSERT INTO schema_version (version, applied_at, "
                    + "description) VALUES (5, CURRENT_TIMESTAMP, 'test downgrade')");
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(tableNames(dataSource)).contains("METRIC_SNAPSHOT");
        assertThat(schemaVersion(dataSource))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO metric_snapshot
                        (captured_at, scope, source, metric, "value", text_value, unit,
                         attributes)
                    VALUES (CURRENT_TIMESTAMP, 'instance', 'kb', 'documents', 1.0, NULL,
                            'count', NULL)
                    """);
        }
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

    private static List<String> columnNames(DataSource dataSource, String table) throws Exception {
        List<String> names = new ArrayList<>();
        try (Connection connection = dataSource.getConnection();
                ResultSet columns = connection.getMetaData()
                        .getColumns(null, null, table, null)) {
            while (columns.next()) {
                names.add(columns.getString("COLUMN_NAME"));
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

    private static boolean indexExists(DataSource dataSource, String table, String index)
            throws Exception {
        try (Connection connection = dataSource.getConnection();
                ResultSet indexes = connection.getMetaData()
                        .getIndexInfo(null, null, table, false, false)) {
            while (indexes.next()) {
                if (index.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) {
                    return true;
                }
            }
            return false;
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
