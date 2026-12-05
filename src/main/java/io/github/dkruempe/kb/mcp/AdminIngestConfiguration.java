package io.github.dkruempe.kb.mcp;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.launch.support.TaskExecutorJobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.task.SimpleAsyncTaskExecutor;

/**
 * Wires the admin-only ingest tool. Outside serve mode (stdio/batch) and without
 * {@code kb.admin.enabled=true} no bean exists, so {@code kb_ingest} is absent from
 * {@code tools/list} rather than merely rejecting calls.
 *
 * <p>The launcher is a private instance with its own virtual-thread executor, so CLI
 * modes keep their launcher while admin launches return as soon as the job execution
 * is registered and the job continues in the background.</p>
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminIngestConfiguration {

    @Bean
    public AdminIngestService adminIngestService(JobRepository jobRepository,
            @Qualifier("ingestJob") Job ingestJob, JobExplorer jobExplorer,
            SourceRepository sources, KbProperties properties) throws Exception {
        SimpleAsyncTaskExecutor executor = new SimpleAsyncTaskExecutor("kb-admin-ingest-");
        executor.setVirtualThreads(true);
        TaskExecutorJobLauncher launcher = new TaskExecutorJobLauncher();
        launcher.setJobRepository(jobRepository);
        launcher.setTaskExecutor(executor);
        launcher.afterPropertiesSet();
        return new AdminIngestService(launcher, ingestJob, jobExplorer, jobRepository, sources,
                properties);
    }

    /**
     * Clears ingest executions that a previous JVM left in a running state before
     * any new {@code kb_ingest} call is rejected by the "already running" guard.
     */
    @Bean
    public ApplicationRunner staleIngestExecutionRecovery(AdminIngestService service) {
        return args -> service.recoverStaleExecutions();
    }
}
