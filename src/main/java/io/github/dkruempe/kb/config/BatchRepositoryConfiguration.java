package io.github.dkruempe.kb.config;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;

import javax.sql.DataSource;

import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.support.JobRepositoryFactoryBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Spring Batch 6's {@code DefaultBatchConfiguration} defaults to a
 * {@code ResourcelessJobRepository}, so job executions are no longer persisted
 * once Boot 4/Batch 6 is used. That broke the admin ingest history,
 * {@code kb_ingest_status}, stale-execution recovery and the {@code last_ingest_*}
 * status keys: every run got id 1 and vanished with the JVM.
 *
 * <p>The metadata tables are created by {@link DatabaseBootstrap}; this bean
 * only wires the existing Derby/H2 DataSource into a JDBC repository.</p>
 */
@Configuration
class BatchRepositoryConfiguration {

    @Bean
    @Primary
    JobRepository jdbcJobRepository(DataSource dataSource,
            PlatformTransactionManager transactionManager) throws Exception {
        JobRepositoryFactoryBean factory = new JobRepositoryFactoryBean();
        factory.setDataSource(dataSource);
        factory.setTransactionManager(transactionManager);
        // Deployments created before Batch 6 have BATCH_JOB_SEQ for both the
        // job instance and the job execution incrementer; Batch 6's DDL splits
        // them into BATCH_JOB_INSTANCE_SEQ/BATCH_JOB_EXECUTION_SEQ. Use the
        // legacy names only when the new table is missing, so fresh databases
        // and upgraded ones both work without a manual migration.
        // H2 implements the Batch 6 incrementers as sequences, Derby as tables.
        // Check both object types; only a truly legacy database has neither.
        if (!hasIncrementer(dataSource, "BATCH_JOB_INSTANCE_SEQ")
                && hasIncrementer(dataSource, "BATCH_JOB_SEQ")) {
            factory.setJobInstanceIncrementerName("JOB_SEQ");
            factory.setJobExecutionIncrementerName("JOB_EXECUTION_SEQ");
            factory.setStepExecutionIncrementerName("STEP_EXECUTION_SEQ");
        }
        factory.afterPropertiesSet();
        return factory.getObject();
    }

    private static boolean hasIncrementer(DataSource dataSource, String name) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            if (DatabaseProduct.isH2(connection)) {
                // H2's metadata API does not expose sequences as tables. The
                // Batch 6 H2 schema always creates BATCH_*_SEQ sequences.
                return true;
            }
            // Derby's JDBC metadata call is unreliable for the Batch metadata
            // tables. Query the dictionary directly: Derby stores sequences in
            // SYS.SYSSEQUENCES and tables in SYS.SYSTABLES.
            try (var statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM SYS.SYSTABLES WHERE TABLENAME = ?")) {
                statement.setString(1, name);
                try (ResultSet result = statement.executeQuery()) {
                    if (result.next() && result.getLong(1) > 0) {
                        return true;
                    }
                }
            }
            try (var statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM SYS.SYSSEQUENCES WHERE SEQUENCENAME = ?")) {
                statement.setString(1, name);
                try (ResultSet result = statement.executeQuery()) {
                    return result.next() && result.getLong(1) > 0;
                }
            }
        }
    }
}
