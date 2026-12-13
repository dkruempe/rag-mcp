package io.github.dkruempe.kb.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.config.RankingOptimizationPolicyCodec;
import io.github.dkruempe.kb.config.RankingProfileCodec;
import io.github.dkruempe.kb.eval.EvalQuestion;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalRunner;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import io.github.dkruempe.kb.eval.EvalSplit;
import io.github.dkruempe.kb.store.OptimizerCandidateRecord;
import io.github.dkruempe.kb.store.OptimizerConflictException;
import io.github.dkruempe.kb.store.OptimizerPolicyRecord;
import io.github.dkruempe.kb.store.OptimizerRepository;
import io.github.dkruempe.kb.store.OptimizerRunRecord;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class AdminOptimizerServiceTest {

    @TempDir
    Path tempDir;

    private final OptimizerRepository runs = mock(OptimizerRepository.class);
    private final RankingProfileRepository profiles = mock(RankingProfileRepository.class);
    private final AdminRankingService ranking = mock(AdminRankingService.class);
    private final AdminJobService jobs = mock(AdminJobService.class);
    private final EvalFileResolver evalFiles = mock(EvalFileResolver.class);
    private final EvalRunner evals = mock(EvalRunner.class);
    private final AdminAudit audit = mock(AdminAudit.class);
    private final MaintenanceGuard guard = new MaintenanceGuard();
    private final RankingOptimizationPolicyCodec policyCodec =
            new RankingOptimizationPolicyCodec();
    private final RankingProfileCodec profileCodec = new RankingProfileCodec();
    private AdminOptimizerService service;

    @BeforeEach
    void setUp() {
        service = new AdminOptimizerService(runs, profiles, policyCodec, profileCodec, ranking,
                jobs, evalFiles, new EvalSetLoader(), evals, guard, audit);
        when(evalFiles.resolve(anyString())).thenReturn(Path.of("questions.yaml"));
        when(runs.recentRuns(anyInt())).thenReturn(List.of());
        when(runs.candidates(anyString())).thenReturn(List.of());
    }

    @Test
    void startCreatesARunAndAJob() throws IOException {
        when(evalFiles.resolve("questions.yaml")).thenReturn(writeEvalSet(10, 10, "maven"));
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
    void startRejectsAnIneligibleProductBeforePersisting() throws IOException {
        when(evalFiles.resolve("questions.yaml"))
                .thenReturn(writeEvalSet(4, 9, "kubernetes"));

        assertThatThrownBy(() -> service.start(new AdminOptimizerService.StartRequest(
                "kubernetes", "questions.yaml", null, "hybrid", 10), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("tune=4")
                .hasMessageContaining("validate=9")
                .hasMessageContaining("requires at least 10");

        verify(runs, never()).insertRun(any());
        verify(jobs, never()).start(any(), any(), any());
        assertThat(guard.isOptimizationRunning()).isFalse();
    }

    @Test
    void startRejectsAnInvalidEvalSetBeforePersisting() throws IOException {
        Path broken = tempDir.resolve("broken.yaml");
        Files.writeString(broken, "questions: [broken");
        when(evalFiles.resolve("broken.yaml")).thenReturn(broken);

        assertThatThrownBy(() -> service.start(new AdminOptimizerService.StartRequest(
                "maven", "broken.yaml", null, "hybrid", 10), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid eval set");

        verify(runs, never()).insertRun(any());
        verify(jobs, never()).start(any(), any(), any());
        assertThat(guard.isOptimizationRunning()).isFalse();
    }

    @Test
    void startRejectsAnEmptyQuestionSetBeforePersisting() throws IOException {
        Path empty = tempDir.resolve("empty.yaml");
        Files.writeString(empty, "version: 1\nquestions: []\n");
        when(evalFiles.resolve("empty.yaml")).thenReturn(empty);

        assertThatThrownBy(() -> service.start(new AdminOptimizerService.StartRequest(
                "maven", "empty.yaml", null, "hybrid", 10), "admin"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid eval set")
                .hasMessageContaining("questions must not be empty");

        verify(runs, never()).insertRun(any());
        verify(jobs, never()).start(any(), any(), any());
        assertThat(guard.isOptimizationRunning()).isFalse();
    }

    @Test
    void coverageRejectsAnEmptyQuestionSet() throws IOException {
        Path empty = tempDir.resolve("empty.yaml");
        Files.writeString(empty, "version: 1\nquestions: []\n");
        when(evalFiles.resolve("empty.yaml")).thenReturn(empty);

        assertThatThrownBy(() -> service.coverage("empty.yaml", null))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid eval set")
                .hasMessageContaining("questions must not be empty");
    }

    @Test
    void startAcceptsSmallSetsWithAllowSmallSets() throws IOException {
        when(evalFiles.resolve("questions.yaml"))
                .thenReturn(writeEvalSet(8, 9, "kubernetes"));
        RankingOptimizationPolicy small = policy(10, 20, true);
        when(runs.policy("small")).thenReturn(Optional.of(new OptimizerPolicyRecord("small",
                policyCodec.write(small), 0L, Instant.now(), "admin")));
        AdminJob job = mock(AdminJob.class);
        when(job.id()).thenReturn("job-2");
        when(jobs.start(any(), any(), any())).thenReturn(job);

        OptimizerRunRecord run = service.start(new AdminOptimizerService.StartRequest(
                "kubernetes", "questions.yaml", "small", "hybrid", 10), "admin");

        assertThat(run.product()).isEqualTo("kubernetes");
        assertThat(run.jobId()).isEqualTo("job-2");
        verify(runs).insertRun(any());
        verify(jobs).start(any(), any(), any());
    }

    @Test
    void startConflictMarksTheRunFailedWithTimestamps() throws IOException {
        when(evalFiles.resolve("questions.yaml")).thenReturn(writeEvalSet(10, 10, "maven"));
        when(jobs.start(any(), any(), any()))
                .thenThrow(new AdminJobConflictException("busy"));

        assertThatThrownBy(() -> service.start(new AdminOptimizerService.StartRequest("maven",
                "questions.yaml", null, "hybrid", 10), "admin"))
                .isInstanceOf(AdminJobConflictException.class)
                .hasMessage("busy");

        ArgumentCaptor<OptimizerRunRecord> updates =
                ArgumentCaptor.forClass(OptimizerRunRecord.class);
        verify(runs).updateRun(updates.capture());
        OptimizerRunRecord failed = updates.getValue();
        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.startedAt()).isNotNull();
        assertThat(failed.finishedAt()).isNotNull();
        assertThat(guard.isOptimizationRunning()).isFalse();
    }

    @Test
    void viewIncludesFailureMessage() {
        String message = "Not enough questions for product kubernetes: tune=4, validate=9, "
                + "required=10";
        when(runs.run("run-1")).thenReturn(Optional.of(run("run-1", "FAILED", "job-1")));
        when(jobs.get("job-1")).thenReturn(job("job-1", AdminJobStatus.FAILED, message));

        AdminOptimizerService.OptimizerRunView failed = service.view("run-1");

        assertThat(failed.failureMessage()).isEqualTo(message);

        when(runs.run("run-2")).thenReturn(Optional.of(run("run-2", "COMPLETED", "job-1")));

        AdminOptimizerService.OptimizerRunView completed = service.view("run-2");

        assertThat(completed.failureMessage()).isNull();
    }

    @Test
    void coverageIsCachedAcrossViews() {
        when(runs.run("run-1")).thenReturn(Optional.of(run("run-1", "COMPLETED", null)));
        EvalQuestion question = new EvalQuestion("q-1", "question",
                EvalQuestion.Category.NATURAL_EN, "test-source", "maven", null, ".*", null,
                List.of());
        EvalSetLoader loader = mock(EvalSetLoader.class);
        when(loader.load(any())).thenReturn(new EvalQuestionSet(1, List.of(question)));
        AdminOptimizerService cached = new AdminOptimizerService(runs, profiles, policyCodec,
                profileCodec, ranking, jobs, evalFiles, loader, evals, new MaintenanceGuard(),
                audit);

        AdminOptimizerService.OptimizerRunView first = cached.view("run-1");
        cached.view("run-1");

        assertThat(first.coverage()).isNotNull();
        verify(loader, times(1)).load(any());
    }

    @Test
    void applyRequiresTheBaselineRevisionAndMergesTheDelta() {
        OptimizerRunRecord run = run("run-1", 1L, "{\"version\":1}");
        when(runs.run("run-1")).thenReturn(Optional.of(run));
        when(runs.candidate(7L)).thenReturn(Optional.of(new OptimizerCandidateRecord(7L, "run-1",
                1, "VALIDATE", "{\"bm25Operator\":\"OR\"}", "{}", true, 0.7, "ok",
                Instant.now())));
        when(profiles.find("maven")).thenReturn(Optional.of(new RankingProfileRecord("maven",
                "{\"version\":1}", 1L, Instant.now(), "admin")));
        when(evals.currentCorpusFingerprint()).thenReturn("fp");

        service.apply("run-1", new AdminOptimizerService.ApplyRequest(7L, 1L), "admin");

        verify(ranking).save(any(), any());
        verify(audit).record("admin", "optimizer.apply", "maven", "APPLIED");
    }

    @Test
    void applyRejectsTheBaselineCandidate() {
        OptimizerRunRecord run = run("run-1", 1L, "{}");
        when(runs.run("run-1")).thenReturn(Optional.of(run));
        when(runs.candidate(7L)).thenReturn(Optional.of(new OptimizerCandidateRecord(7L, "run-1",
                0, "BASELINE", "{}", "{}", true, 0.7, "baseline", Instant.now())));

        assertThatThrownBy(() -> service.apply("run-1",
                new AdminOptimizerService.ApplyRequest(7L, 1L), "admin"))
                .isInstanceOf(OptimizerConflictException.class)
                .hasMessageContaining("baseline");

        verify(ranking, never()).save(any(), any());
    }

    @Test
    void applyRejectsANonFeasibleCandidate() {
        OptimizerRunRecord run = run("run-1", 1L, "{}");
        when(runs.run("run-1")).thenReturn(Optional.of(run));
        when(runs.candidate(7L)).thenReturn(Optional.of(new OptimizerCandidateRecord(7L, "run-1",
                1, "FULL", "{}", "{}", false, 0.7, "recall drop 0.300 > 0.020",
                Instant.now())));

        assertThatThrownBy(() -> service.apply("run-1",
                new AdminOptimizerService.ApplyRequest(7L, 1L), "admin"))
                .isInstanceOf(OptimizerConflictException.class)
                .hasMessageContaining("feasible");

        verify(ranking, never()).save(any(), any());
    }

    @Test
    void applyRejectsANonFinalistCandidate() {
        OptimizerRunRecord run = run("run-1", 1L, "{}");
        when(runs.run("run-1")).thenReturn(Optional.of(run));
        when(runs.candidate(7L)).thenReturn(Optional.of(new OptimizerCandidateRecord(7L, "run-1",
                1, "FULL", "{}", "{}", true, 0.7, "feasible", Instant.now())));

        assertThatThrownBy(() -> service.apply("run-1",
                new AdminOptimizerService.ApplyRequest(7L, 1L), "admin"))
                .isInstanceOf(OptimizerConflictException.class)
                .hasMessageContaining("validated finalist");

        verify(ranking, never()).save(any(), any());
    }

    @Test
    void applyRejectsAStaleProfile() {
        OptimizerRunRecord run = run("run-1", 1L, "{}");
        when(runs.run("run-1")).thenReturn(Optional.of(run));
        when(runs.candidate(7L)).thenReturn(Optional.of(new OptimizerCandidateRecord(7L, "run-1",
                1, "VALIDATE", "{}", "{}", true, 0.7, "ok", Instant.now())));
        when(profiles.find("maven")).thenReturn(Optional.of(new RankingProfileRecord("maven", "{}",
                2L, Instant.now(), "admin")));

        assertThatThrownBy(() -> service.apply("run-1",
                new AdminOptimizerService.ApplyRequest(7L, 1L), "admin"))
                .isInstanceOf(OptimizerConflictException.class);
    }

    private Path writeEvalSet(int tune, int validate, String product) throws IOException {
        StringBuilder yaml = new StringBuilder("version: 1\nquestions:\n");
        int tuneCount = 0;
        int validateCount = 0;
        int index = 0;
        while (tuneCount < tune || validateCount < validate) {
            String id = "q-" + product + "-" + index++;
            if (EvalSplit.isTune(id, 42L)) {
                if (tuneCount >= tune) {
                    continue;
                }
                tuneCount++;
            } else {
                if (validateCount >= validate) {
                    continue;
                }
                validateCount++;
            }
            yaml.append("  - id: ").append(id).append('\n')
                    .append("    question: question ").append(id).append('\n')
                    .append("    source: test-source\n")
                    .append("    product: ").append(product).append('\n')
                    .append("    title_regex: \".*\"\n");
        }
        Path file = tempDir.resolve(product + "-" + tune + "-" + validate + ".yaml");
        Files.writeString(file, yaml.toString());
        return file;
    }

    private static RankingOptimizationPolicy policy(int min, int exploratoryBelow,
            boolean allowSmallSets) {
        RankingOptimizationPolicy defaults = RankingOptimizationPolicy.defaults();
        return new RankingOptimizationPolicy(defaults.version(),
                new RankingOptimizationPolicy.Quality(0.02, 0.02, 0.02, min,
                        exploratoryBelow, allowSmallSets, defaults.quality().minScoreGain()),
                defaults.answerability(), defaults.performance(), defaults.objective(),
                defaults.budget(), defaults.scope(), defaults.safety());
    }

    private OptimizerRunRecord run(String id, String status, String jobId) {
        Instant now = Instant.now();
        return new OptimizerRunRecord(id, "maven", "questions.yaml",
                policyCodec.write(RankingOptimizationPolicy.defaults()), null, 0L, null, "hash",
                status, jobId, "fp", "admin", now, now, now, null, null, null, null, null, null,
                null, 0L);
    }

    private static AdminJob job(String id, AdminJobStatus status, String message) {
        Instant now = Instant.now();
        return new AdminJob(id, AdminJobType.OPTIMIZE, status, "{}", message, "admin", now, now,
                now, null, 0, 0, "items", 0.0, null, null);
    }

    private static OptimizerRunRecord run(String id, long baselineRev, String baseline) {
        Instant now = Instant.now();
        return new OptimizerRunRecord(id, "maven", "questions.yaml", "{\"version\":1}", baseline,
                baselineRev, baseline, "hash", "COMPLETED", "job-1", "fp", "admin", now, now, now,
                null, null, null, null, null, null, null, 0L);
    }
}
