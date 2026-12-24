package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicReference;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.index.IndexMaintenanceService;
import io.github.dkruempe.kb.ingest.preflight.PreflightReport;
import io.github.dkruempe.kb.ingest.preflight.PreflightService;
import io.github.dkruempe.kb.mcp.AdminIngestException;
import io.github.dkruempe.kb.mcp.AdminIngestService;
import io.github.dkruempe.kb.ops.BackupService;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.ObjectProvider;

class MutationCoordinatorTest {

    private static final PreflightReport EMPTY_REPORT = new PreflightReport(1, 0, List.of());

    @TempDir
    Path home;

    private final MaintenanceGuard guard = new MaintenanceGuard();
    private final AdminJobRepository repository = mock(AdminJobRepository.class);
    private final AdminAudit audit = mock(AdminAudit.class);
    private final IndexMaintenanceService maintenance = mock(IndexMaintenanceService.class);
    private final BackupService backups = mock(BackupService.class);
    private final EvalRunner evals = mock(EvalRunner.class);
    private final PreflightService preflight = mock(PreflightService.class);
    private final SourceRepository sources = mock(SourceRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SkippedItemRepository skipped = mock(SkippedItemRepository.class);
    private final IngestProgressTracker progress = mock(IngestProgressTracker.class);
    private final JobExplorer jobExplorer = mock(JobExplorer.class);
    private final ObjectProvider<JobOperator> operator = mock(ObjectProvider.class);
    private final ObjectProvider<AdminIngestService> ingestProvider = mock(ObjectProvider.class);
    private final KbProperties properties = new KbProperties();
    private final ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor();
    private final Map<String, AdminJob> stored = new LinkedHashMap<>();

    private AdminJobService service;

    @BeforeEach
    void setUp() {
        properties.setHome(home.toString());
        properties.getAdmin().setEnabled(true);
        when(repository.findById(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get(invocation.getArgument(0))));
        when(repository.findRecent(anyInt())).thenAnswer(invocation -> List.copyOf(stored.values()));
        org.mockito.Mockito.doAnswer(invocation -> {
            AdminJob job = invocation.getArgument(0);
            stored.put(job.id(), job);
            return null;
        }).when(repository).save(any());
        when(jobExplorer.findRunningJobExecutions("ingestJob")).thenReturn(Set.of());
        when(ingestProvider.getIfAvailable()).thenReturn(null);
        service = new AdminJobService(repository, audit, ingestProvider, maintenance, backups,
                evals, preflight, sources, documents, skipped, progress, jobExplorer, operator,
                properties, executor);
        service.setMaintenanceGuard(guard);
    }

    @AfterEach
    void close() {
        service.close();
    }

    @Test
    void activeDirectIngestRejectsAdminMutationsAndReleasesWhenFinished() throws Exception {
        JobExecution running = execution(BatchStatus.STARTED);
        JobExecution completed = execution(BatchStatus.COMPLETED);
        AtomicReference<JobExecution> current = new AtomicReference<>(running);
        when(jobExplorer.getJobExecution(42L)).thenAnswer(invocation -> current.get());
        JobLauncher launcher = mock(JobLauncher.class);
        when(launcher.run(any(Job.class), any(JobParameters.class)))
                .thenAnswer(invocation -> new JobExecution(42L,
                        new JobInstance(42L, "ingestJob"), invocation.getArgument(1)));
        AdminIngestService ingest = new AdminIngestService(launcher, mock(Job.class),
                jobExplorer, mock(JobRepository.class), sources, properties);
        ingest.setMaintenanceGuard(guard);

        AdminIngestService.IngestLaunch launch = ingest.launch(null, false, "127.0.0.1");

        assertThat(launch.executionId()).isEqualTo(42L);
        assertThat(guard.isExclusiveActive()).isTrue();
        for (Map.Entry<AdminJobType, Map<String, String>> attempt : List.of(
                Map.entry(AdminJobType.REBUILD_INDEX, Map.<String, String>of()),
                Map.entry(AdminJobType.BACKUP, Map.<String, String>of()),
                Map.entry(AdminJobType.DOCUMENT_STATUS,
                        Map.of("document", "1", "enabled", "false")),
                Map.entry(AdminJobType.OPTIMIZE, Map.of("runId", "run-1")))) {
            assertThatThrownBy(() -> service.start(attempt.getKey(), attempt.getValue(), "tester"))
                    .as(attempt.getKey().name())
                    .isInstanceOf(AdminJobConflictException.class);
        }
        assertThat(service.isBusy()).isFalse();
        verify(repository, never()).save(any());

        current.set(completed);
        awaitGuardReleased();
        when(maintenance.rebuild()).thenReturn(1L);
        AdminJob admin = service.start(AdminJobType.REBUILD_INDEX, Map.of(), "tester");
        assertThat(admin.type()).isEqualTo(AdminJobType.REBUILD_INDEX);
        assertThat(awaitFinished(admin.id()).status()).isEqualTo(AdminJobStatus.COMPLETED);
    }

    @Test
    void activeAdminJobRejectsDirectIngestLaunch() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(preflight.inspect(any(), anyInt(), anyInt())).thenAnswer(invocation -> {
            entered.countDown();
            release.await();
            return EMPTY_REPORT;
        });
        AdminJob job = service.start(AdminJobType.PREFLIGHT, Map.of(), "tester");
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        JobLauncher launcher = mock(JobLauncher.class);
        AdminIngestService ingest = new AdminIngestService(launcher, mock(Job.class),
                jobExplorer, mock(JobRepository.class), sources, properties);
        ingest.setMaintenanceGuard(guard);

        assertThatThrownBy(() -> ingest.launch(null, false, "127.0.0.1"))
                .isInstanceOf(AdminIngestException.class)
                .hasMessageContaining("already running");
        verify(launcher, never()).run(any(), any());

        release.countDown();
        awaitFinished(job.id());
    }

    @Test
    void directIngestAndAdminJobCannotBothActivate() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        when(preflight.inspect(any(), anyInt(), anyInt())).thenAnswer(invocation -> {
            release.await();
            return EMPTY_REPORT;
        });
        JobExecution running = execution(BatchStatus.STARTED);
        JobExecution completed = execution(BatchStatus.COMPLETED);
        // Keep the ingest lease held until the test releases it. If the fake
        // execution completed immediately, a direct-ingest attempt could finish
        // and release the guard before the admin attempt acquired it, so both
        // calls succeed sequentially and the XOR assertion becomes flaky.
        when(jobExplorer.getJobExecution(43L))
                .thenAnswer(invocation -> release.getCount() > 0 ? running : completed);
        JobLauncher launcher = mock(JobLauncher.class);
        when(launcher.run(any(Job.class), any(JobParameters.class)))
                .thenAnswer(invocation -> new JobExecution(43L,
                        new JobInstance(43L, "ingestJob"), invocation.getArgument(1)));
        AdminIngestService ingest = new AdminIngestService(launcher, mock(Job.class),
                jobExplorer, mock(JobRepository.class), sources, properties);
        ingest.setMaintenanceGuard(guard);

        ExecutorService callers = Executors.newFixedThreadPool(2);
        try {
            CountDownLatch go = new CountDownLatch(1);
            var adminAttempt = callers.submit(() -> {
                go.await();
                try {
                    return service.start(AdminJobType.PREFLIGHT, Map.of(), "racer");
                } catch (RuntimeException e) {
                    return null;
                }
            });
            var ingestAttempt = callers.submit(() -> {
                go.await();
                try {
                    return ingest.launch(null, false, "127.0.0.1");
                } catch (RuntimeException e) {
                    return null;
                }
            });
            go.countDown();
            boolean adminWon = adminAttempt.get(5, TimeUnit.SECONDS) != null;
            boolean ingestWon = ingestAttempt.get(5, TimeUnit.SECONDS) != null;

            assertThat(adminWon ^ ingestWon).isTrue();
            release.countDown();
            awaitGuardReleasedAfterJob();
        } finally {
            release.countDown();
            callers.shutdownNow();
            Thread.sleep(50);
        }
    }

    private void awaitGuardReleased() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline && guard.isExclusiveActive()) {
            Thread.sleep(25);
        }
        assertThat(guard.isExclusiveActive()).isFalse();
    }

    private void awaitGuardReleasedAfterJob() throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline && (guard.isExclusiveActive() || service.isBusy())) {
            Thread.sleep(25);
        }
        assertThat(guard.isExclusiveActive()).isFalse();
        assertThat(service.isBusy()).isFalse();
    }

    private AdminJob awaitFinished(String id) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            AdminJob job = service.get(id);
            AdminJob persisted = stored.get(id);
            if (job != null && !job.running() && persisted != null && !persisted.running()) {
                return job;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Admin job did not finish: " + id);
    }

    private static JobExecution execution(BatchStatus status) {
        JobExecution execution = mock(JobExecution.class);
        when(execution.getStatus()).thenReturn(status);
        return execution;
    }
}
