package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The admin history must behave identically on both supported databases. The
 * service tests use a mocked repository, so this test exercises the real SQL
 * (insert, update, ordering, null columns) on H2 and Derby.
 */
class AdminJobRepositoryTest {

    private static final Instant CREATED = Instant.parse("2026-10-26T08:00:00Z");
    private static final Instant STARTED = Instant.parse("2026-10-26T08:00:01Z");
    private static final Instant FINISHED = Instant.parse("2026-10-26T08:05:00Z");

    @Test
    void h2RoundTripsInsertUpdateAndHistory() {
        exerciseRepository(h2Database());
    }

    @Test
    void derbyRoundTripsInsertUpdateAndHistory() {
        exerciseRepository(derbyDatabase());
    }

    @Test
    void h2V3MigrationCreatesAdminJobIdempotently() {
        exerciseV3Migration(h2Database());
    }

    @Test
    void derbyV3MigrationCreatesAdminJobIdempotently() {
        exerciseV3Migration(derbyDatabase());
    }

    private static void exerciseRepository(DataSource dataSource) {
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        AdminJobRepository repository = new AdminJobRepository(JdbcClient.create(dataSource));

        AdminJob queued = job("job-1", AdminJobStatus.QUEUED, CREATED, null, null, 0, 0,
                "items", 0, null, null);
        repository.save(queued);

        AdminJob loaded = repository.findById("job-1").orElseThrow();
        assertThat(loaded).isEqualTo(queued);
        assertThat(loaded.paramsJson()).contains("O'Brien");
        assertThat(loaded.executionId()).isNull();
        assertThat(loaded.startedAt()).isNull();
        assertThat(loaded.finishedAt()).isNull();

        // Type and created_by/created_at are immutable; the update path only
        // changes the lifecycle columns.
        AdminJob running = new AdminJob("job-1", AdminJobType.PREFLIGHT, AdminJobStatus.RUNNING,
                queued.paramsJson(), "Running", "admin", CREATED, STARTED, null, 77L,
                3, 9, "documents", 1.5, 4L, "detail-1");
        repository.save(running);

        // A fresh repository instance represents a process/repository reload.
        AdminJobRepository reloaded = new AdminJobRepository(JdbcClient.create(dataSource));
        AdminJob stored = reloaded.findById("job-1").orElseThrow();
        assertThat(stored).isEqualTo(running);
        assertThat(stored.createdAt()).isEqualTo(CREATED);
        assertThat(stored.createdBy()).isEqualTo("admin");
        assertThat(stored.type()).isEqualTo(AdminJobType.PREFLIGHT);

        AdminJob completed = new AdminJob("job-1", AdminJobType.PREFLIGHT,
                AdminJobStatus.COMPLETED, queued.paramsJson(), "Completed", "admin",
                CREATED, STARTED, FINISHED, 77L, 9, 9, "documents", 2.25, null, "detail-2");
        repository.save(completed);

        AdminJob finished = reloaded.findById("job-1").orElseThrow();
        assertThat(finished).isEqualTo(completed);
        assertThat(finished.finishedAt()).isEqualTo(FINISHED);
        assertThat(finished.etaSeconds()).isNull();
        assertThat(finished.detail()).isEqualTo("detail-2");

        // A second job must be ordered by created_at, not insertion order.
        repository.save(job("job-2", AdminJobStatus.FAILED, CREATED.plusSeconds(60),
                STARTED, STARTED.plusSeconds(30), 0, 0, "items", 0, null, null));

        assertThat(repository.findRecent(1)).extracting(AdminJob::id)
                .containsExactly("job-2");
        assertThat(repository.findRecent(50)).extracting(AdminJob::id)
                .containsExactly("job-2", "job-1");
        // The limit is clamped to at least one row.
        assertThat(repository.findRecent(0)).hasSize(1);
        assertThat(repository.findById("missing")).isEmpty();
    }

    private static void exerciseV3Migration(DataSource dataSource) {
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        execute(dataSource, "DELETE FROM schema_version");
        execute(dataSource, "INSERT INTO schema_version (version, applied_at, description) "
                + "VALUES (2, CURRENT_TIMESTAMP, 'test downgrade')");
        execute(dataSource, "DROP TABLE admin_job");

        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        assertThat(maxSchemaVersion(dataSource))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        assertThat(adminJobTableExists(dataSource)).isTrue();

        // Re-running must not duplicate the version row or fail on the DDL.
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        assertThat(maxSchemaVersion(dataSource))
                .isEqualTo(DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        assertThat(count(dataSource, "schema_version WHERE version = "
                + DatabaseBootstrap.CURRENT_SCHEMA_VERSION)).isEqualTo(1);

        AdminJobRepository repository = new AdminJobRepository(JdbcClient.create(dataSource));
        repository.save(job("post-migration", AdminJobStatus.QUEUED, CREATED, null, null,
                0, 0, "items", 0, null, null));
        assertThat(repository.findById("post-migration")).isPresent();
    }

    private static AdminJob job(String id, AdminJobStatus status, Instant createdAt,
            Instant startedAt, Instant finishedAt, long processed, long total, String unit,
            double rate, Long eta, String detail) {
        return new AdminJob(id, AdminJobType.PREFLIGHT, status,
                "{\"source\":\"docs\",\"note\":\"O'Brien\"}", status == AdminJobStatus.QUEUED
                        ? "Queued" : "message for " + id,
                "admin", createdAt, startedAt, finishedAt, null, processed, total, unit, rate,
                eta, detail);
    }

    private static boolean adminJobTableExists(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection();
                ResultSet tables = connection.getMetaData()
                        .getTables(null, null, "ADMIN_JOB", new String[] {"TABLE"})) {
            return tables.next();
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static int maxSchemaVersion(DataSource dataSource) {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT MAX(version) FROM schema_version")) {
            rs.next();
            return rs.getInt(1);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static int count(DataSource dataSource, String fromWhere) {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("SELECT COUNT(*) FROM " + fromWhere)) {
            rs.next();
            return rs.getInt(1);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static void execute(DataSource dataSource, String sql) {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate(sql);
        } catch (Exception e) {
            throw new AssertionError(e);
        }
    }

    private static DataSource h2Database() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:kb-admin-job-" + System.nanoTime()
                + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        return dataSource;
    }

    private static DataSource derbyDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-admin-job-" + System.nanoTime() + ";create=true");
        return dataSource;
    }
}
