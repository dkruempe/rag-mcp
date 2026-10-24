package org.example.kb.config;

import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Instant;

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
 * here because Derby DDL is not idempotent and both schemas (kb + Spring Batch)
 * would fail on the second start.
 */
@Component
public class DatabaseBootstrap implements InitializingBean {

    private static final Logger log = LoggerFactory.getLogger(DatabaseBootstrap.class);

    private static final String KB_SCHEMA = "db/schema.sql";
    private static final String BATCH_SCHEMA = "org/springframework/batch/core/schema-derby.sql";
    private static final String TERM_ALIAS_SEED = "db/seed-term-alias.sql";

    private final DataSource dataSource;

    public DatabaseBootstrap(DataSource dataSource) {
        this.dataSource = dataSource;
    }

    @Override
    public void afterPropertiesSet() {
        try (Connection connection = dataSource.getConnection()) {
            if (!tableExists(connection, "SOURCE")) {
                log.info("Creating kb schema");
                ScriptUtils.executeSqlScript(connection, new ClassPathResource(KB_SCHEMA));
            }
            if (!tableExists(connection, "BATCH_JOB_INSTANCE")) {
                log.info("Creating Spring Batch schema");
                ScriptUtils.executeSqlScript(connection, new ClassPathResource(BATCH_SCHEMA));
            }
            seedIndexState(connection);
            seedTermAliases(connection);
        } catch (SQLException e) {
            throw new IllegalStateException("Cannot bootstrap Derby schema: " + e.getMessage(), e);
        }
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
        try (Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM term_alias")) {
            rs.next();
            if (rs.getInt(1) > 0) {
                return;
            }
        }
        log.info("Seeding German/English query glossary");
        ScriptUtils.executeSqlScript(connection, new EncodedResource(
                new ClassPathResource(TERM_ALIAS_SEED), StandardCharsets.UTF_8));
    }
}
