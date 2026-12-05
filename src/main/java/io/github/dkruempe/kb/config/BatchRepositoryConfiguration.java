package io.github.dkruempe.kb.config;

import java.sql.Connection;
import java.sql.DatabaseMetaData;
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
        if (!hasTable(dataSource, "BATCH_JOB_INSTANCE_SEQ")) {
            factory.setJobInstanceIncrementerName("JOB_SEQ");
            factory.setJobExecutionIncrementerName("JOB_EXECUTION_SEQ");
            factory.setStepExecutionIncrementerName("STEP_EXECUTION_SEQ");
        }
        factory.afterPropertiesSet();
        return factory.getObject();
    }

    private static boolean hasTable(DataSource dataSource, String table) throws SQLException {
        try (Connection connection = dataSource.getConnection()) {
            DatabaseMetaData meta = connection.getMetaData();
            try (ResultSet tables = meta.getTables(null, null, table, new String[] {"TABLE"})) {
                if (tables.next()) {
                    return true;
                }
            }
            try (ResultSet tables = meta.getTables(null, connection.getSchema(), table,
                    new String[] {"TABLE"})) {
                return tables.next();
            }
        }
    }
}
