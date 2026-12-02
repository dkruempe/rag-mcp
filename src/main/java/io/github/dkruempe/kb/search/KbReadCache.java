package io.github.dkruempe.kb.search;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import jakarta.annotation.PreDestroy;

/**
 * Read-through cache for the two expensive MCP status tools.
 *
 * <p>{@code kb_stats} and {@code kb_health} used to compute their whole view on
 * every call: multiple Derby counts, a 20 000-row query-log scan and a
 * 200-sample ANN recall probe. The first call now computes and stores the
 * view; later calls read the cache. A changed index generation/watermark or an
 * expired TTL marks the entry stale and starts one background refresh, so the
 * caller gets the old value immediately instead of waiting.</p>
 *
 * <p>The MCP tools have no refresh parameter by design. CLI {@code doctor}/
 * {@code status} keep using the direct services and are not affected.</p>
 */
@Service
public class KbReadCache {

    private static final Logger log = LoggerFactory.getLogger(KbReadCache.class);

    private final StatsService stats;
    private final RuntimeStatusService runtimeStatus;
    private final IndexStateRepository indexState;
    private final DocumentRepository documents;
    private final KbProperties properties;
    private final Clock clock;
    private final ExecutorService refresher;
    private final AtomicReference<CachedStats> statsCache = new AtomicReference<>();
    private final AtomicReference<CachedHealth> healthCache = new AtomicReference<>();
    private final AtomicBoolean statsRefreshing = new AtomicBoolean();
    private final AtomicBoolean healthRefreshing = new AtomicBoolean();

    @Autowired
    public KbReadCache(StatsService stats, RuntimeStatusService runtimeStatus,
            IndexStateRepository indexState, DocumentRepository documents, KbProperties properties) {
        this(stats, runtimeStatus, indexState, documents, properties, Clock.systemUTC(),
                Executors.newSingleThreadExecutor(runnable -> {
                    Thread thread = new Thread(runnable, "kb-read-cache");
                    thread.setDaemon(true);
                    return thread;
                }));
    }

    KbReadCache(StatsService stats, RuntimeStatusService runtimeStatus,
            IndexStateRepository indexState, DocumentRepository documents, KbProperties properties,
            Clock clock, ExecutorService refresher) {
        this.stats = stats;
        this.runtimeStatus = runtimeStatus;
        this.indexState = indexState;
        this.documents = documents;
        this.properties = properties;
        this.clock = clock;
        this.refresher = refresher;
    }

    /** Stats + the extra aggregates the MCP stats tool renders. */
    public CachedStats stats() {
        IndexState key = key();
        CachedStats current = statsCache.get();
        if (current == null) {
            return refreshStatsSync(key);
        }
        if (stale(current, key)) {
            refreshStatsAsync();
            return current.asStale();
        }
        return current;
    }

    /** Runtime status including the ANN probe, cached until key/TTL changes. */
    public CachedHealth health() {
        IndexState key = key();
        CachedHealth current = healthCache.get();
        if (current == null) {
            return refreshHealthSync(key);
        }
        if (stale(current, key)) {
            refreshHealthAsync();
            return current.asStale();
        }
        return current;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmUp() {
        String mode = properties.getMode();
        if (!"serve".equalsIgnoreCase(mode) && !"stdio".equalsIgnoreCase(mode)) {
            return;
        }
        refreshStatsAsync();
        refreshHealthAsync();
    }

    @PreDestroy
    public void close() {
        refresher.shutdownNow();
    }

    private CachedStats refreshStatsSync(IndexState key) {
        synchronized (statsCache) {
            CachedStats current = statsCache.get();
            if (current != null && !stale(current, key)) {
                return current;
            }
            CachedStats refreshed = computeStats(key);
            statsCache.set(refreshed);
            return refreshed;
        }
    }

    private CachedHealth refreshHealthSync(IndexState key) {
        synchronized (healthCache) {
            CachedHealth current = healthCache.get();
            if (current != null && !stale(current, key)) {
                return current;
            }
            CachedHealth refreshed = computeHealth(key);
            healthCache.set(refreshed);
            return refreshed;
        }
    }

    private void refreshStatsAsync() {
        if (!statsRefreshing.compareAndSet(false, true)) {
            return;
        }
        refresher.submit(() -> {
            try {
                statsCache.set(computeStats(key()));
            } catch (RuntimeException e) {
                log.warn("Background stats refresh failed; keeping previous cache: {}",
                        e.getMessage());
                statsCache.updateAndGet(current -> current == null ? null : current.asStale());
            } finally {
                statsRefreshing.set(false);
            }
        });
    }

    private void refreshHealthAsync() {
        if (!healthRefreshing.compareAndSet(false, true)) {
            return;
        }
        refresher.submit(() -> {
            try {
                healthCache.set(computeHealth(key()));
            } catch (RuntimeException e) {
                log.warn("Background health refresh failed; keeping previous cache: {}",
                        e.getMessage());
                healthCache.updateAndGet(current -> current == null ? null : current.asStale());
            } finally {
                healthRefreshing.set(false);
            }
        });
    }

    private CachedStats computeStats(IndexState key) {
        StatsService.KbStats statsView = stats.stats();
        QueryLogRepository.AnswerabilityFillRate fillRate = stats.answerabilityFillRate();
        Map<Long, Long> chunksBySource = documents.countChunksBySource();
        Map<ChunkKind, Long> chunksByKind = stats.chunkKinds();
        return new CachedStats(statsView, fillRate, chunksBySource, chunksByKind,
                stats.corpusFingerprint(), clock.instant(), false, key.derbyRev(),
                key.luceneGen(), key.chunkCount());
    }

    private CachedHealth computeHealth(IndexState key) {
        RuntimeStatus status = runtimeStatus.status();
        Object fingerprint = status.details() == null
                ? null
                : status.details().get("corpus_fingerprint");
        String corpusFingerprint = fingerprint == null
                ? stats.corpusFingerprint()
                : String.valueOf(fingerprint);
        return new CachedHealth(status, corpusFingerprint, clock.instant(), false,
                key.derbyRev(), key.luceneGen(), key.chunkCount());
    }

    private IndexState key() {
        IndexState state = indexState.load();
        return state == null ? IndexState.empty() : state;
    }

    private boolean stale(CachedStats cached, IndexState key) {
        return cached.stale() || keyChanged(cached.derbyRev(), cached.luceneGen(),
                cached.chunkCount(), key)
                || expired(cached.capturedAt(), properties.getCache().getStatsTtlSeconds());
    }

    private boolean stale(CachedHealth cached, IndexState key) {
        return cached.stale() || keyChanged(cached.derbyRev(), cached.luceneGen(),
                cached.chunkCount(), key)
                || expired(cached.capturedAt(), properties.getCache().getHealthTtlSeconds());
    }

    private static boolean keyChanged(long derbyRev, long luceneGen, long chunkCount,
            IndexState key) {
        return derbyRev != key.derbyRev() || luceneGen != key.luceneGen()
                || chunkCount != key.chunkCount();
    }

    private boolean expired(Instant capturedAt, int ttlSeconds) {
        if (ttlSeconds <= 0) {
            return false;
        }
        return !capturedAt.plusSeconds(ttlSeconds).isAfter(clock.instant());
    }

    public record CachedStats(StatsService.KbStats stats,
            QueryLogRepository.AnswerabilityFillRate fillRate,
            Map<Long, Long> chunksBySource,
            Map<ChunkKind, Long> chunksByKind,
            String corpusFingerprint,
            Instant capturedAt,
            boolean stale,
            long derbyRev,
            long luceneGen,
            long chunkCount) {

        public CachedStats {
            chunksBySource = chunksBySource == null ? Map.of() : Map.copyOf(chunksBySource);
            chunksByKind = chunksByKind == null ? Map.of() : Map.copyOf(chunksByKind);
        }

        CachedStats asStale() {
            return stale ? this : new CachedStats(stats, fillRate, chunksBySource, chunksByKind,
                    corpusFingerprint, capturedAt, true, derbyRev, luceneGen, chunkCount);
        }
    }

    public record CachedHealth(RuntimeStatus status, String corpusFingerprint,
            Instant capturedAt, boolean stale, long derbyRev, long luceneGen, long chunkCount) {
        CachedHealth asStale() {
            return stale ? this : new CachedHealth(status, corpusFingerprint, capturedAt, true,
                    derbyRev, luceneGen, chunkCount);
        }
    }
}
