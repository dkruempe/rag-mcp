package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.config.RankingOptimizationPolicyCodec;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.store.OptimizerCandidateRecord;
import io.github.dkruempe.kb.store.OptimizerConflictException;
import io.github.dkruempe.kb.store.OptimizerRepository;
import io.github.dkruempe.kb.store.OptimizerRunRecord;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class AdminOptimizerServiceTest {

    private final OptimizerRepository runs = mock(OptimizerRepository.class);
    private final RankingProfileRepository profiles = mock(RankingProfileRepository.class);
    private final AdminRankingService ranking = mock(AdminRankingService.class);
    private final AdminJobService jobs = mock(AdminJobService.class);
    private final EvalFileResolver evalFiles = mock(EvalFileResolver.class);
    private final EvalRunner evals = mock(EvalRunner.class);
    private final AdminAudit audit = mock(AdminAudit.class);
    private final MaintenanceGuard guard = new MaintenanceGuard();
    private AdminOptimizerService service;

    @BeforeEach
    void setUp() {
        service = new AdminOptimizerService(runs, profiles, new RankingOptimizationPolicyCodec(),
                new RankingProfileCodec(), ranking, jobs, evalFiles, evals, guard, audit);
        when(evalFiles.resolve(anyString())).thenReturn(Path.of("questions.yaml"));
        when(runs.recentRuns(org.mockito.ArgumentMatchers.anyInt())).thenReturn(List.of());
    }

    @Test
    void startCreatesARunAndAJob() {
        AdminJob job = mock(AdminJob.class);
        when(job.id()).thenReturn("job-1");
        when(jobs.start(any(), any(), any())).thenReturn(job);

        OptimizerRunRecord run = service.start(new AdminOptimizerService.StartRequest("maven",
                "questions.yaml", null, "hybrid", 10), "admin");

        assertThat(run.product()).isEqualTo("maven");
        assertThat(run.jobId()).isEqualTo("job-1");
        assertThat(guard.isOptimizationRunning()).isTrue();
        verify(runs).insertRun(any());
        verify(runs).updateRun(any());
    }

    @Test
    void applyRequiresTheBaselineRevisionAndMergesTheDelta() {
        OptimizerRunRecord run = run("run-1", 1L, "{\"version\":1}");
        when(runs.run("run-1")).thenReturn(Optional.of(run));
        when(runs.candidate(7L)).thenReturn(Optional.of(new OptimizerCandidateRecord(7L, "run-1",
                1, "FULL", "{\"bm25Operator\":\"OR\"}", "{}", true, 0.7, "ok", Instant.now())));
        when(profiles.find("maven")).thenReturn(Optional.of(new RankingProfileRecord("maven",
                "{\"version\":1}", 1L, Instant.now(), "admin")));
        when(evals.currentCorpusFingerprint()).thenReturn("fp");

        service.apply("run-1", new AdminOptimizerService.ApplyRequest(7L, 1L), "admin");

        verify(ranking).save(any(), any());
        verify(audit).record("admin", "optimizer.apply", "maven", "APPLIED");
    }

    @Test
    void applyRejectsAStaleProfile() {
        OptimizerRunRecord run = run("run-1", 1L, "{}");
        when(runs.run("run-1")).thenReturn(Optional.of(run));
        when(runs.candidate(7L)).thenReturn(Optional.of(new OptimizerCandidateRecord(7L, "run-1",
                1, "FULL", "{}", "{}", true, 0.7, "ok", Instant.now())));
        when(profiles.find("maven")).thenReturn(Optional.of(new RankingProfileRecord("maven", "{}",
                2L, Instant.now(), "admin")));

        assertThatThrownBy(() -> service.apply("run-1",
                new AdminOptimizerService.ApplyRequest(7L, 1L), "admin"))
                .isInstanceOf(OptimizerConflictException.class);
    }

    private static OptimizerRunRecord run(String id, long baselineRev, String baseline) {
        Instant now = Instant.now();
        return new OptimizerRunRecord(id, "maven", "questions.yaml", "{\"version\":1}", baseline,
                baselineRev, baseline, "hash", "COMPLETED", "job-1", "fp", "admin", now, now, now,
                null, null, null, null, null, null, null, 0L);
    }
}
