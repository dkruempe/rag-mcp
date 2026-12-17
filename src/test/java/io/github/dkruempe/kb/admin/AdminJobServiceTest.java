package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.eval.EvalReport;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.index.IndexMaintenanceService;
import io.github.dkruempe.kb.ingest.preflight.PreflightReport;
import io.github.dkruempe.kb.ingest.preflight.PreflightService;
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
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.ObjectProvider;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdminJobServiceTest {

    private static final PreflightReport EMPTY_REPORT = new PreflightReport(1, 0, List.of());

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
    private final ObjectProvider<AdminIngestService> ingest = mock(ObjectProvider.class);
    private final AdminIngestService ingestService = mock(AdminIngestService.class);
    private final KbProperties properties = new KbProperties();
    private final Map<String, AdminJob> stored = new LinkedHashMap<>();
    private final List<AdminJobService> services = new ArrayList<>();

    @TempDir
    Path home;

    private AdminJobService service;

    @BeforeEach
    void setUp() {
        properties.setHome(home.toString());
        when(repository.findById(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get(invocation.getArgument(0))));
        when(repository.findRecent(anyInt())).thenAnswer(invocation -> List.copyOf(stored.values()));
        storeSaves();
        when(ingest.getIfAvailable()).thenReturn(ingestService);
        service = newService(Executors.newVirtualThreadPerTaskExecutor());
    }

    @AfterEach
    void close() {
        services.forEach(AdminJobService::close);
    }

    @Test
    void runsPreflightAndPersistsCompletion() throws Exception {
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(EMPTY_REPORT);

        AdminJob started = service.start(AdminJobType.PREFLIGHT, Map.of("limit", "1"), "tester");
        AdminJob finished = awaitFinished(service, started.id());

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.createdBy()).isEqualTo("tester");
        assertThat(finished.message()).contains("0 ok");
        assertThat(finished.startedAt()).isNotNull();
        assertThat(finished.finishedAt()).isNotNull();
        assertThat(stored).containsKey(started.id());
    }

    @Test
    void sourceTestReportsFullProgressForItsSample() throws Exception {
        PreflightReport report = new PreflightReport(5, 0, List.of(
                new PreflightReport.SourcePreflight(SourceKind.PDF_DIR, "docs", 44, 5,
                        5, 0, 20, 1, List.of())));
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(report);

        AdminJob started = service.start(AdminJobType.SOURCE_TEST,
                Map.of("source", "docs", "limit", "5"), "tester");
        AdminJob finished = awaitFinished(service, started.id());

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.processed()).isEqualTo(5);
        assertThat(finished.total()).isEqualTo(5);
        assertThat(finished.percent()).isEqualTo(100);
        assertThat(finished.message()).contains("sample 5/44");
    }

    @Test
    void neverPersistsCsrfTokensOrCredentialParameters() throws Exception {
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(EMPTY_REPORT);

        AdminJob started = service.start(AdminJobType.PREFLIGHT, Map.of(
                "_csrf", "csrf-secret-value",
                "password", "hunter2",
                "apiToken", "super-secret-value",
                "limit", "1"), "tester");
        awaitFinished(service, started.id());

        String json = stored.get(started.id()).paramsJson();
        assertThat(json).doesNotContain("_csrf", "csrf-secret-value", "hunter2",
                "super-secret-value", "password", "apiToken");
        assertThat(json).contains("\"limit\":\"1\"");
    }

    @Test
    void rejectsASecondMutatingJobAndRecoversAfterCompletion() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(preflight.inspect(any(), anyInt(), anyInt())).thenAnswer(invocation -> {
            entered.countDown();
            release.await();
            return EMPTY_REPORT;
        });

        AdminJob running = service.start(AdminJobType.PREFLIGHT, Map.of(), "one");
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
        assertThatThrownBy(() -> service.start(AdminJobType.PREFLIGHT, Map.of(), "two"))
                .isInstanceOf(AdminJobConflictException.class)
                .hasMessageContaining(running.id());

        release.countDown();
        assertThat(awaitFinished(service, running.id()).status())
                .isEqualTo(AdminJobStatus.COMPLETED);

        // The slot is free again after the worker's finally block.
        AdminJob next = service.start(AdminJobType.PREFLIGHT, Map.of(), "three");
        assertThat(awaitFinished(service, next.id()).status())
                .isEqualTo(AdminJobStatus.COMPLETED);
    }

    @Test
    void concurrentStartsAllowExactlyOneWinner() throws Exception {
        CountDownLatch release = new CountDownLatch(1);
        when(preflight.inspect(any(), anyInt(), anyInt())).thenAnswer(invocation -> {
            release.await();
            return EMPTY_REPORT;
        });

        ExecutorService callers = Executors.newFixedThreadPool(8);
        try {
            CountDownLatch go = new CountDownLatch(1);
            List<Future<AdminJob>> attempts = new ArrayList<>();
            for (int i = 0; i < 8; i++) {
                attempts.add(callers.submit(() -> {
                    go.await();
                    return service.start(AdminJobType.PREFLIGHT, Map.of(), "racer");
                }));
            }
            go.countDown();

            List<AdminJob> winners = new ArrayList<>();
            int conflicts = 0;
            for (Future<AdminJob> attempt : attempts) {
                try {
                    winners.add(attempt.get(5, TimeUnit.SECONDS));
                } catch (java.util.concurrent.ExecutionException e) {
                    assertThat(e.getCause()).isInstanceOf(AdminJobConflictException.class);
                    conflicts++;
                }
            }

            assertThat(winners).hasSize(1);
            assertThat(conflicts).isEqualTo(7);
            release.countDown();
            assertThat(awaitFinished(service, winners.get(0).id()).status())
                    .isEqualTo(AdminJobStatus.COMPLETED);
            assertThat(stored).hasSize(1);
        } finally {
            release.countDown();
            callers.shutdownNow();
        }
    }

    @Test
    void cancelBeforeWorkerStartsFreesSlotWithoutRunningTheJob() throws Exception {
        ExecutorService singleWorker = Executors.newSingleThreadExecutor();
        AdminJobService queuedService = newService(singleWorker);
        CountDownLatch blocker = new CountDownLatch(1);
        singleWorker.execute(() -> {
            try {
                blocker.await();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        });

        AdminJob started = queuedService.start(AdminJobType.PREFLIGHT, Map.of("limit", "1"), "tester");
        AdminJob cancelled = queuedService.cancel(started.id(), "tester");

        assertThat(cancelled.status()).isEqualTo(AdminJobStatus.CANCELLED);
        assertThat(cancelled.startedAt()).isNull();
        assertThat(cancelled.finishedAt()).isNotNull();
        assertThat(stored.get(started.id()).status()).isEqualTo(AdminJobStatus.CANCELLED);

        blocker.countDown();
        Thread.sleep(100);
        verify(preflight, never()).inspect(any(), anyInt(), anyInt());

        // The slot must already be free even though the cancelled task never ran.
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(EMPTY_REPORT);
        AdminJob next = queuedService.start(AdminJobType.PREFLIGHT, Map.of(), "tester");
        assertThat(awaitFinished(queuedService, next.id()).status())
                .isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(stored.get(started.id()).status()).isEqualTo(AdminJobStatus.CANCELLED);
    }

    @Test
    void cancelAfterStartLeavesOneCancelledJobAndFreesSlot() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch stop = new CountDownLatch(1);
        when(preflight.inspect(any(), anyInt(), anyInt())).thenAnswer(invocation -> {
            entered.countDown();
            stop.await();
            return EMPTY_REPORT;
        });

        AdminJob started = service.start(AdminJobType.PREFLIGHT, Map.of(), "tester");
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        AdminJob cancelled = service.cancel(started.id(), "tester");
        assertThat(cancelled.status()).isEqualTo(AdminJobStatus.CANCELLED);
        assertThat(cancelled.finishedAt()).isNotNull();

        AdminJob finished = awaitFinished(service, started.id());
        assertThat(finished.status()).isEqualTo(AdminJobStatus.CANCELLED);
        assertThat(finished.message()).isEqualTo("Cancelled");
        assertThat(stored.get(started.id()).status()).isEqualTo(AdminJobStatus.CANCELLED);
        assertThat(stored).hasSize(1);

        // Re-stub with doReturn: when(...) would execute the blocking answer above.
        doReturn(EMPTY_REPORT).when(preflight).inspect(any(), anyInt(), anyInt());
        AdminJob next = service.start(AdminJobType.PREFLIGHT, Map.of(), "tester");
        assertThat(awaitFinished(service, next.id()).status())
                .isEqualTo(AdminJobStatus.COMPLETED);
    }

    @Test
    void cooperativeTaskKeepsTheSlotUntilItsWorkUnitReturns() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(backups.backup(any())).thenAnswer(invocation -> {
            entered.countDown();
            boolean done = false;
            while (!done) {
                try {
                    done = release.await(25, TimeUnit.MILLISECONDS);
                } catch (InterruptedException ignored) {
                    // Deliberately uncooperative: simulates a non-interruptible
                    // backup/eval work unit.
                }
            }
            return "/tmp/kb-backup";
        });

        AdminJob started = service.start(AdminJobType.BACKUP, Map.of(), "tester");
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(service.get(started.id()).status()).isEqualTo(AdminJobStatus.RUNNING);

        AdminJob cancelled = service.cancel(started.id(), "tester");
        assertThat(cancelled.status()).isEqualTo(AdminJobStatus.CANCELLED);
        assertThatThrownBy(() -> service.start(AdminJobType.PREFLIGHT, Map.of(), "tester"))
                .isInstanceOf(AdminJobConflictException.class);

        release.countDown();
        AdminJob finished = awaitFinished(service, started.id());
        assertThat(finished.status()).isEqualTo(AdminJobStatus.CANCELLED);
        assertThat(finished.message()).startsWith("Cancelled");
        assertThat(finished.detail()).isEqualTo("/tmp/kb-backup");
    }

    @Test
    void cancelFinishesAJobThatOnlyExistsInHistory() {
        AdminJob stale = job("stale", AdminJobStatus.RUNNING, Instant.now(), null);
        stored.put(stale.id(), stale);

        AdminJob cancelled = service.cancel(stale.id(), "tester");

        assertThat(cancelled.status()).isEqualTo(AdminJobStatus.CANCELLED);
        assertThat(cancelled.finishedAt()).isNotNull();
        assertThat(cancelled.message()).isEqualTo("Cancelled");
        assertThat(stored.get(stale.id()).status()).isEqualTo(AdminJobStatus.CANCELLED);
        assertThat(service.cancel("missing", "tester")).isNull();
    }

    @Test
    void recentMergesActiveSnapshotsWithHistoryWithoutDuplicates() throws Exception {
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(EMPTY_REPORT);
        AdminJob history = service.start(AdminJobType.PREFLIGHT, Map.of(), "tester");
        awaitFinished(service, history.id());

        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(preflight.inspect(any(), anyInt(), anyInt())).thenAnswer(invocation -> {
            entered.countDown();
            release.await();
            return EMPTY_REPORT;
        });
        AdminJob running = service.start(AdminJobType.PREFLIGHT, Map.of(), "tester");
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        List<AdminJob> recent = service.recent();
        assertThat(recent).extracting(AdminJob::id).containsExactly(running.id(), history.id());
        assertThat(recent.get(0).status()).isEqualTo(AdminJobStatus.RUNNING);
        assertThat(recent.get(1).status()).isEqualTo(AdminJobStatus.COMPLETED);

        release.countDown();
        awaitFinished(service, running.id());
    }

    @Test
    void persistsOnlyAllowlistedParametersAndRetryReusesThem() throws Exception {
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(EMPTY_REPORT);
        Map<String, String> form = new LinkedHashMap<>();
        form.put("_csrf", "csrf-secret");
        form.put("type", "PREFLIGHT");
        form.put("source", " docs ");
        form.put("limit", "3");
        form.put("previewChunks", "9");
        form.put("password", "hunter2");

        AdminJob started = service.start(AdminJobType.PREFLIGHT, form, "tester");
        AdminJob finished = awaitFinished(service, started.id());

        assertThat(finished.paramsJson())
                .contains("\"source\":\"docs\"")
                .contains("\"limit\":\"3\"")
                .doesNotContain("_csrf", "csrf-secret", "password", "hunter2",
                        "previewChunks", "type");
        verify(preflight).inspect("docs", 3, 0);

        AdminJob retried = service.retry(started.id(), "tester");
        AdminJob retriedFinished = awaitFinished(service, retried.id());
        assertThat(retriedFinished.type()).isEqualTo(AdminJobType.PREFLIGHT);
        assertThat(retriedFinished.paramsJson()).isEqualTo(finished.paramsJson());
    }

    @Test
    void retryPreservesSourceTestTypeAndSanitizedParameters() throws Exception {
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(EMPTY_REPORT);
        AdminJob started = service.start(AdminJobType.SOURCE_TEST,
                Map.of("source", "docs", "limit", "1", "token", "leak"), "tester");
        awaitFinished(service, started.id());

        AdminJob retried = service.retry(started.id(), "tester");
        AdminJob finished = awaitFinished(service, retried.id());

        assertThat(finished.type()).isEqualTo(AdminJobType.SOURCE_TEST);
        assertThat(finished.paramsJson()).contains("\"source\":\"docs\"", "\"limit\":\"1\"")
                .doesNotContain("leak");
        verify(preflight, atLeastOnce()).inspect("docs", 1, 0);
    }

    @Test
    void ingestMapsMatchingTrackerProgressAndPollsTheBatchExecution() throws Exception {
        when(ingestService.launch(any(), anyBoolean(), anyString()))
                .thenReturn(new AdminIngestService.IngestLaunch(42L, "STARTED", "docs"));
        JobExecution running = execution(BatchStatus.STARTED);
        JobExecution completed = execution(BatchStatus.COMPLETED);
        when(jobExplorer.getJobExecution(42L)).thenReturn(running, completed);
        Instant trackerStart = Instant.now();
        when(progress.snapshot()).thenReturn(new IngestProgressTracker.Snapshot(
                IngestProgressTracker.Status.RUNNING, "INGEST", "documents", 5, 10,
                2.5, 4, 2L, "Processing docs", trackerStart, trackerStart, 42L, "docs", false));

        AdminJob started = service.start(AdminJobType.INGEST, Map.of("source", "docs"), "tester");
        AdminJob finished = awaitFinished(service, started.id(), 5_000);

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.processed()).isEqualTo(5);
        assertThat(finished.total()).isEqualTo(10);
        assertThat(finished.unit()).isEqualTo("documents");
        assertThat(finished.ratePerSecond()).isEqualTo(2.5);
        assertThat(finished.etaSeconds()).isEqualTo(2L);
        assertThat(finished.executionId()).isEqualTo(42L);
        verify(ingestService).launch("docs", false, "admin:tester");
    }

    @Test
    void rebuildMapsOnlyProgressStartedByThisJob() throws Exception {
        CountDownLatch entered = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        when(maintenance.rebuild()).thenAnswer(invocation -> {
            entered.countDown();
            release.await();
            return 5L;
        });
        Instant trackerStart = Instant.now().plusSeconds(5);
        when(progress.snapshot()).thenReturn(trackerSnapshot(99L, 1, 2, trackerStart));

        AdminJob started = service.start(AdminJobType.REBUILD_INDEX, Map.of(), "tester");
        assertThat(entered.await(5, TimeUnit.SECONDS)).isTrue();

        // A batch ingest owns the tracker: its progress must not leak into the
        // rebuild job.
        assertThat(service.get(started.id()).processed()).isZero();

        doReturn(trackerSnapshot(null, 2, 5, trackerStart)).when(progress).snapshot();
        AdminJob withRebuildProgress = service.get(started.id());
        assertThat(withRebuildProgress.processed()).isEqualTo(2);
        assertThat(withRebuildProgress.total()).isEqualTo(5);
        assertThat(withRebuildProgress.unit()).isEqualTo("chunks");

        release.countDown();
        AdminJob finished = awaitFinished(service, started.id(), 5_000);
        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.message()).contains("5 chunks");

        // A stale running snapshot after completion must not overwrite the
        // terminal message or resurrect progress (regression: CI flake).
        AdminJob reread = service.get(started.id());
        assertThat(reread.message()).contains("5 chunks");
        assertThat(reread.status()).isEqualTo(AdminJobStatus.COMPLETED);
    }

    @Test
    void ingestIgnoresProgressFromAnotherExecution() throws Exception {
        when(ingestService.launch(any(), anyBoolean(), anyString()))
                .thenReturn(new AdminIngestService.IngestLaunch(42L, "STARTED", null));
        JobExecution running = execution(BatchStatus.STARTED);
        JobExecution completed = execution(BatchStatus.COMPLETED);
        when(jobExplorer.getJobExecution(42L)).thenReturn(running, completed);
        Instant trackerStart = Instant.now();
        when(progress.snapshot()).thenReturn(new IngestProgressTracker.Snapshot(
                IngestProgressTracker.Status.RUNNING, "INGEST", "documents", 5, 10,
                2.5, 4, 2L, "Other run", trackerStart, trackerStart, 99L, "other", false));

        AdminJob started = service.start(AdminJobType.INGEST, Map.of(), "tester");
        AdminJob finished = awaitFinished(service, started.id(), 5_000);

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.processed()).isZero();
        assertThat(finished.total()).isZero();
    }

    @Test
    void ingestFailureAndMissingExecutionBecomeFailedJobs() throws Exception {
        when(ingestService.launch(any(), anyBoolean(), anyString()))
                .thenReturn(new AdminIngestService.IngestLaunch(7L, "STARTED", null));
        JobExecution failedExecution = execution(BatchStatus.FAILED);
        when(jobExplorer.getJobExecution(7L)).thenReturn(failedExecution);
        AdminJob failed = service.start(AdminJobType.INGEST, Map.of(), "tester");
        assertThat(awaitFinished(service, failed.id(), 5_000).status())
                .isEqualTo(AdminJobStatus.FAILED);
        assertThat(stored.get(failed.id()).message()).contains("FAILED");

        when(ingestService.launch(any(), anyBoolean(), anyString()))
                .thenReturn(new AdminIngestService.IngestLaunch(8L, "STARTED", null));
        when(jobExplorer.getJobExecution(8L)).thenReturn(null);
        AdminJob missing = service.start(AdminJobType.INGEST, Map.of(), "tester");
        AdminJob finished = awaitFinished(service, missing.id(), 5_000);
        assertThat(finished.status()).isEqualTo(AdminJobStatus.FAILED);
        assertThat(finished.message()).contains("not found");
    }

    @Test
    void cancellingIngestStopsTheBatchExecution() throws Exception {
        JobOperator batchOperator = mock(JobOperator.class);
        when(operator.getIfAvailable()).thenReturn(batchOperator);
        when(ingestService.launch(any(), anyBoolean(), anyString()))
                .thenReturn(new AdminIngestService.IngestLaunch(42L, "STARTED", null));
        JobExecution runningExecution = execution(BatchStatus.STARTED);
        when(jobExplorer.getJobExecution(42L)).thenReturn(runningExecution);

        AdminJob started = service.start(AdminJobType.INGEST, Map.of(), "tester");
        awaitExecutionId(service, started.id(), 42L);

        AdminJob cancelled = service.cancel(started.id(), "tester");
        assertThat(cancelled.status()).isEqualTo(AdminJobStatus.CANCELLED);
        AdminJob finished = awaitFinished(service, started.id(), 5_000);

        assertThat(finished.status()).isEqualTo(AdminJobStatus.CANCELLED);
        verify(batchOperator, atLeastOnce()).stop(42L);
    }

    @Test
    void backupCompletesWithTargetDetail() throws Exception {
        when(backups.backup(any())).thenReturn("/tmp/kb-backup");

        AdminJob started = service.start(AdminJobType.BACKUP, Map.of(), "tester");
        AdminJob finished = awaitFinished(service, started.id());

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.detail()).isEqualTo("/tmp/kb-backup");
        assertThat(finished.message()).contains("/tmp/kb-backup");
        assertThat(finished.finishedAt()).isNotNull();
    }

    @Test
    void backupPassesConfiguredBackupDirToTheBackupService() throws Exception {
        properties.setBackupDir("/tmp/explicit-backup");
        when(backups.backup("/tmp/explicit-backup")).thenReturn("/tmp/explicit-backup");

        AdminJob started = service.start(AdminJobType.BACKUP, Map.of(), "tester");
        AdminJob finished = awaitFinished(service, started.id());

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.detail()).isEqualTo("/tmp/explicit-backup");
        verify(backups).backup("/tmp/explicit-backup");
    }

    @Test
    void previewPassesPreviewChunksWhilePreflightDoesNot() throws Exception {
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(EMPTY_REPORT);

        AdminJob preflightJob = service.start(AdminJobType.PREFLIGHT,
                Map.of("source", "docs", "limit", "2", "previewChunks", "4"), "tester");
        awaitFinished(service, preflightJob.id());
        verify(preflight).inspect("docs", 2, 0);

        AdminJob previewJob = service.start(AdminJobType.PREVIEW,
                Map.of("source", "docs", "limit", "2", "previewChunks", "4"), "tester");
        awaitFinished(service, previewJob.id());
        verify(preflight).inspect("docs", 2, 4);
    }

    @Test
    void retryFailedResetsDocumentsAndSkippedItems() throws Exception {
        when(sources.findByName("docs")).thenReturn(Optional.of(sourceRecord(7L)));
        when(documents.resetFailed(7L)).thenReturn(2);
        when(skipped.markResolved(7L)).thenReturn(3);

        AdminJob started = service.start(AdminJobType.RETRY_FAILED,
                Map.of("source", "docs"), "tester");
        AdminJob finished = awaitFinished(service, started.id());

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.message()).isEqualTo("2 document(s) reset, 3 skipped item(s) resolved");
        verify(documents).resetFailed(7L);
        verify(skipped).markResolved(7L);
    }

    @Test
    void documentStatusJobDisablesTheDocumentAndRunsIndexCatchUp() throws Exception {
        DocumentRecord document = new DocumentRecord(9L, 7L, "manual.pdf",
                "file:/docs/manual.pdf", "Manual", "db2", "11.5", "en", "application/pdf",
                "IBM_COPYRIGHT", "hash", null, null, null, 4L, DocumentStatus.ACTIVE,
                Instant.now(), Instant.now());
        when(documents.findById(9L)).thenReturn(Optional.of(document));
        when(documents.nextRev()).thenReturn(12L);
        when(maintenance.catchUp()).thenReturn(3);

        AdminJob started = service.start(AdminJobType.DOCUMENT_STATUS,
                Map.of("document", "9", "enabled", "false"), "tester");
        AdminJob finished = awaitFinished(service, started.id());

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.message()).contains("Document disabled", "3 chunk");
        assertThat(finished.detail()).isEqualTo("Manual");
        verify(documents).markDisabled(eq(9L), eq(12L), any());
        verify(maintenance).catchUp();
    }

    @Test
    void documentStatusJobRejectsAStaleStatus() throws Exception {
        DocumentRecord document = new DocumentRecord(9L, 7L, "manual.pdf",
                "file:/docs/manual.pdf", "Manual", "db2", "11.5", "en", "application/pdf",
                "IBM_COPYRIGHT", "hash", null, null, null, 4L, DocumentStatus.ACTIVE,
                Instant.now(), Instant.now());
        when(documents.findById(9L)).thenReturn(Optional.of(document));

        AdminJob started = service.start(AdminJobType.DOCUMENT_STATUS,
                Map.of("document", "9", "enabled", "true"), "tester");
        AdminJob finished = awaitFinished(service, started.id());

        assertThat(finished.status()).isEqualTo(AdminJobStatus.FAILED);
        assertThat(finished.message()).contains("only DISABLED");
        verify(documents, never()).markActive(anyLong(), anyLong(), any());
        verify(maintenance, never()).catchUp();
    }

    @Test
    void evalOverridesAndRestoresKbProperties() throws Exception {
        KbProperties.Eval eval = properties.getEval();
        eval.setMode("keyword");
        eval.setTopK(7);
        eval.setDiagnostics(false);
        eval.setOutputDir("before");
        AtomicReference<String> modeDuringRun = new AtomicReference<>();
        when(evals.runAndWrite(any(), any())).thenAnswer(invocation -> {
            modeDuringRun.set(eval.getMode());
            assertThat(eval.getTopK()).isEqualTo(3);
            assertThat(eval.isDiagnostics()).isTrue();
            assertThat(eval.getOutputDir()).contains("admin-");
            return evalReport();
        });

        AdminJob started = service.start(AdminJobType.EVAL, Map.of(
                "file", "questions.yaml", "mode", "hybrid", "topK", "3",
                "diagnostics", "true"), "tester");
        AdminJob finished = awaitFinished(service, started.id(), 5_000);

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(modeDuringRun).hasValue("hybrid");
        assertThat(finished.message()).contains("Recall@3");
        assertThat(finished.detail()).contains("eval/admin-" + started.id());
        assertThat(eval.getMode()).isEqualTo("keyword");
        assertThat(eval.getTopK()).isEqualTo(7);
        assertThat(eval.isDiagnostics()).isFalse();
        assertThat(eval.getOutputDir()).isEqualTo("before");
    }

    @Test
    void evalRestoresKbPropertiesAfterFailure() throws Exception {
        KbProperties.Eval eval = properties.getEval();
        eval.setMode("keyword");
        eval.setTopK(7);
        eval.setDiagnostics(false);
        eval.setOutputDir("before");
        when(evals.runAndWrite(any(), any())).thenThrow(new IOException("eval exploded"));

        AdminJob started = service.start(AdminJobType.EVAL, Map.of(
                "file", "questions.yaml", "mode", "vector", "topK", "4"), "tester");
        AdminJob finished = awaitFinished(service, started.id(), 5_000);

        assertThat(finished.status()).isEqualTo(AdminJobStatus.FAILED);
        assertThat(finished.message()).contains("eval exploded");
        assertThat(eval.getMode()).isEqualTo("keyword");
        assertThat(eval.getTopK()).isEqualTo(7);
        assertThat(eval.getOutputDir()).isEqualTo("before");
    }

    @Test
    void releasesTheLockWhenPersistingTheQueuedJobFails() throws Exception {
        doThrow(new IllegalStateException("database is down")).when(repository).save(any());

        assertThatThrownBy(() -> service.start(AdminJobType.PREFLIGHT, Map.of(), "tester"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("database is down");

        storeSaves();
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(EMPTY_REPORT);
        AdminJob next = service.start(AdminJobType.PREFLIGHT, Map.of(), "tester");
        assertThat(awaitFinished(service, next.id()).status())
                .isEqualTo(AdminJobStatus.COMPLETED);
    }

    private AdminJobService newService(ExecutorService executor) {
        AdminJobService created = new AdminJobService(repository, audit, ingest, maintenance,
                backups, evals, preflight, sources, documents, skipped, progress, jobExplorer,
                operator, properties, executor);
        services.add(created);
        return created;
    }

    private void storeSaves() {
        doAnswer(invocation -> {
            AdminJob job = invocation.getArgument(0);
            stored.put(job.id(), job);
            return null;
        }).when(repository).save(any());
    }

    private static JobExecution execution(BatchStatus status) {
        JobExecution execution = mock(JobExecution.class);
        when(execution.getStatus()).thenReturn(status);
        return execution;
    }

    private static AdminJob job(String id, AdminJobStatus status, Instant createdAt,
            Instant finishedAt) {
        return new AdminJob(id, AdminJobType.PREFLIGHT, status, "{}", "Running", "tester",
                createdAt, createdAt, finishedAt, null, 0, 0, "items", 0, null, null);
    }

    private static SourceRecord sourceRecord(long id) {
        return new SourceRecord(id, SourceKind.PDF_DIR, "docs", "/docs",
                "COMPANY_INTERNAL", "{}", true, null);
    }

    private static IngestProgressTracker.Snapshot trackerSnapshot(Long jobId, long processed,
            long total, Instant startedAt) {
        return new IngestProgressTracker.Snapshot(IngestProgressTracker.Status.RUNNING,
                "REBUILD", "chunks", processed, total, 1.0, 1, 2L, "Rebuilding",
                startedAt, startedAt, jobId, null, false);
    }

    private static EvalReport evalReport() {
        return new EvalReport("2026-10-26T00:00:00Z", "questions.yaml", 3, "hybrid", false,
                10, 9, 1, 0.9, 0.75, 0.8, 0.7, 5, 12, 0, 10, 9, 4, 3,
                List.of(), List.of());
    }

    private AdminJob awaitFinished(AdminJobService service, String id)
            throws InterruptedException {
        return awaitFinished(service, id, 4_000);
    }

    private AdminJob awaitFinished(AdminJobService service, String id, long timeoutMs)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (System.nanoTime() < deadline) {
            AdminJob job = service.get(id);
            AdminJob persisted = stored.get(id);
            if (job != null && !job.running() && persisted != null && !persisted.running()) {
                // The worker removes the active slot right after persisting the
                // terminal snapshot; give it a moment so the next start() does
                // not observe a transient conflict.
                Thread.sleep(20);
                return job;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Admin job did not finish: " + id);
    }

    private static void awaitExecutionId(AdminJobService service, String id, long expected)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            AdminJob job = service.get(id);
            if (job != null && job.executionId() != null && job.executionId() == expected) {
                return;
            }
            Thread.sleep(10);
        }
        throw new AssertionError("Admin job did not expose execution id " + expected);
    }
}
