package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Connection;
import java.sql.PreparedStatement;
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
            assertThat(rs.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
            assertThat(rs.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void recordsEveryMigrationStepExactlyOnce() throws Exception {
        DataSource dataSource = memoryDatabase();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        for (int version = 1; version <= DatabaseBootstrap.CURRENT_SCHEMA_VERSION; version++) {
            assertThat(versionRowCount(dataSource, version))
                    .as("schema_version row for v%d", version)
                    .isEqualTo(1);
        }
    }

    @Test
    void createsPageRangeColumnsOnAFreshDatabase() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(columnExists(dataSource, "CHUNK", "PAGE_FROM")).isTrue();
        assertThat(columnExists(dataSource, "CHUNK", "PAGE_TO")).isTrue();
    }

    @Test
    void migratesV1ToV2AndBackfillsChunkPagesFromTheSection() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        long docId = insertDocument(dataSource, "topic-1");
        long sectionId = insertSection(dataSource, docId, 412, 415);
        insertChunk(dataSource, docId, sectionId, 1);
        downgradeToVersion1(dataSource);

        assertThat(columnExists(dataSource, "CHUNK", "PAGE_FROM")).isFalse();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(columnExists(dataSource, "CHUNK", "PAGE_FROM")).isTrue();
        assertThat(columnExists(dataSource, "CHUNK", "PAGE_TO")).isTrue();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT page_from, page_to FROM chunk WHERE ordinal = 1")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(412);
            assertThat(rs.getInt(2)).isEqualTo(415);
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet versions = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            versions.next();
            assertThat(versions.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
            assertThat(versions.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void createsTheQueryLogTimestampIndexOnAFreshDatabase() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(indexExists(dataSource, "QUERY_LOG", "IX_QUERY_LOG_TS")).isTrue();
        assertThat(versionRowCount(dataSource, 12)).isEqualTo(1);
        assertThat(DatabaseBootstrap.CURRENT_SCHEMA_VERSION).isEqualTo(12);
    }

    @Test
    void migratesV11ToV12WithQueryLogTimestampIndexIdempotently() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP INDEX ix_query_log_ts");
            downgradeSchemaVersion(statement, 11);
        }
        assertThat(indexExists(dataSource, "QUERY_LOG", "IX_QUERY_LOG_TS")).isFalse();

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(indexExists(dataSource, "QUERY_LOG", "IX_QUERY_LOG_TS")).isTrue();
        assertThat(versionRowCount(dataSource, 12)).isEqualTo(1);
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
            assertThat(rs.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void migratesV10ToV11WithPageCountAndOutlineTable() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        long docId = insertDocument(dataSource, "pdf-topic");
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE document_outline");
            statement.executeUpdate("ALTER TABLE document DROP COLUMN page_count");
            downgradeSchemaVersion(statement, 10);
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(columnExists(dataSource, "DOCUMENT", "PAGE_COUNT")).isTrue();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("UPDATE document SET page_count = 42 WHERE id = " + docId);
            statement.executeUpdate("INSERT INTO document_outline "
                    + "(doc_id, ordinal, level, title, page) VALUES ("
                    + docId + ", 0, 1, 'Chapter', 3)");
            try (ResultSet rs = statement.executeQuery(
                    "SELECT page_count FROM document WHERE id = " + docId)) {
                rs.next();
                assertThat(rs.getInt(1)).isEqualTo(42);
            }
        }
    }

    @Test
    void migratesV4ToV5WithSourceColumnsPresentationAndAssetTable() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        long docId = insertDocument(dataSource, "text-topic");
        long sectionId = insertSection(dataSource, docId, null, null);
        insertChunk(dataSource, docId, sectionId, 1);
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE chunk DROP COLUMN source_line_start");
            statement.executeUpdate("ALTER TABLE chunk DROP COLUMN source_line_end");
            statement.executeUpdate("ALTER TABLE chunk DROP COLUMN presentation");
            statement.executeUpdate("DROP TABLE document_asset");
            downgradeSchemaVersion(statement, 4);
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(columnExists(dataSource, "CHUNK", "SOURCE_LINE_START")).isTrue();
        assertThat(columnExists(dataSource, "CHUNK", "SOURCE_LINE_END")).isTrue();
        assertThat(columnExists(dataSource, "CHUNK", "PRESENTATION")).isTrue();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            rs.next();
            assertThat(rs.getInt(1)).isGreaterThanOrEqualTo(1);
            assertThat(rs.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT source_line_start, source_line_end, presentation FROM chunk")) {
            rs.next();
            assertThat(rs.getObject("source_line_start")).isNull();
            assertThat(rs.getObject("source_line_end")).isNull();
            assertThat(rs.getString("presentation")).isNull();
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM document_asset")) {
            rs.next();
            assertThat(rs.getInt(1)).isZero();
        }
    }

    @Test
    void migratesV7ToV8WithStageTimingColumns() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN resolve_ms");
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN embedding_ms");
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN lucene_ms");
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN passage_rerank_ms");
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN cross_encoder_ms");
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN answerability_ms");
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN cache_hit");
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN coalesced");
            statement.executeUpdate("ALTER TABLE query_log DROP COLUMN attempts");
            downgradeSchemaVersion(statement, 7);
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(columnExists(dataSource, "QUERY_LOG", "EMBEDDING_MS")).isTrue();
        assertThat(columnExists(dataSource, "QUERY_LOG", "LUCENE_MS")).isTrue();
        assertThat(columnExists(dataSource, "QUERY_LOG", "ANSWERABILITY_MS")).isTrue();
        assertThat(columnExists(dataSource, "QUERY_LOG", "ATTEMPTS")).isTrue();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet versions = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            versions.next();
            assertThat(versions.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
            assertThat(versions.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void migratesV9ToV10WithOptimizerTablesAndIndexes() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE optimizer_candidate");
            statement.executeUpdate("DROP TABLE optimizer_run");
            statement.executeUpdate("DROP TABLE optimizer_policy");
            downgradeSchemaVersion(statement, 9);
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(tableExists(dataSource, "OPTIMIZER_POLICY")).isTrue();
        assertThat(tableExists(dataSource, "OPTIMIZER_RUN")).isTrue();
        assertThat(tableExists(dataSource, "OPTIMIZER_CANDIDATE")).isTrue();
        assertThat(indexExists(dataSource, "OPTIMIZER_RUN", "IX_OPTIMIZER_RUN_PRODUCT")).isTrue();
        assertThat(indexExists(dataSource, "OPTIMIZER_CANDIDATE",
                "IX_OPTIMIZER_CANDIDATE_RUN")).isTrue();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet versions = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            versions.next();
            assertThat(versions.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
            assertThat(versions.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void migratesV8ToV9WithRankingProfileTableAndIndex() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE ranking_profile");
            downgradeSchemaVersion(statement, 8);
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(tableExists(dataSource, "RANKING_PROFILE")).isTrue();
        assertThat(indexExists(dataSource, "RANKING_PROFILE", "IX_RANKING_PROFILE_UPDATED"))
                .isTrue();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO ranking_profile
                        (product, profile_json, rev, updated_at, updated_by)
                    VALUES ('db2', '{"version":1}', 1, CURRENT_TIMESTAMP, 'admin')
                    """);
        }
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM ranking_profile")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(1);
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet versions = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            versions.next();
            assertThat(versions.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
            assertThat(versions.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void migratesV5ToV6WithMetricSnapshotTableAndIndex() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE metric_snapshot");
            downgradeSchemaVersion(statement, 5);
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        assertThat(tableExists(dataSource, "METRIC_SNAPSHOT")).isTrue();
        assertThat(indexExists(dataSource, "METRIC_SNAPSHOT", "IX_METRIC_SNAPSHOT_LOOKUP"))
                .isTrue();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet versions = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            versions.next();
            assertThat(versions.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
            assertThat(versions.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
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

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM metric_snapshot")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(1);
        }
    }

    @Test
    void repeatedMigrationIsIdempotent() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        long docId = insertDocument(dataSource, "topic-1");
        long sectionId = insertSection(dataSource, docId, 412, 415);
        insertChunk(dataSource, docId, sectionId, 1);
        downgradeToVersion1(dataSource);

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT page_from, page_to FROM chunk WHERE ordinal = 1")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(412);
            assertThat(rs.getInt(2)).isEqualTo(415);
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet versions = statement.executeQuery(
                        "SELECT COUNT(*), MAX(version) FROM schema_version")) {
            versions.next();
            assertThat(versions.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
            assertThat(versions.getInt(2)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void keepsNullPagesNullDuringBackfill() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        long docId = insertDocument(dataSource, "topic-1");
        long sectionId = insertSection(dataSource, docId, null, null);
        insertChunk(dataSource, docId, sectionId, 1);
        downgradeToVersion1(dataSource);

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT page_from, page_to FROM chunk WHERE ordinal = 1")) {
            rs.next();
            assertThat(rs.getObject(1)).isNull();
            assertThat(rs.getObject(2)).isNull();
        }
    }

    @Test
    void upgradesAnOldQueryLogToTheAnswerabilityColumnsIdempotently() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        dropQueryLogDecisionColumns(dataSource);
        for (String column : QUERY_LOG_DECISION_COLUMNS) {
            assertThat(columnExists(dataSource, "QUERY_LOG", column)).isFalse();
        }
        // Production tables are not empty: the ALTER must keep old rows readable.
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO query_log (ts, query_text, mode, top_doc_id, hit_count, latency_ms)
                    VALUES (CURRENT_TIMESTAMP, 'legacy', 'keyword', 1, 1, 5)
                    """);
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        for (String column : QUERY_LOG_DECISION_COLUMNS) {
            assertThat(columnExists(dataSource, "QUERY_LOG", column))
                    .as(column)
                    .isTrue();
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("""
                        SELECT query_text, product, answerable, confidence, top_chunk_id
                          FROM query_log
                        """)) {
            rs.next();
            assertThat(rs.getString("query_text")).isEqualTo("legacy");
            assertThat(rs.getObject("product")).isNull();
            assertThat(rs.getObject("answerable")).isNull();
            assertThat(rs.getObject("confidence")).isNull();
            assertThat(rs.getObject("top_chunk_id")).isNull();
        }
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT MAX(version) FROM schema_version")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
    }

    @Test
    void rejectsANewerDatabaseSchemaVersion() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            downgradeSchemaVersion(statement, DatabaseBootstrap.CURRENT_SCHEMA_VERSION + 1);
        }

        assertThatThrownBy(() -> new DatabaseBootstrap(dataSource).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("newer than this binary");
    }

    @Test
    void baselinesADatabaseCreatedBeforeVersioning() throws Exception {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        long docId = insertDocument(dataSource, "legacy-topic");
        long sectionId = insertSection(dataSource, docId, 7, 9);
        insertChunk(dataSource, docId, sectionId, 1);
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("DROP TABLE skipped_item");
            statement.executeUpdate("DROP TABLE schema_version");
            statement.executeUpdate("ALTER TABLE chunk DROP COLUMN page_from");
            statement.executeUpdate("ALTER TABLE chunk DROP COLUMN page_to");
        }

        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        }
        assertThat(columnExists(dataSource, "CHUNK", "PAGE_FROM")).isTrue();
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT page_from, page_to FROM chunk WHERE ordinal = 1")) {
            rs.next();
            assertThat(rs.getInt(1)).isEqualTo(7);
            assertThat(rs.getInt(2)).isEqualTo(9);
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

    /** The v4 answerability columns; a v3 database does not have any of them. */
    private static final String[] QUERY_LOG_DECISION_COLUMNS = {
        "PRODUCT", "ANSWERABLE", "CONFIDENCE", "ANSWERABILITY_METHOD",
        "TOP_CHUNK_ID", "EXPANDED_QUERY", "TOP_SCORE", "RESULT_MODE"
    };

    private static void downgradeSchemaVersion(Statement statement, int version)
            throws Exception {
        statement.executeUpdate("DELETE FROM schema_version");
        statement.executeUpdate("INSERT INTO schema_version (version, applied_at, description) "
                + "VALUES (" + version + ", CURRENT_TIMESTAMP, 'test downgrade')");
    }

    private static void dropQueryLogDecisionColumns(DataSource dataSource) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            for (String column : QUERY_LOG_DECISION_COLUMNS) {
                statement.executeUpdate("ALTER TABLE query_log DROP COLUMN " + column);
            }
        }
    }

    /** Simulates a database that was created and versioned by the v1 binary. */
    private static void downgradeToVersion1(DataSource dataSource) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE chunk DROP COLUMN page_from");
            statement.executeUpdate("ALTER TABLE chunk DROP COLUMN page_to");
            statement.executeUpdate("DELETE FROM schema_version");
            statement.executeUpdate("INSERT INTO schema_version (version, applied_at, description) "
                    + "VALUES (1, CURRENT_TIMESTAMP, 'initial schema')");
        }
    }

    private static long insertDocument(DataSource dataSource, String externalId) throws Exception {
        try (Connection connection = dataSource.getConnection()) {
            long sourceId;
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO source (kind, name, base_uri, license_tag, config_json, enabled) "
                            + "VALUES ('PDF_DIR', ?, 'file:///docs', 'TEST', '{}', TRUE)",
                    Statement.RETURN_GENERATED_KEYS)) {
                insert.setString(1, "source-" + externalId);
                insert.executeUpdate();
                sourceId = generatedKey(insert);
            }
            try (PreparedStatement insert = connection.prepareStatement(
                    "INSERT INTO document (source_id, external_id, uri, title, product, lang,"
                            + " license_tag, content_hash, rev, status, fetched_at, updated_at) "
                            + "VALUES (?, ?, 'file:///docs/x.pdf', 'Doc', 'db2', 'en', 'TEST',"
                            + " 'hash', 1, 'ACTIVE', CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                    Statement.RETURN_GENERATED_KEYS)) {
                insert.setLong(1, sourceId);
                insert.setString(2, externalId);
                insert.executeUpdate();
                return generatedKey(insert);
            }
        }
    }

    private static long insertSection(DataSource dataSource, long docId, Integer pageFrom,
            Integer pageTo) throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO section (doc_id, ordinal, level, heading_path, page_from,"
                                + " page_to) VALUES (?, 0, 1, 'Doc > Topic', ?, ?)",
                        Statement.RETURN_GENERATED_KEYS)) {
            insert.setLong(1, docId);
            if (pageFrom == null) {
                insert.setNull(2, java.sql.Types.INTEGER);
            } else {
                insert.setInt(2, pageFrom);
            }
            if (pageTo == null) {
                insert.setNull(3, java.sql.Types.INTEGER);
            } else {
                insert.setInt(3, pageTo);
            }
            insert.executeUpdate();
            return generatedKey(insert);
        }
    }

    private static void insertChunk(DataSource dataSource, long docId, long sectionId, int ordinal)
            throws Exception {
        try (Connection connection = dataSource.getConnection();
                PreparedStatement insert = connection.prepareStatement(
                        "INSERT INTO chunk (doc_id, section_id, ordinal, text, token_count,"
                                + " chunk_hash, kind, line_start, line_end) "
                                + "VALUES (?, ?, ?, 'chunk text', 3, 'hash', 'PROSE', 10, 12)")) {
            insert.setLong(1, docId);
            insert.setLong(2, sectionId);
            insert.setInt(3, ordinal);
            insert.executeUpdate();
        }
    }

    private static long generatedKey(PreparedStatement statement) throws Exception {
        try (ResultSet keys = statement.getGeneratedKeys()) {
            keys.next();
            return keys.getLong(1);
        }
    }

    private static boolean tableExists(DataSource dataSource, String table) throws Exception {
        try (Connection connection = dataSource.getConnection();
                ResultSet tables = connection.getMetaData()
                        .getTables(null, "APP", table, new String[] {"TABLE"})) {
            return tables.next();
        }
    }

    private static boolean indexExists(DataSource dataSource, String table, String index)
            throws Exception {
        try (Connection connection = dataSource.getConnection();
                ResultSet indexes = connection.getMetaData()
                        .getIndexInfo(null, "APP", table, false, false)) {
            while (indexes.next()) {
                if (index.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) {
                    return true;
                }
            }
            return false;
        }
    }

    private static boolean columnExists(DataSource dataSource, String table, String column)
            throws Exception {
        try (Connection connection = dataSource.getConnection();
                ResultSet columns = connection.getMetaData()
                        .getColumns(null, "APP", table, column)) {
            return columns.next();
        }
    }

    private static int versionRowCount(DataSource dataSource, int version) throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery(
                        "SELECT COUNT(*) FROM schema_version WHERE version = " + version)) {
            rs.next();
            return rs.getInt(1);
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
