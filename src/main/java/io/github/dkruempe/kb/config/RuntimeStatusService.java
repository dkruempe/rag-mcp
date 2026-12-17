package io.github.dkruempe.kb.config;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.index.SearchIndex;
import io.github.dkruempe.kb.ingest.schedule.IngestScheduleState;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.SkippedItemRepository;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Single source of truth for runtime state. Health, {@code kb status}/{@code kb doctor}
 * and the MCP {@code kb_health} tool all read this view instead of re-deriving it.
 */
@Service
public class RuntimeStatusService {

    private static final Logger log = LoggerFactory.getLogger(RuntimeStatusService.class);

    /**
     * A sampled self-recall below this is actionable: the index holds the
     * vectors but the approximate graph does not return them.
     */
    static final double ANN_RECALL_TARGET = 0.98;

    private static final String REBUILD_HINT =
            "Run --kb.mode=rebuild-index (or --kb.mode=batch for pending documents) "
                    + "to catch up the Lucene index.";
    private static final String RETRY_HINT =
            "Run --kb.mode=retry-failed to retry failed documents and unresolved skipped items.";
    private static final String REBUILD_AND_RETRY_HINT =
            REBUILD_HINT + " Then run --kb.mode=retry-failed for failed documents and "
                    + "unresolved skipped items.";
    private static final String MODEL_FALLBACK_HINT =
            "Check the ONNX model/tokenizer files and the error in $KB_HOME/logs/kb.log, then "
                    + "restart serve. Search keeps working with keyword fallback; no rebuild is "
                    + "required for a model failure.";

    private final JdbcTemplate jdbc;
    private final SearchIndex index;
    private final IndexStateRepository indexState;
    private final ChunkRepository chunks;
    private final DocumentRepository documents;
    private final SkippedItemRepository skippedItems;
    private final EmbeddingService embeddings;
    private final KbProperties properties;
    private final OnnxSelfTestState selfTest;
    private final IngestScheduleState ingestSchedule;
    private final JobExplorer jobExplorer;
    private final Object statusCacheLock = new Object();
    private volatile Clock clock = Clock.systemUTC();
    private volatile CacheEntry cachedWithoutAnn;
    private volatile CacheEntry cachedWithAnn;

    public RuntimeStatusService(JdbcTemplate jdbc, SearchIndex index, IndexStateRepository indexState,
            ChunkRepository chunks, DocumentRepository documents, SkippedItemRepository skippedItems,
            EmbeddingService embeddings, KbProperties properties, OnnxSelfTestState selfTest,
            IngestScheduleState ingestSchedule, JobExplorer jobExplorer) {
        this.jdbc = jdbc;
        this.index = index;
        this.indexState = indexState;
        this.chunks = chunks;
        this.documents = documents;
        this.skippedItems = skippedItems;
        this.embeddings = embeddings;
        this.properties = properties;
        this.selfTest = selfTest;
        this.ingestSchedule = ingestSchedule;
        this.jobExplorer = jobExplorer;
    }

    public RuntimeStatus status() {
        return status(true);
    }

    /** Test hook: deterministic TTL/checked_at without sleeping. */
    void useClock(Clock clock) {
        this.clock = clock;
    }

    /**
     * Status view with a short-TTL cache ({@code kb.health.status-cache-ttl-ms},
     * default 2000 ms, 0 disables). The ANN-probe and no-probe variants are
     * cached separately; returned DOWN errors are cached like any other result.
     *
     * @param runAnnProbe when false the sampled ANN self-recall is reported as
     *                    {@code not_checked}; health and CLI keep using the
     *                    measured variant
     */
    public RuntimeStatus status(boolean runAnnProbe) {
        long ttlMs = properties.getHealth().getStatusCacheTtlMs();
        if (ttlMs <= 0) {
            return computeStatus(runAnnProbe);
        }
        Instant now = Instant.now(clock);
        CacheEntry entry = runAnnProbe ? cachedWithAnn : cachedWithoutAnn;
        if (entry != null && now.isBefore(entry.expiresAt())) {
            return entry.status();
        }
        synchronized (statusCacheLock) {
            now = Instant.now(clock);
            entry = runAnnProbe ? cachedWithAnn : cachedWithoutAnn;
            if (entry != null && now.isBefore(entry.expiresAt())) {
                return entry.status();
            }
            RuntimeStatus computed = computeStatus(runAnnProbe);
            CacheEntry fresh = new CacheEntry(now.plusMillis(ttlMs), computed);
            if (runAnnProbe) {
                cachedWithAnn = fresh;
            } else {
                cachedWithoutAnn = fresh;
            }
            return computed;
        }
    }

    private RuntimeStatus computeStatus(boolean runAnnProbe) {
        Map<String, Object> details = new LinkedHashMap<>();
        details.put("checked_at", Instant.now(clock).toString());
        details.put("build_sha", BuildInfo.commit());
        details.put("build_dirty", BuildInfo.dirty());
        details.put("build_time", BuildInfo.builtAt());
        appendScheduleDetails(details);

        Integer one;
        try {
            one = jdbc.queryForObject("VALUES 1", Integer.class);
        } catch (RuntimeException e) {
            log.warn("Derby probe failed", e);
            details.put("derby", "unreachable");
            details.put("error", "see KB_HOME/logs/kb.log for details");
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Derby is unreachable"),
                    "Check kb.db.url and that no other process holds the Derby directory.", details);
        }
        if (one == null || one != 1) {
            details.put("derby", "unexpected probe result");
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Derby probe returned " + one + " instead of 1"),
                    "Check kb.db.url and the Derby log for a broken database.", details);
        }

        IndexState state;
        long dbChunks;
        long maxRev;
        long documentCount;
        long failedDocuments;
        long unresolvedSkipped;
        try {
            state = indexState.load();
            dbChunks = chunks.countActive();
            maxRev = documents.maxRev();
            documentCount = documents.count();
            failedDocuments = documents.countByStatus(DocumentStatus.FAILED);
            unresolvedSkipped = skippedItems.countUnresolved();
        } catch (RuntimeException e) {
            log.warn("Derby read for the status page failed", e);
            details.put("derby", "unreachable");
            details.put("error", "see KB_HOME/logs/kb.log for details");
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Derby read failed"),
                    "Check kb.db.url and the Derby log for a broken database.", details);
        }

        details.put("derby", "up");
        try {
            String fingerprint = documents.corpusFingerprint();
            if (fingerprint != null) {
                details.put("corpus_fingerprint", dbChunks + ":" + fingerprint);
            }
        } catch (RuntimeException e) {
            log.debug("Cannot compute corpus fingerprint: {}", message(e));
        }
        details.put("failed_documents", failedDocuments);
        details.put("unresolved_skipped_items", unresolvedSkipped);

        long luceneChunks;
        int segments;
        try {
            var stats = index.stats();
            luceneChunks = stats.chunkCount();
            segments = stats.segments();
        } catch (Exception e) {
            log.warn("Lucene probe failed", e);
            details.put("derby", "up");
            details.put("lucene", "unreachable");
            details.put("error", "see KB_HOME/logs/kb.log for details");
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Lucene is unreachable"),
                    "Check kb.index.path and the log file, then run --kb.mode=rebuild-index.", details);
        }

        details.put("derby", "up");
        details.put("documents", documentCount);
        details.put("chunks", dbChunks);
        Map<io.github.dkruempe.kb.domain.ChunkKind, Long> chunksByKind = chunks.countByKind();
        if (chunksByKind != null && !chunksByKind.isEmpty()) {
            Map<String, Long> byKind = new LinkedHashMap<>();
            chunksByKind.forEach((kind, count) ->
                    byKind.put(kind.name().toLowerCase(java.util.Locale.ROOT), count));
            details.put("chunks_by_kind", byKind);
        }
        details.put("indexed_chunks", luceneChunks);
        details.put("lucene_segments", segments);
        details.put("lucene_gen", state.luceneGen());
        details.put("derby_rev", state.derbyRev());
        details.put("max_document_rev", maxRev);
        details.put("indexed_at", state.updatedAt() == null ? "" : state.updatedAt().toString());

        OnnxSelfTestState.Result embeddingTest = selfTest.embedding();
        OnnxSelfTestState.Result rerankTest = selfTest.rerank();
        details.put("embedding_self_test", embeddingTest.status());
        details.put("rerank_self_test", rerankTest.status());

        long embeddedVectors = 0L;
        long coveredChunks = 0L;
        long orphanedEmbeddings = 0L;
        boolean embeddingAvailable = embeddings.available();
        if (embeddingAvailable) {
            // One statement keeps vectors, coverage and orphans consistent and
            // avoids three Derby scans on every status request.
            var coverage = embeddings.coverage();
            embeddedVectors = coverage.vectors();
            coveredChunks = coverage.covered();
            orphanedEmbeddings = coverage.orphans();
            String modelId = embeddings.modelId();
            details.put("embedding_model", modelId == null ? "" : modelId);
        }
        details.put("embedded_vectors", embeddedVectors);
        details.put("covered_chunks", coveredChunks);
        details.put("embedding_coverage_ratio", coverageRatio(coveredChunks, dbChunks));
        // Chunks per distinct vector: identical chunk text shares one cache row
        // (primary key is chunk_hash + model), so embedded_vectors is normally
        // smaller than covered_chunks by design, not a coverage gap.
        details.put("dedup_factor", dedupFactor(coveredChunks, embeddedVectors));
        // Deprecated aliases, kept for one release: embedded_chunks always meant
        // cache rows (vectors), embedded_coverage always meant covered chunks.
        details.put("embedded_chunks", embeddedVectors);
        details.put("embedded_coverage", coveredChunks);
        details.put("orphaned_embeddings", orphanedEmbeddings);

        // Distinguish an intentionally keyword-only install (missing model, no
        // reason, stays READY) from a model that loaded but failed its self-test
        // (fallback, DEGRADED). Uses the same names as the MCP health contract.
        boolean embeddingFallback = embeddingTest.failed();
        boolean rerankFallback = rerankTest.failed();
        if (embeddingFallback) {
            details.put("embedding", "fallback");
        } else if (embeddingAvailable) {
            details.put("embedding", "ready");
        } else if (!properties.getEmbedding().isEnabled()) {
            details.put("embedding", "disabled");
        } else {
            details.put("embedding", "unavailable");
        }
        if (rerankFallback) {
            details.put("rerank", "fallback");
        }

        List<String> reasons = new ArrayList<>();
        if (embeddingFallback) {
            reasons.add("Embedding self-test failed: " + detailOr(embeddingTest)
                    + "; vector and hybrid search fall back to keyword");
        }
        if (rerankFallback) {
            reasons.add("Rerank self-test failed: " + detailOr(rerankTest)
                    + "; hybrid search keeps its retrieval order");
        }
        // Coverage says the vectors exist; the probe says the approximate graph
        // can still find them. Disabled by design at samples=0, so a caller that
        // does not want the cost gets the old behaviour without a reason.
        boolean annRecallLow = false;
        int annSamples = properties.getHealth().getAnnRecallSamples();
        SearchIndex.AnnRecall recall = annSamples <= 0
                ? SearchIndex.AnnRecall.DISABLED
                : !runAnnProbe ? SearchIndex.AnnRecall.NOT_CHECKED
                : probeAnnRecall(annSamples);
        if (recall.measured()) {
            details.put("ann_recall", recall.recall());
            details.put("ann_recall_hits", recall.hits());
            details.put("ann_recall_samples", recall.samples());
            details.put("ann_recall_ci_low", recall.ciLow());
            details.put("ann_recall_ci_high", recall.ciHigh());
            details.put("ann_recall_duration_ms", recall.durationMs());
            if (recall.recall() < ANN_RECALL_TARGET) {
                annRecallLow = true;
                reasons.add("ann_recall_below_target: ANN self-recall=" + recall.recall()
                        + " (hits=" + recall.hits() + "/" + recall.samples()
                        + ", Wilson 95% CI " + recall.ciLow() + "-" + recall.ciHigh()
                        + ") is below target " + ANN_RECALL_TARGET);
            }
        } else {
            details.put("ann_recall", recall.status());
            details.put("ann_recall_samples", 0);
            details.put("ann_recall_ci_low", 0.0);
            details.put("ann_recall_ci_high", 0.0);
        }

        boolean indexLag = false;
        if (dbChunks != luceneChunks) {
            details.put("index_lag", true);
            reasons.add("Chunk counts differ: Derby=" + dbChunks + ", Lucene=" + luceneChunks);
            indexLag = true;
        }
        if (state.derbyRev() < maxRev) {
            details.put("index_lag", true);
            reasons.add("Lucene is behind Derby: derby_rev=" + state.derbyRev()
                    + ", max_document_rev=" + maxRev);
            indexLag = true;
        }
        boolean embeddingNeedsRebuild = false;
        if (embeddingAvailable && coveredChunks < dbChunks) {
            details.put("embedding_lag", true);
            reasons.add("Embedding coverage is incomplete: covered_chunks=" + coveredChunks
                    + " of chunks=" + dbChunks + " (coverage "
                    + coverageRatio(coveredChunks, dbChunks) + ")");
            embeddingNeedsRebuild = true;
        }
        boolean attention = failedDocuments > 0 || unresolvedSkipped > 0;
        if (attention) {
            reasons.add(failedDocuments + " failed documents / " + unresolvedSkipped
                    + " skipped items need attention");
        }

        if (reasons.isEmpty()) {
            return new RuntimeStatus(RuntimeStatus.Status.READY, List.of(),
                    "No action required; Derby and Lucene are consistent.", details);
        }
        boolean rebuild = indexLag || embeddingNeedsRebuild || annRecallLow;
        String nextStep;
        if (embeddingFallback || rerankFallback) {
            nextStep = MODEL_FALLBACK_HINT;
        } else if (rebuild && attention) {
            nextStep = REBUILD_AND_RETRY_HINT;
        } else if (rebuild) {
            nextStep = REBUILD_HINT;
        } else {
            nextStep = RETRY_HINT;
        }
        return new RuntimeStatus(RuntimeStatus.Status.DEGRADED, reasons, nextStep, details);
    }

    /**
     * Runs the sampled self-recall probe. A probe failure must not turn a
     * healthy store into DOWN: it becomes {@code unavailable} in the details
     * and the other checks decide the status.
     */
    private SearchIndex.AnnRecall probeAnnRecall(int samples) {
        try {
            return index.annSelfRecall(samples);
        } catch (Exception e) {
            log.warn("ANN self-recall probe failed: {}", message(e));
            return SearchIndex.AnnRecall.UNAVAILABLE;
        }
    }

    /**
     * Freshness of the opt-in ingest scheduler. Always present, even when the
     * scheduler is disabled, so {@code kb_health}, {@code status} and
     * {@code /status} expose the same keys. Null timestamps become empty strings
     * because {@link RuntimeStatus} copies the map with {@code Map.copyOf}.
     */
    private void appendScheduleDetails(Map<String, Object> details) {
        IngestScheduleState.Snapshot schedule =
                ingestSchedule == null ? null : ingestSchedule.snapshot();
        details.put("ingest_schedule_enabled", schedule != null && schedule.enabled());
        details.put("ingest_schedule_cron", schedule == null ? "" : schedule.cron());
        // The scheduler lives in memory and resets with the JVM, so its state
        // is reported under scheduler_*; last_ingest_* comes from Batch.
        details.put("scheduler_last_started_at",
                instant(schedule == null ? null : schedule.lastStartedAt()));
        details.put("scheduler_last_finished_at",
                instant(schedule == null ? null : schedule.lastFinishedAt()));
        details.put("scheduler_last_status", schedule == null
                ? IngestScheduleState.Status.NEVER_RUN.name() : schedule.lastStatus().name());
        details.put("scheduler_last_error", schedule == null ? "" : schedule.lastError());
        details.put("next_run", instant(schedule == null ? null : schedule.nextRun()));
        appendLastIngestDetails(details);
    }

    /**
     * Latest ingest execution from the Batch metadata, not the scheduler: a
     * {@code batch}, {@code admin} or {@code kb_ingest} run is not reflected in
     * the in-memory scheduler state, and a restart resets it to NEVER_RUN.
     */
    private void appendLastIngestDetails(Map<String, Object> details) {
        JobExecution execution = latestIngestExecution();
        details.put("last_ingest_started_at",
                execution == null ? "" : localInstant(execution.getStartTime()));
        details.put("last_ingest_finished_at",
                execution == null ? "" : localInstant(execution.getEndTime()));
        details.put("last_ingest_status",
                execution == null ? "NEVER_RUN" : execution.getStatus().name());
        details.put("last_ingest_source", execution == null ? ""
                : nullSafe(execution.getJobParameters().getString("source")));
        details.put("last_ingest_error", execution == null ? "" : exitDescription(execution));
    }

    private JobExecution latestIngestExecution() {
        if (jobExplorer == null) {
            return null;
        }
        try {
            JobInstance instance = jobExplorer.getLastJobInstance(properties.getJob());
            return instance == null ? null : jobExplorer.getLastJobExecution(instance);
        } catch (RuntimeException e) {
            log.warn("Cannot read the last ingest execution: {}", message(e));
            return null;
        }
    }

    private static String localInstant(LocalDateTime value) {
        return value == null ? ""
                : value.atZone(ZoneId.systemDefault()).toInstant().toString();
    }

    private static String exitDescription(JobExecution execution) {
        String description = execution.getExitStatus().getExitDescription();
        if (description == null || description.isBlank()) {
            return "";
        }
        String firstLine = description.lines().findFirst().orElse("");
        return firstLine.length() > 200 ? firstLine.substring(0, 200) : firstLine;
    }

    private static String nullSafe(String value) {
        return value == null ? "" : value;
    }

    private static String instant(Instant value) {
        return value == null ? "" : value.toString();
    }

    /** Covered chunks divided by active chunks, rounded to four decimals (0..1). */
    /** Covered chunks per distinct vector; 1.0 when there is nothing to dedupe. */
    static double dedupFactor(long coveredChunks, long embeddedVectors) {
        if (embeddedVectors <= 0) {
            return coveredChunks <= 0 ? 1.0 : (double) coveredChunks;
        }
        return Math.round((double) coveredChunks / embeddedVectors * 1000.0) / 1000.0;
    }

    static double coverageRatio(long coveredChunks, long chunks) {
        if (chunks <= 0) {
            return coveredChunks <= 0 ? 1.0 : 0.0;
        }
        double ratio = Math.min(1.0, Math.max(0.0, (double) coveredChunks / chunks));
        return Math.round(ratio * 10_000.0) / 10_000.0;
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private static String detailOr(OnnxSelfTestState.Result result) {
        return result.detail().isBlank() ? result.status() : result.detail();
    }

    private record CacheEntry(Instant expiresAt, RuntimeStatus status) {
    }
}
