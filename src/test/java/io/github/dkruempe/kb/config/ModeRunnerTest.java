package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import io.github.dkruempe.kb.domain.DuplicateDocument;
import io.github.dkruempe.kb.domain.DuplicateTitleGroup;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.eval.PassageRerankEvaluator;
import io.github.dkruempe.kb.eval.RerankFormatEvaluator;
import io.github.dkruempe.kb.index.IndexMaintenanceService;
import io.github.dkruempe.kb.ingest.preflight.PreflightReport;
import io.github.dkruempe.kb.ingest.preflight.PreflightService;
import io.github.dkruempe.kb.ingest.preflight.PreflightSourceException;
import io.github.dkruempe.kb.ops.BackupService;
import io.github.dkruempe.kb.ops.LoadTestReport;
import io.github.dkruempe.kb.ops.LoadTestRunner;
import io.github.dkruempe.kb.ops.SnapshotService;
import io.github.dkruempe.kb.ops.SuspiciousTextLint;
import io.github.dkruempe.kb.progress.BatchProgressServer;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.job.Job;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;

class ModeRunnerTest {

    private final JobLauncher jobLauncher = mock(JobLauncher.class);
    private final Job ingestJob = mock(Job.class);
    private final KbProperties properties = new KbProperties();
    private final IndexMaintenanceService maintenance = mock(IndexMaintenanceService.class);
    private final BackupService backupService = mock(BackupService.class);
    private final SnapshotService snapshotService = mock(SnapshotService.class);
    private final EvalRunner evalRunner = mock(EvalRunner.class);
    private final RerankFormatEvaluator rerankFormatEvaluator = mock(RerankFormatEvaluator.class);
    private final PassageRerankEvaluator passageRerankEvaluator =
            mock(PassageRerankEvaluator.class);
    private final io.github.dkruempe.kb.eval.PiSampler piSampler = mock(io.github.dkruempe.kb.eval.PiSampler.class);
    private final RuntimeStatusService runtimeStatus = mock(RuntimeStatusService.class);
    private final SourceRepository sources = mock(SourceRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SkippedItemRepository skippedItems = mock(SkippedItemRepository.class);
    private final PreflightService preflight = mock(PreflightService.class);
    private final BatchProgressServer progressServer = mock(BatchProgressServer.class);
    private final SuspiciousTextLint textLint = mock(SuspiciousTextLint.class);
    private final LoadTestRunner loadTest = mock(LoadTestRunner.class);

    private final ModeRunner runner = new ModeRunner(jobLauncher, ingestJob, properties, maintenance,
            backupService, snapshotService, evalRunner, rerankFormatEvaluator,
            passageRerankEvaluator, piSampler, runtimeStatus,
            sources, documents, skippedItems, preflight, progressServer, textLint, loadTest);

    @Test
    void retryFailedWithoutSourceResetsAllSources() {
        when(documents.resetFailed(isNull())).thenReturn(0);
        when(skippedItems.markResolved(isNull())).thenReturn(0);

        int exit = runner.run("retry-failed");

        assertThat(exit).isZero();
        verify(documents).resetFailed(isNull());
        verify(skippedItems).markResolved(isNull());
    }

    @Test
    void retryFailedWithSourceResetsOnlyThatSource() {
        properties.setSource("demo");
        when(sources.findByName("demo")).thenReturn(Optional.of(new SourceRecord(
                7L, SourceKind.HTML_DIR, "demo", "/docs", "TEST", "{}", true, null)));
        when(documents.resetFailed(7L)).thenReturn(2);
        when(skippedItems.markResolved(7L)).thenReturn(2);

        int exit = runner.run("retry-failed");

        assertThat(exit).isZero();
        verify(documents).resetFailed(7L);
        verify(skippedItems).markResolved(7L);
    }

    @Test
    void retryFailedWithUnknownSourceFails() {
        properties.setSource("missing");
        when(sources.findByName("missing")).thenReturn(Optional.empty());

        assertThat(runner.run("retry-failed")).isEqualTo(1);
    }

    @Test
    void preflightReturnsZeroForASourceWithoutCandidates() {
        when(preflight.inspect(isNull(), anyInt(), anyInt())).thenReturn(reportWithoutCandidates());

        assertThat(runner.run("preflight")).isZero();
    }

    @Test
    void preflightUnknownOrDisabledSourceReturnsTwo() {
        when(preflight.inspect(any(), anyInt(), anyInt()))
                .thenThrow(new PreflightSourceException("Unknown source 'missing'"));

        assertThat(runner.run("preflight")).isEqualTo(2);
    }

    @Test
    void preflightUnexpectedFailureReturnsOne() {
        when(preflight.inspect(any(), anyInt(), anyInt()))
                .thenThrow(new IllegalStateException("connector exploded"));

        assertThat(runner.run("preview")).isEqualTo(1);
    }

    @Test
    void completedBatchPrunesTheEmbeddingCacheOnce() throws Exception {
        JobExecution execution = new JobExecution(1L, new JobInstance(1L, "ingestJob"), new JobParameters());
        execution.setStatus(BatchStatus.COMPLETED);
        when(jobLauncher.run(any(), any())).thenReturn(execution);

        assertThat(runner.run("batch")).isZero();

        verify(maintenance, times(1)).pruneEmbeddingCache();
    }

    @Test
    void failedBatchDoesNotPruneAndStillFails() throws Exception {
        JobExecution execution = new JobExecution(1L, new JobInstance(1L, "ingestJob"), new JobParameters());
        execution.setStatus(BatchStatus.FAILED);
        when(jobLauncher.run(any(), any())).thenReturn(execution);

        assertThat(runner.run("batch")).isEqualTo(1);

        verify(maintenance, never()).pruneEmbeddingCache();
    }

    @Test
    void doctorPrunesTheEmbeddingCache() {
        properties.getDoctor().setTextLintEnabled(true);
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "none", Map.of()));
        when(textLint.scan(anyInt(), anyInt()))
                .thenReturn(new SuspiciousTextLint.Report(0, 0, 0, 0, 0, 0, List.of()));

        assertThat(runner.run("doctor")).isZero();

        verify(maintenance).pruneEmbeddingCache();
        verify(textLint).scan(3, 50_000);
    }

    @Test
    void loadTestPrintsTheSummaryAndReturnsZeroWithoutErrors() throws Exception {
        when(loadTest.runAndWrite()).thenReturn(loadReport(0));

        assertThat(runner.run("load-test")).isZero();

        verify(loadTest).runAndWrite();
    }

    @Test
    void loadTestWithFailedCallsReturnsOne() throws Exception {
        when(loadTest.runAndWrite()).thenReturn(loadReport(2));

        assertThat(runner.run("load-test")).isEqualTo(1);
    }

    @Test
    void passageEvalWithoutAModelReturnsTwo(@TempDir Path tempDir) throws Exception {
        Path queries = tempDir.resolve("queries.csv");
        Files.writeString(queries, "id,query\n1,first query\n");
        properties.getEval().setPassageQueries(queries.toString());
        when(passageRerankEvaluator.modelAvailable()).thenReturn(false);

        assertThat(runner.run("passage-eval")).isEqualTo(2);

        verify(passageRerankEvaluator, never()).runAndWrite(any());
    }

    @Test
    void passageEvalWithoutAQueryFileReturnsTwo() throws Exception {
        properties.getEval().setPassageQueries("");

        assertThat(runner.run("passage-eval")).isEqualTo(2);

        verify(passageRerankEvaluator, never()).runAndWrite(any());
    }

    @Test
    void stdioModeWaitsUntilTheLatchIsReleased() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<Integer> result = executor.submit(() -> runner.run("stdio"));
            Thread.sleep(50);
            assertThat(result.isDone()).isFalse();

            runner.releaseStdio();

            assertThat(result.get(2, TimeUnit.SECONDS)).isZero();
        } finally {
            runner.releaseStdio();
            executor.shutdownNow();
        }
    }

    private static LoadTestReport loadReport(int errors) {
        return new LoadTestReport(Instant.now(), 8, 40, 8, "hybrid", null, null, 5, 100L,
                10_000_000_000L, errors, List.of(), true,
                List.of(new LoadTestReport.Sample(500_000_000L, 200_000_000L)));
    }

    @Test
    void duplicateReportWritesUnderHomeAndReturnsZero(@TempDir Path tempDir) throws Exception {
        properties.setHome(tempDir.toString());
        when(documents.findDuplicateTitleGroups()).thenReturn(List.of(
                new DuplicateTitleGroup("aot cache", List.of(
                        new DuplicateDocument(50L, "AOT Cache", "spring-boot-docs", "4.0",
                                "file:/docs/aot-cache", 12L, "same"),
                        new DuplicateDocument(414L, "AOT Cache", "spring-boot-howto", "4.0",
                                "file:/docs/aot-cache-howto", 9L, "same")))));

        int exit = runner.run("duplicate-report");

        assertThat(exit).isZero();
        Path report = tempDir.resolve("eval/duplicate-report.md");
        assertThat(report).exists();
        assertThat(Files.readString(report))
                .contains("aot cache")
                .contains("Identical-first-chunk pairs: 1");
        verify(documents).findDuplicateTitleGroups();
    }

    private static PreflightReport reportWithoutCandidates() {
        return new PreflightReport(5, 0, List.of(new PreflightReport.SourcePreflight(
                SourceKind.HTML_DIR, "empty", 0, 0, 0, 0, 0, 0, List.of())));
    }
}
