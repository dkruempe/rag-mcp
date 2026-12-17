package io.github.dkruempe.kb.config;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.core.io.ClassPathResource;
import org.springframework.core.io.support.EncodedResource;
import org.springframework.jdbc.datasource.init.ScriptUtils;
import org.springframework.stereotype.Component;

/**
 * Idempotent schema bootstrap. Spring Boot's script initializers cannot be used
 * here because the DDL is not idempotent and both schemas (kb + Spring Batch)
 * would fail on the second start. Derby is the default; an H2 URL selects the
 * Spring Batch H2 schema automatically.
 */
@Component
public class DatabaseBootstrap implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBootstrap.class);

    /** Schema version shipped by this binary. Bump when schema.sql changes incompatibly. */
    public static final int CURRENT_SCHEMA_VERSION = 12;

    private static final String KB_SCHEMA = "db/schema.sql";
    private static final String BATCH_SCHEMA_DERBY = "org/springframework/batch/core/schema-derby.sql";
    private static final String BATCH_SCHEMA_H2 = "org/springframework/batch/core/schema-h2.sql";
    private static final String TERM_ALIAS_SEED = "db/seed-term-alias.sql";

    private final DataSource dataSource;

    public DatabaseBootstrap(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void afterPropertiesSet() {
        try (Connection connection = dataSource.getConnection()) {
            String product = DatabaseProduct.name(connection);
            log.info("Bootstrapping {} schema", product);
            if (!tableExists(connection, "SOURCE")) {
                log.info("Creating kb schema");
                ScriptUtils.executeSqlScript(connection, new ClassPathResource(KB_SCHEMA));
            }
            if (!tableExists(connection, "BATCH_JOB_INSTANCE")) {
                log.info("Creating Spring Batch schema");
                ScriptUtils.executeSqlScript(connection,
                        new ClassPathResource(batchSchema(DatabaseProduct.isH2(product))));
            }
            verifySchemaVersion(connection);
            seedIndexState(connection);
            seedTermAliases(connection);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot bootstrap database schema: " + e.getMessage(), e);
        }
    }

    private static String batchSchema(boolean h2) {
        return h2 ? BATCH_SCHEMA_H2 : BATCH_SCHEMA_DERBY;
    }

    private boolean tableExists(Connection connection, String tableName) throws SQLException {
        DatabaseMetaData metaData = connection.getMetaData();
        try (ResultSet tables = metaData.getTables(null, null, tableName, new String[] {"TABLE"})) {
            if (tables.next()) {
                return true;
            }
        }
        try (ResultSet tables = metaData.getTables(null, "APP", tableName, new String[] {"TABLE"})) {
            return tables.next();
        }
    }

    private void verifySchemaVersion(Connection connection) throws SQLException {
        boolean hasVersionTable = tableExists(connection, "SCHEMA_VERSION");
        Set<Integer> applied = hasVersionTable ? readSchemaVersions(connection) : Set.of();
        Integer recorded = applied.isEmpty() ? null : Collections.max(applied);

        if (recorded != null && recorded > CURRENT_SCHEMA_VERSION) {
            throw new IllegalStateException("Database schema version " + recorded
                    + " is newer than this binary (" + CURRENT_SCHEMA_VERSION + "). "
                    + "Use a newer kb binary or restore a matching backup.");
        }

        if (!hasVersionTable) {
            log.info("Creating schema_version for a database bootstrapped before versioning");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE schema_version (
                          version       INT NOT NULL PRIMARY KEY,
                          applied_at    TIMESTAMP NOT NULL,
                          description   VARCHAR(500)
                        )
                        """);
            }
        }

        // Every step is idempotent by contract and runs on every start. That heals a
        // partially applied migration after a crash. The version rows below record
        // which steps this database has seen; a step that cannot be made idempotent
        // must check `applied` itself and run only once.
        List<MigrationStep> steps = migrationSteps(applied);
        for (MigrationStep step : steps) {
            try {
                step.migration().apply(connection);
            } catch (SQLException e) {
                throw new IllegalStateException("Schema migration v" + step.version()
                        + " (" + step.description() + ") failed: " + e.getMessage(), e);
            }
        }

        List<String> newlyApplied = new ArrayList<>();
        for (MigrationStep step : steps) {
            if (!applied.contains(step.version())) {
                recordSchemaVersion(connection, step.version(), step.description());
                newlyApplied.add("v" + step.version());
            }
        }
        if (!newlyApplied.isEmpty()) {
            log.info("Schema version {} recorded (steps: {})", CURRENT_SCHEMA_VERSION,
                    String.join(", ", newlyApplied));
        }
    }

    /**
     * Ordered, additive schema history. Version 1 is {@code db/schema.sql}; the
     * later steps upgrade databases created by an older binary. Keep the list
     * append-only and bump {@link #CURRENT_SCHEMA_VERSION} with the last step.
     */
    private List<MigrationStep> migrationSteps(Set<Integer> applied) {
        return List.of(
                new MigrationStep(1, "initial schema", this::ensureSkippedItemTable),
                new MigrationStep(2, "chunk page ranges",
                        connection -> migrateChunkPageRanges(connection, applied)),
                new MigrationStep(3, "admin job history", this::ensureAdminJobTable),
                new MigrationStep(4, "query log decision columns",
                        this::ensureQueryLogColumns),
                new MigrationStep(5, "source locators, presentation and document assets",
                        connection -> {
                            ensureSourcePresentationColumns(connection);
                            ensureDocumentAssetTable(connection);
                        }),
                new MigrationStep(6, "metric snapshots", this::ensureMetricSnapshotTable),
                new MigrationStep(7, "document asset descriptions",
                        this::ensureDocumentAssetDescription),
                new MigrationStep(8, "query log stage timings",
                        this::ensureQueryLogTimingColumns),
                new MigrationStep(9, "per-product ranking profiles",
                        this::ensureRankingProfileTable),
                new MigrationStep(10, "optimizer policies, runs and candidates",
                        this::ensureOptimizerTables),
                new MigrationStep(11, "persisted PDF page count and outline",
                        connection -> {
                            ensureDocumentPageCount(connection);
                            ensureDocumentOutlineTable(connection);
                        }),
                new MigrationStep(12, "query log timestamp index",
                        this::ensureQueryLogTimestampIndex));
    }

    /** One additive, idempotent schema step. */
    private record MigrationStep(int version, String description, Migration migration) {
    }

    @FunctionalInterface
    private interface Migration {
        void apply(Connection connection) throws SQLException;
    }

    private void recordSchemaVersion(Connection connection, int version, String description)
            throws SQLException {
        try (var insert = connection.prepareStatement(
                "INSERT INTO schema_version (version, applied_at, description) VALUES (?, ?, ?)")) {
            insert.setInt(1, version);
            insert.setTimestamp(2, java.sql.Timestamp.from(Instant.now()));
            insert.setString(3, description);
            insert.executeUpdate();
        }
    }

    /**
     * Additive v2 migration: per-chunk page ranges. Backfills from the section
     * range because that is the only page information v1 stored. Idempotent:
     * missing columns are added once, and the backfill only touches chunks whose
     * page range is still unknown.
     */
    private void migrateChunkPageRanges(Connection connection, Set<Integer> applied)
            throws SQLException {
        if (!tableExists(connection, "CHUNK")) {
            return;
        }
        // The backfill scans the whole chunk table. Once version 2 is recorded and
        // both columns exist there is nothing left to do; re-running it on every
        // start would add a full-table update to the boot path.
        if (applied.contains(2) && columnExists(connection, "CHUNK", "PAGE_FROM")
                && columnExists(connection, "CHUNK", "PAGE_TO")) {
            return;
        }
        addColumnIfMissing(connection, "CHUNK", "PAGE_FROM", "INT");
        addColumnIfMissing(connection, "CHUNK", "PAGE_TO", "INT");

        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    UPDATE chunk
                       SET page_from = (SELECT s.page_from FROM section s WHERE s.id = chunk.section_id),
                           page_to   = (SELECT s.page_to   FROM section s WHERE s.id = chunk.section_id)
                     WHERE section_id IS NOT NULL
                       AND page_from IS NULL
                       AND page_to IS NULL
                    """);
        }
    }

    private void addColumnIfMissing(Connection connection, String tableName, String columnName,
            String type) throws SQLException {
        if (columnExists(connection, tableName, columnName)) {
            return;
        }
        log.info("Adding column {}.{}", tableName, columnName);
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE " + tableName + " ADD COLUMN "
                    + columnName + " " + type);
        }
    }

    private boolean columnExists(Connection connection, String tableName, String columnName)
            throws SQLException {
        DatabaseMetaData metaData = connection.getMetaData();
        for (String schema : new String[] {null, "APP"}) {
            try (ResultSet columns = metaData.getColumns(null, schema, tableName, columnName)) {
                if (columns.next()) {
                    return true;
                }
            }
        }
        return false;
    }

    private Set<Integer> readSchemaVersions(Connection connection) throws SQLException {
        Set<Integer> versions = new HashSet<>();
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT version FROM schema_version")) {
            while (rs.next()) {
                versions.add(rs.getInt(1));
            }
        }
        return versions;
    }

    /** Additive v1 table for databases whose schema was created before versioning. */
    /** Additive v11: physical page count for paginated documents. */
    private void ensureDocumentPageCount(Connection connection) throws SQLException {
        if (columnExists(connection, "DOCUMENT", "PAGE_COUNT")) {
            return;
        }
        log.info("Adding document.page_count");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("ALTER TABLE document ADD COLUMN page_count INT");
        }
    }

    /** Additive v11: persisted bookmark tree; rows are replaced per document. */
    private void ensureDocumentOutlineTable(Connection connection) throws SQLException {
        if (tableExists(connection, "DOCUMENT_OUTLINE")) {
            return;
        }
        log.info("Creating document_outline table");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE document_outline (
                      doc_id     BIGINT NOT NULL REFERENCES document(id),
                      ordinal    INT NOT NULL,
                      level      INT NOT NULL,
                      title      VARCHAR(512) NOT NULL,
                      page       INT,
                      CONSTRAINT pk_document_outline PRIMARY KEY (doc_id, ordinal)
                    )
                    """);
        }
    }

    private void ensureSkippedItemTable(Connection connection) throws SQLException {
        if (tableExists(connection, "SKIPPED_ITEM")) {
            return;
        }
        log.info("Creating skipped_item table");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE skipped_item (
                      id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                      doc_id        BIGINT,
                      source_id     BIGINT,
                      external_id   VARCHAR(512),
                      reason        VARCHAR(2000) NOT NULL,
                      failed_at     TIMESTAMP NOT NULL,
                      retry_count   INT NOT NULL DEFAULT 0,
                      resolved      BOOLEAN NOT NULL DEFAULT FALSE
                    )
                    """);
        }
    }

    /** Additive v3 table for web-triggered admin job history. */
    private void ensureAdminJobTable(Connection connection) throws SQLException {
        if (tableExists(connection, "ADMIN_JOB")) {
            return;
        }
        log.info("Creating admin_job table");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE admin_job (
                      id              VARCHAR(36) NOT NULL PRIMARY KEY,
                      type            VARCHAR(32) NOT NULL,
                      status          VARCHAR(16) NOT NULL,
                      params_json     VARCHAR(4000),
                      message         VARCHAR(1000),
                      created_by      VARCHAR(200),
                      created_at      TIMESTAMP NOT NULL,
                      started_at      TIMESTAMP,
                      finished_at     TIMESTAMP,
                      execution_id    BIGINT,
                      processed       BIGINT NOT NULL DEFAULT 0,
                      total           BIGINT NOT NULL DEFAULT 0,
                      unit            VARCHAR(32),
                      rate_per_second DOUBLE NOT NULL DEFAULT 0,
                      eta_seconds     BIGINT,
                      detail          VARCHAR(2000)
                    )
                    """);
        }
    }

    /**
     * Additive v4 migration: the answerability decision columns on {@code query_log}.
     * The table exists in every installation, so the schema script alone cannot
     * upgrade it. Runs on every start and adds only the columns the database is
     * missing, which keeps it idempotent for both Derby and H2.
     */
    private void ensureQueryLogColumns(Connection connection) throws SQLException {
        if (!tableExists(connection, "QUERY_LOG")) {
            return;
        }
        addColumnIfMissing(connection, "QUERY_LOG", "PRODUCT", "VARCHAR(64)");
        addColumnIfMissing(connection, "QUERY_LOG", "ANSWERABLE", "BOOLEAN");
        addColumnIfMissing(connection, "QUERY_LOG", "CONFIDENCE", "DOUBLE");
        addColumnIfMissing(connection, "QUERY_LOG", "ANSWERABILITY_METHOD", "VARCHAR(64)");
        addColumnIfMissing(connection, "QUERY_LOG", "TOP_CHUNK_ID", "BIGINT");
        addColumnIfMissing(connection, "QUERY_LOG", "EXPANDED_QUERY", "VARCHAR(2000)");
        addColumnIfMissing(connection, "QUERY_LOG", "TOP_SCORE", "DOUBLE");
        addColumnIfMissing(connection, "QUERY_LOG", "RESULT_MODE", "VARCHAR(16)");
    }

    /**
     * Additive v12 migration: index on {@code query_log(ts)} so retention and
     * status aggregates over old rows do not scan the whole table. Fresh
     * databases get the index from {@code db/schema.sql}; existing databases
     * get it here idempotently.
     */
    private void ensureQueryLogTimestampIndex(Connection connection) throws SQLException {
        if (!tableExists(connection, "QUERY_LOG")) {
            return;
        }
        if (!indexExists(connection, "QUERY_LOG", "IX_QUERY_LOG_TS")) {
            log.info("Creating query_log timestamp index");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("CREATE INDEX ix_query_log_ts ON query_log (ts)");
            }
        }
    }

    /**
     * Additive v8 migration: per-stage search timings. NULL on old rows and on
     * stages that did not run; the total latency_ms keeps its historical
     * definition.
     */
    private void ensureQueryLogTimingColumns(Connection connection) throws SQLException {
        if (!tableExists(connection, "QUERY_LOG")) {
            return;
        }
        addColumnIfMissing(connection, "QUERY_LOG", "RESOLVE_MS", "INT");
        addColumnIfMissing(connection, "QUERY_LOG", "EMBEDDING_MS", "INT");
        addColumnIfMissing(connection, "QUERY_LOG", "LUCENE_MS", "INT");
        addColumnIfMissing(connection, "QUERY_LOG", "PASSAGE_RERANK_MS", "INT");
        addColumnIfMissing(connection, "QUERY_LOG", "CROSS_ENCODER_MS", "INT");
        addColumnIfMissing(connection, "QUERY_LOG", "ANSWERABILITY_MS", "INT");
        addColumnIfMissing(connection, "QUERY_LOG", "CACHE_HIT", "BOOLEAN");
        addColumnIfMissing(connection, "QUERY_LOG", "COALESCED", "BOOLEAN");
        addColumnIfMissing(connection, "QUERY_LOG", "ATTEMPTS", "INT");
    }

    /**
     * Additive v5 migration: source line locators plus the pre-rendered chunk
     * presentation. Old rows keep {@code NULL} and the UI falls back to the
     * previous plain-text rendering.
     */
    private void ensureSourcePresentationColumns(Connection connection) throws SQLException {
        if (!tableExists(connection, "CHUNK")) {
            return;
        }
        addColumnIfMissing(connection, "CHUNK", "SOURCE_LINE_START", "INT");
        addColumnIfMissing(connection, "CHUNK", "SOURCE_LINE_END", "INT");
        addColumnIfMissing(connection, "CHUNK", "PRESENTATION", "CLOB");
    }

    /** Additive v5 table for locally captured text-source assets (images). */
    private void ensureDocumentAssetTable(Connection connection) throws SQLException {
        if (tableExists(connection, "DOCUMENT_ASSET")) {
            return;
        }
        log.info("Creating document_asset table");
        try (Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    CREATE TABLE document_asset (
                      doc_id        BIGINT NOT NULL REFERENCES document(id),
                      logical_path  VARCHAR(1000) NOT NULL,
                      blob_path     VARCHAR(1000) NOT NULL,
                      mime          VARCHAR(100) NOT NULL,
                      size          BIGINT NOT NULL,
                      CONSTRAINT pk_document_asset PRIMARY KEY (doc_id, logical_path)
                    )
                    """);
        }
    }

    /** Additive v7 column: diagram token text for chunk association. */
    private void ensureDocumentAssetDescription(Connection connection) throws SQLException {
        if (!tableExists(connection, "DOCUMENT_ASSET")) {
            return;
        }
        addColumnIfMissing(connection, "DOCUMENT_ASSET", "DESCRIPTION", "VARCHAR(4000)");
    }

    /**
     * Additive v6 table for persistent status/metric snapshots. Fresh databases
     * get it from {@code db/schema.sql}; older databases get the table and its
     * lookup index here. {@code source}/{@code scope} are the extension point for
     * later writers (junit, homeassistant, per-source metrics).
     */
    private void ensureMetricSnapshotTable(Connection connection) throws SQLException {
        if (!tableExists(connection, "METRIC_SNAPSHOT")) {
            log.info("Creating metric_snapshot table");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE metric_snapshot (
                          id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                          captured_at   TIMESTAMP NOT NULL,
                          scope         VARCHAR(64) NOT NULL,
                          source        VARCHAR(64) NOT NULL,
                          metric        VARCHAR(128) NOT NULL,
                          "value"       DOUBLE,
                          text_value    VARCHAR(2000),
                          unit          VARCHAR(32),
                          attributes    CLOB
                        )
                        """);
            }
        }
        if (!indexExists(connection, "METRIC_SNAPSHOT", "IX_METRIC_SNAPSHOT_LOOKUP")) {
            log.info("Creating metric_snapshot lookup index");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE INDEX ix_metric_snapshot_lookup
                            ON metric_snapshot (source, metric, captured_at)
                        """);
            }
        }
    }

    private void ensureOptimizerTables(Connection connection) throws SQLException {
        if (!tableExists(connection, "OPTIMIZER_POLICY")) {
            log.info("Creating optimizer_policy table");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE optimizer_policy (
                          name          VARCHAR(128) NOT NULL PRIMARY KEY,
                          policy_json   CLOB NOT NULL,
                          rev           BIGINT NOT NULL,
                          updated_at    TIMESTAMP NOT NULL,
                          updated_by    VARCHAR(128) NOT NULL
                        )
                        """);
            }
        }
        if (!tableExists(connection, "OPTIMIZER_RUN")) {
            log.info("Creating optimizer_run table");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE optimizer_run (
                          id                         VARCHAR(36) NOT NULL PRIMARY KEY,
                          product                    VARCHAR(64) NOT NULL,
                          eval_file                  VARCHAR(256) NOT NULL,
                          policy_json                CLOB NOT NULL,
                          baseline_json              CLOB,
                          baseline_ranking_rev       BIGINT NOT NULL DEFAULT 0,
                          baseline_profile_json      CLOB,
                          yaml_profile_hash          VARCHAR(64),
                          status                     VARCHAR(16) NOT NULL,
                          job_id                     VARCHAR(36),
                          corpus_fingerprint         VARCHAR(1024),
                          created_by                 VARCHAR(128) NOT NULL,
                          created_at                 TIMESTAMP NOT NULL,
                          started_at                 TIMESTAMP,
                          finished_at                TIMESTAMP,
                          recommendation_candidate_id BIGINT,
                          applied_candidate_id       BIGINT,
                          applied_at                 TIMESTAMP,
                          applied_by                 VARCHAR(128),
                          applied_rev                BIGINT,
                          applied_fingerprint        VARCHAR(1024),
                          discarded_at               TIMESTAMP,
                          rev                        BIGINT NOT NULL DEFAULT 0
                        )
                        """);
            }
        }
        if (!tableExists(connection, "OPTIMIZER_CANDIDATE")) {
            log.info("Creating optimizer_candidate table");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE optimizer_candidate (
                          id            BIGINT NOT NULL GENERATED ALWAYS AS IDENTITY PRIMARY KEY,
                          run_id        VARCHAR(36) NOT NULL,
                          seq           INT NOT NULL,
                          stage         VARCHAR(16) NOT NULL,
                          profile_json  CLOB NOT NULL,
                          metrics_json  CLOB,
                          feasible      BOOLEAN NOT NULL DEFAULT FALSE,
                          score         DOUBLE NOT NULL DEFAULT 0,
                          note          VARCHAR(2000),
                          captured_at   TIMESTAMP NOT NULL
                        )
                        """);
            }
        }
        if (!indexExists(connection, "OPTIMIZER_RUN", "IX_OPTIMIZER_RUN_PRODUCT")) {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE INDEX ix_optimizer_run_product
                            ON optimizer_run (product, created_at)
                        """);
            }
        }
        if (!indexExists(connection, "OPTIMIZER_CANDIDATE", "IX_OPTIMIZER_CANDIDATE_RUN")) {
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE INDEX ix_optimizer_candidate_run
                            ON optimizer_candidate (run_id, seq)
                        """);
            }
        }
    }

    /**
     * Additive v9 table for admin-managed per-product ranking profiles. Fresh
     * databases get it from {@code db/schema.sql}; older databases get the table
     * and its lookup index here.
     */
    private void ensureRankingProfileTable(Connection connection) throws SQLException {
        if (!tableExists(connection, "RANKING_PROFILE")) {
            log.info("Creating ranking_profile table");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE TABLE ranking_profile (
                          product       VARCHAR(64) NOT NULL PRIMARY KEY,
                          profile_json  CLOB NOT NULL,
                          rev           BIGINT NOT NULL,
                          updated_at    TIMESTAMP NOT NULL,
                          updated_by    VARCHAR(128) NOT NULL
                        )
                        """);
            }
        }
        if (!indexExists(connection, "RANKING_PROFILE", "IX_RANKING_PROFILE_UPDATED")) {
            log.info("Creating ranking_profile updated index");
            try (Statement statement = connection.createStatement()) {
                statement.executeUpdate("""
                        CREATE INDEX ix_ranking_profile_updated
                            ON ranking_profile (updated_at)
                        """);
            }
        }
    }

    private boolean indexExists(Connection connection, String tableName, String indexName)
            throws SQLException {
        DatabaseMetaData metaData = connection.getMetaData();
        for (String schema : new String[] {null, "APP"}) {
            try (ResultSet indexes = metaData.getIndexInfo(null, schema, tableName, false, false)) {
                while (indexes.next()) {
                    if (indexName.equalsIgnoreCase(indexes.getString("INDEX_NAME"))) {
                        return true;
                    }
                }
            }
        }
        return false;
    }

    private void seedIndexState(Connection connection) throws SQLException {
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM index_state")) {
            rs.next();
            if (rs.getInt(1) == 0) {
                try (var insert = connection.prepareStatement(
                        "INSERT INTO index_state (id, derby_rev, lucene_gen, chunk_count, updated_at)"
                                + " VALUES (1, 0, 0, 0, ?)")) {
                    insert.setTimestamp(1, java.sql.Timestamp.from(Instant.now()));
                    insert.executeUpdate();
                }
            }
        }
    }

    private void seedTermAliases(Connection connection) throws SQLException {
        // The seed script is idempotent (INSERT ... WHERE NOT EXISTS), so it runs
        // on every start. That is how new glossary terms reach an existing
        // database without a schema migration or a manual re-seed.
        log.info("Applying German/English query glossary seeds");
        ScriptUtils.executeSqlScript(connection, new EncodedResource(
                new ClassPathResource(TERM_ALIAS_SEED), StandardCharsets.UTF_8));
    }
}
