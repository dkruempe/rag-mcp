package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.eval.EvalRunner;
import org.example.kb.index.IndexMaintenanceService;
import org.example.kb.ingest.preflight.PreflightReport;
import org.example.kb.ingest.preflight.PreflightService;
import org.example.kb.ingest.preflight.PreflightSourceException;
import org.example.kb.ops.BackupService;
import org.example.kb.ops.SnapshotService;
import org.example.kb.progress.BatchProgressServer;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SkippedItemRepository;
import org.example.kb.store.SourceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.launch.JobLauncher;

class ModeRunnerTest {

    private final JobLauncher jobLauncher = mock(JobLauncher.class);
    private final Job ingestJob = mock(Job.class);
    private final KbProperties properties = new KbProperties();
    private final IndexMaintenanceService maintenance = mock(IndexMaintenanceService.class);
    private final BackupService backupService = mock(BackupService.class);
    private final SnapshotService snapshotService = mock(SnapshotService.class);
    private final EvalRunner evalRunner = mock(EvalRunner.class);
    private final RuntimeStatusService runtimeStatus = mock(RuntimeStatusService.class);
    private final SourceRepository sources = mock(SourceRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SkippedItemRepository skippedItems = mock(SkippedItemRepository.class);
    private final PreflightService preflight = mock(PreflightService.class);
    private final BatchProgressServer progressServer = mock(BatchProgressServer.class);

    private final ModeRunner runner = new ModeRunner(jobLauncher, ingestJob, properties, maintenance,
            backupService, snapshotService, evalRunner, runtimeStatus, sources, documents,
            skippedItems, preflight, progressServer);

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

    private static PreflightReport reportWithoutCandidates() {
        return new PreflightReport(5, 0, List.of(new PreflightReport.SourcePreflight(
                SourceKind.HTML_DIR, "empty", 0, 0, 0, 0, 0, 0, List.of())));
    }
}
