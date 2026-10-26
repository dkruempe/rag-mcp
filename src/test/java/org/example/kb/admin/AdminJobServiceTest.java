package org.example.kb.admin;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.SourceKind;
import org.example.kb.eval.EvalRunner;
import org.example.kb.index.IndexMaintenanceService;
import org.example.kb.ingest.preflight.PreflightReport;
import org.example.kb.ingest.preflight.PreflightService;
import org.example.kb.mcp.AdminIngestService;
import org.example.kb.ops.BackupService;
import org.example.kb.progress.IngestProgressTracker;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.SkippedItemRepository;
import org.example.kb.store.SourceRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.batch.core.launch.JobOperator;
import org.springframework.beans.factory.ObjectProvider;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminJobServiceTest {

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
    private final KbProperties properties = new KbProperties();
    private final Map<String, AdminJob> stored = new HashMap<>();

    private final AdminJobService service = new AdminJobService(repository, audit, ingest,
            maintenance, backups, evals, preflight, sources, documents, skipped, progress,
            jobExplorer, operator, properties);

    {
        when(repository.findById(anyString()))
                .thenAnswer(invocation -> Optional.ofNullable(stored.get(invocation.getArgument(0))));
        when(repository.findRecent(anyInt())).thenAnswer(invocation -> List.copyOf(stored.values()));
        doAnswer(invocation -> {
            AdminJob job = invocation.getArgument(0);
            stored.put(job.id(), job);
            return null;
        }).when(repository).save(any());
    }

    @AfterEach
    void close() {
        service.close();
    }

    @Test
    void runsPreflightAndPersistsCompletion() throws Exception {
        when(preflight.inspect(any(), anyInt(), anyInt())).thenReturn(
                new PreflightReport(1, 0, List.of()));

        AdminJob started = service.start(AdminJobType.PREFLIGHT, Map.of("limit", "1"), "tester");
        AdminJob finished = awaitFinished(started.id());

        assertThat(finished.status()).isEqualTo(AdminJobStatus.COMPLETED);
        assertThat(finished.createdBy()).isEqualTo("tester");
        assertThat(finished.message()).contains("0 ok");
        assertThat(stored).containsKey(started.id());
    }

    @Test
    void rejectsASecondMutatingJob() throws Exception {
        AtomicReference<String> first = new AtomicReference<>();
        when(preflight.inspect(any(), anyInt(), anyInt())).thenAnswer(invocation -> {
            Thread.sleep(500);
            return new PreflightReport(1, 0, List.of());
        });

        AdminJob running = service.start(AdminJobType.PREFLIGHT, Map.of(), "one");
        first.set(running.id());
        assertThatThrownBy(() -> service.start(AdminJobType.PREFLIGHT, Map.of(), "two"))
                .isInstanceOf(AdminJobConflictException.class);

        for (int i = 0; i < 50 && service.get(running.id()).status() == AdminJobStatus.QUEUED; i++) {
            Thread.sleep(10);
        }
        service.cancel(running.id(), "one");
        awaitFinished(running.id());
        assertThat(stored.get(first.get()).status()).isEqualTo(AdminJobStatus.CANCELLED);
    }

    private AdminJob awaitFinished(String id) throws InterruptedException {
        for (int i = 0; i < 100; i++) {
            AdminJob job = service.get(id);
            if (job != null && !job.running()) {
                return job;
            }
            Thread.sleep(20);
        }
        throw new AssertionError("Admin job did not finish: " + id);
    }
}
