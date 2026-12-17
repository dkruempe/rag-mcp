package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;

import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.index.SearchIndex;
import io.github.dkruempe.kb.ingest.schedule.IngestScheduleState;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.EmbeddingRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParameters;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Embedding-cache consistency of the runtime status: missing coverage of active chunks
 * is actionable index lag, stale cache rows left behind by re-chunking are informational
 * only, and unavailable embeddings are reported as zero without degrading the status.
 *
 * <p>Vectors and covered chunks are distinct: identical chunk text shares one cached
 * vector, so fewer vectors than chunks is normal and must not look like missing
 * coverage.</p>
 */
class RuntimeStatusServiceTest {

    private final JdbcTemplate jdbc = mock(JdbcTemplate.class);
    private final SearchIndex index = mock(SearchIndex.class);
    private final IndexStateRepository indexState = mock(IndexStateRepository.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final DocumentRepository documents = mock(DocumentRepository.class);
    private final SkippedItemRepository skippedItems = mock(SkippedItemRepository.class);
    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final KbProperties properties = new KbProperties();
    private final OnnxSelfTestState selfTest = new OnnxSelfTestState();
    private final JobExplorer jobExplorer = mock(JobExplorer.class);

    private RuntimeStatusService service;

    @BeforeEach
    void setUp() throws Exception {
        service = new RuntimeStatusService(jdbc, index, indexState, chunks, documents,
                skippedItems, embeddings, properties, selfTest, new IngestScheduleState(),
                jobExplorer);
        when(jdbc.queryForObject("VALUES 1", Integer.class)).thenReturn(1);
        when(indexState.load()).thenReturn(
                new IndexState(7L, 3L, 10L, Instant.parse("2026-10-24T10:00:00Z")));
        when(chunks.countActive()).thenReturn(10L);
        when(documents.maxRev()).thenReturn(7L);
        when(documents.count()).thenReturn(2L);
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(10L, 1));
        when(embeddings.modelId()).thenReturn("multilingual-e5-small");
        when(index.annSelfRecall(anyInt())).thenReturn(SearchIndex.AnnRecall.DISABLED);
    }

    private void stubCoverage(long vectors, long covered, long orphans) {
        when(embeddings.coverage())
                .thenReturn(new EmbeddingRepository.Coverage(vectors, covered, orphans));
    }

    @Test
    void reportsReadyWhenEmbeddingCacheCoversActiveChunks() {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        selfTest.recordEmbedding(OnnxSelfTestState.Result.passed(4L));

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("embedded_vectors", 10L)
                .containsEntry("covered_chunks", 10L)
                .containsEntry("embedding_coverage_ratio", 1.0)
                .containsEntry("orphaned_embeddings", 0L)
                .containsEntry("embedding_model", "multilingual-e5-small")
                .containsEntry("embedding", "ready")
                .containsEntry("embedding_self_test", "passed")
                .containsEntry("ingest_schedule_enabled", false)
                .containsEntry("last_ingest_status", "NEVER_RUN")
                .containsEntry("last_ingest_error", "")
                .containsEntry("next_run", "")
                .doesNotContainKey("embedding_lag");
    }

    @Test
    void reportsTheLatestBatchExecutionInsteadOfTheSchedulerState() {
        JobInstance instance = new JobInstance(1L, "ingestJob");
        JobExecution execution = new JobExecution(42L, instance, new JobParameters());
        execution.setStatus(BatchStatus.COMPLETED);
        execution.setExitStatus(ExitStatus.COMPLETED);
        execution.setStartTime(LocalDateTime.of(2026, 12, 5, 18, 0));
        execution.setEndTime(LocalDateTime.of(2026, 12, 5, 18, 5));
        when(jobExplorer.getLastJobInstance("ingestJob")).thenReturn(instance);
        when(jobExplorer.getLastJobExecution(instance)).thenReturn(execution);

        RuntimeStatus status = service.status(false);

        assertThat(status.details())
                .containsEntry("last_ingest_status", "COMPLETED")
                .containsEntry("last_ingest_started_at",
                        execution.getStartTime().atZone(ZoneId.systemDefault())
                                .toInstant().toString())
                .containsEntry("scheduler_last_status", "NEVER_RUN");
    }

    @Test
    void failedEmbeddingSelfTestReportsFallbackAndDegrades() {
        when(embeddings.available()).thenReturn(false);
        selfTest.recordEmbedding(OnnxSelfTestState.Result.failed(
                "Cannot load embedding model /data/models/e5.onnx", 12L));

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.DEGRADED);
        assertThat(status.reasons()).contains(
                "Embedding self-test failed: Cannot load embedding model "
                        + "/data/models/e5.onnx; vector and hybrid search fall back to keyword");
        assertThat(status.details())
                .containsEntry("embedding", "fallback")
                .containsEntry("embedding_self_test", "failed");
        assertThat(status.nextStep()).contains("model").contains("keyword fallback");
    }

    @Test
    void failedRerankSelfTestIsReportedWithoutDisablingEmbeddings() {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        selfTest.recordRerank(OnnxSelfTestState.Result.failed("non-finite logits", 3L));

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.DEGRADED);
        assertThat(status.reasons()).contains(
                "Rerank self-test failed: non-finite logits; hybrid search keeps its "
                        + "retrieval order");
        assertThat(status.details())
                .containsEntry("embedding", "ready")
                .containsEntry("rerank", "fallback")
                .containsEntry("rerank_self_test", "failed");
    }

    @Test
    void fewerVectorsThanChunksIsNotMissingCoverage() throws Exception {
        // 34791 chunks, but only 34746 distinct vectors because identical chunk text
        // shares one cache row. Coverage is still complete.
        when(chunks.countActive()).thenReturn(34_791L);
        when(index.stats()).thenReturn(new SearchIndex.IndexStats(34_791L, 1));
        when(embeddings.available()).thenReturn(true);
        stubCoverage(34_746L, 34_791L, 0L);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("embedded_vectors", 34_746L)
                .containsEntry("covered_chunks", 34_791L)
                .containsEntry("embedding_coverage_ratio", 1.0)
                .containsEntry("dedup_factor", 1.001)
                .doesNotContainKey("embedding_lag");
    }

    @Test
    void missingCoverageDegradesAndCountsAsIndexLag() {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(8L, 8L, 0L);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.DEGRADED);
        assertThat(status.reasons()).containsExactly(
                "Embedding coverage is incomplete: covered_chunks=8 of chunks=10 (coverage 0.8)");
        assertThat(status.details())
                .containsEntry("embedding_lag", true)
                .containsEntry("embedded_vectors", 8L)
                .containsEntry("covered_chunks", 8L)
                .containsEntry("embedding_coverage_ratio", 0.8);
        assertThat(status.nextStep()).contains("--kb.mode=rebuild-index");
    }

    @Test
    void staleCacheRowsAreInformationalAndKeepStatusReady() {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(98_000L, 10L, 97_990L);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("embedded_vectors", 98_000L)
                .containsEntry("covered_chunks", 10L)
                .containsEntry("orphaned_embeddings", 97_990L)
                .doesNotContainKey("embedding_lag");
    }

    @Test
    void deprecatedAliasesKeepTheirOldMeaningForOneRelease() {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(9L, 10L, 0L);

        RuntimeStatus status = service.status();

        // embedded_chunks always meant cache rows/vectors, embedded_coverage chunks.
        assertThat(status.details())
                .containsEntry("embedded_chunks", 9L)
                .containsEntry("embedded_coverage", 10L);
    }

    @Test
    void unavailableEmbeddingsReportZeroWithoutReason() {
        when(embeddings.available()).thenReturn(false);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("embedded_vectors", 0L)
                .containsEntry("covered_chunks", 0L)
                .containsEntry("embedding_coverage_ratio", 0.0)
                .containsEntry("orphaned_embeddings", 0L);
    }

    @Test
    void healthySelfRecallStaysReadyAndReportsTheSample() throws Exception {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        when(index.annSelfRecall(anyInt())).thenReturn(
                new SearchIndex.AnnRecall(200, 200, 1.0, 0.9812, 1.0, 84L, "measured"));

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("ann_recall", 1.0)
                .containsEntry("ann_recall_hits", 200)
                .containsEntry("ann_recall_samples", 200)
                .containsEntry("ann_recall_ci_low", 0.9812)
                .containsEntry("ann_recall_ci_high", 1.0)
                .containsEntry("ann_recall_duration_ms", 84L);
    }

    @Test
    void selfRecallBelowTargetDegradesWithTheDocumentedReason() throws Exception {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        when(index.annSelfRecall(anyInt())).thenReturn(
                new SearchIndex.AnnRecall(200, 180, 0.9, 0.8509, 0.9361, 120L, "measured"));

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.DEGRADED);
        assertThat(status.reasons())
                .anySatisfy(reason -> assertThat(reason).startsWith("ann_recall_below_target"));
        assertThat(status.details())
                .containsEntry("ann_recall", 0.9)
                .containsEntry("ann_recall_samples", 200)
                .containsEntry("ann_recall_ci_low", 0.8509)
                .containsEntry("ann_recall_ci_high", 0.9361);
        assertThat(status.nextStep()).contains("--kb.mode=rebuild-index");
    }

    @Test
    void zeroSamplesDisablesTheProbeWithoutDegrading() throws Exception {
        properties.getHealth().setAnnRecallSamples(0);
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("ann_recall", "disabled")
                .containsEntry("ann_recall_samples", 0);
        verify(index, never()).annSelfRecall(anyInt());
    }

    @Test
    void guiStatusSkipsTheAnnProbeAndReportsNotChecked() throws Exception {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);

        RuntimeStatus status = service.status(false);

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.details())
                .containsEntry("ann_recall", "not_checked")
                .containsEntry("ann_recall_samples", 0);
        verify(index, never()).annSelfRecall(anyInt());
    }

    @Test
    void probeFailureIsInformationalOnly() throws Exception {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        when(index.annSelfRecall(anyInt())).thenThrow(new java.io.IOException("index closed"));

        RuntimeStatus status = service.status();

        assertThat(status.status()).isEqualTo(RuntimeStatus.Status.READY);
        assertThat(status.reasons()).isEmpty();
        assertThat(status.details())
                .containsEntry("ann_recall", "unavailable")
                .containsEntry("ann_recall_samples", 0);
    }

    @Test
    void repeatedStatusWithoutAnnProbeIsServedFromTheShortTtlCache() throws Exception {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        Instant now = Instant.parse("2026-12-17T10:00:00Z");
        service.useClock(Clock.fixed(now, ZoneOffset.UTC));

        RuntimeStatus first = service.status(false);
        RuntimeStatus second = service.status(false);

        assertThat(second).isSameAs(first);
        verify(jdbc, times(1)).queryForObject("VALUES 1", Integer.class);
        verify(indexState, times(1)).load();
        verify(chunks, times(1)).countActive();
        verify(documents, times(1)).maxRev();
        verify(documents, times(1)).count();
        verify(documents, times(1)).corpusFingerprint();
        verify(index, times(1)).stats();
        verify(embeddings, times(1)).coverage();
        verify(index, never()).annSelfRecall(anyInt());
    }

    @Test
    void statusCacheRefreshesAfterTheTtlExpires() throws Exception {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        service.useClock(Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));

        RuntimeStatus first = service.status(false);
        service.useClock(Clock.fixed(Instant.parse("2026-12-17T10:00:01Z"), ZoneOffset.UTC));
        RuntimeStatus cached = service.status(false);
        service.useClock(Clock.fixed(Instant.parse("2026-12-17T10:00:03Z"), ZoneOffset.UTC));
        RuntimeStatus refreshed = service.status(false);

        assertThat(cached).isSameAs(first);
        assertThat(refreshed).isNotSameAs(first);
        assertThat(refreshed.details().get("checked_at"))
                .isEqualTo("2026-12-17T10:00:03Z");
        verify(jdbc, times(2)).queryForObject("VALUES 1", Integer.class);
        verify(index, times(2)).stats();
        verify(embeddings, times(2)).coverage();
    }

    @Test
    void statusWithAndWithoutAnnProbeAreCachedSeparately() throws Exception {
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        service.useClock(Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));

        RuntimeStatus withoutProbe = service.status(false);
        RuntimeStatus withProbe = service.status(true);
        RuntimeStatus cachedWithout = service.status(false);
        RuntimeStatus cachedWith = service.status();

        assertThat(cachedWithout).isSameAs(withoutProbe);
        assertThat(cachedWith).isSameAs(withProbe);
        assertThat(withProbe.details()).containsEntry("ann_recall", "disabled");
        verify(jdbc, times(2)).queryForObject("VALUES 1", Integer.class);
        verify(index, times(2)).stats();
        verify(embeddings, times(2)).coverage();
    }

    @Test
    void zeroStatusCacheTtlDisablesTheCache() throws Exception {
        properties.getHealth().setStatusCacheTtlMs(0);
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);

        service.status(false);
        service.status(false);

        verify(jdbc, times(2)).queryForObject("VALUES 1", Integer.class);
        verify(index, times(2)).stats();
        verify(embeddings, times(2)).coverage();
    }

    @Test
    void downStatusResultsAreCachedLikeAnyOtherStatus() throws Exception {
        when(jdbc.queryForObject("VALUES 1", Integer.class))
                .thenThrow(new IllegalStateException("XSDB6"))
                .thenReturn(1);
        when(embeddings.available()).thenReturn(true);
        stubCoverage(10L, 10L, 0L);
        service.useClock(Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));

        RuntimeStatus first = service.status(false);
        RuntimeStatus cached = service.status(false);

        assertThat(first.status()).isEqualTo(RuntimeStatus.Status.DOWN);
        assertThat(cached).isSameAs(first);
        verify(jdbc, times(1)).queryForObject("VALUES 1", Integer.class);

        service.useClock(Clock.fixed(Instant.parse("2026-12-17T10:00:03Z"), ZoneOffset.UTC));
        RuntimeStatus recovered = service.status(false);
        assertThat(recovered.status()).isEqualTo(RuntimeStatus.Status.READY);
        verify(jdbc, times(2)).queryForObject("VALUES 1", Integer.class);
    }
}
