package io.github.dkruempe.kb.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.metrics.MetricSnapshotService;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import io.github.dkruempe.kb.search.StatsService.OnlineMetrics;
import io.github.dkruempe.kb.store.MetricSnapshot;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import tools.jackson.databind.json.JsonMapper;

/**
 * Snapshot for the two read-only overview pages. A status/dashboard request
 * used to compute the same Derby counts twice (once in
 * {@link RuntimeStatusService} and once in {@link StatsService}) and repeated
 * every page load.
 *
 * <p>The in-memory snapshot is the fast path. After its TTL it prefers the
 * newest persisted {@code kb}/{@code instance} run from
 * {@code metric_snapshot}; only when that is missing, unreadable or older than
 * the refresh window does it recompute live and write a new run. A persisted
 * run older than the stale window is marked {@code stale} but remains usable
 * until the refresh window is exceeded.</p>
 *
 * <p>Health and CLI callers keep their direct, uncached services. Only the GUI
 * accepts a slightly stale snapshot; the rendered page still shows the
 * {@code checked_at} value from the runtime status.</p>
 */
@Service
public class StatusSnapshotService {

    private static final Logger log = LoggerFactory.getLogger(StatusSnapshotService.class);

    /** Short enough that a page refresh still reflects a running ingest soon. */
    static final long DEFAULT_TTL_MILLIS = 10_000L;

    /** A persisted run older than this is recomputed live instead of served. */
    static final long DEFAULT_MAX_PERSISTED_AGE_MILLIS = 120_000L;

    /** A persisted run older than this is flagged as stale on the page. */
    static final long DEFAULT_STALE_AFTER_MILLIS = 30_000L;

    static final String METRIC_STATUS = "status";
    static final String METRIC_STATS_ERROR = "stats_error";
    /** Stable hint; exception text stays in the log, never in a page or a stored row. */
    static final String STATS_ERROR_HINT = "see KB_HOME/logs/kb.log for details";
    static final String METRIC_DOCUMENTS = "documents";
    static final String METRIC_CHUNKS = "chunks";
    static final String METRIC_INDEXED_CHUNKS = "indexed_chunks";
    static final String METRIC_DERBY_REV = "derby_rev";
    static final String METRIC_LUCENE_GEN = "lucene_gen";
    static final String METRIC_INDEXED_AT = "indexed_at";
    static final String METRIC_RETRIEVED_AT = "retrieved_at";
    static final String METRIC_QUERY_COUNT = "query_count";
    static final String METRIC_EMBEDDED_VECTORS = "embedded_vectors";
    static final String METRIC_EMBEDDING_MODEL = "embedding_model";
    static final String METRIC_EMBEDDING_AVAILABLE = "embedding_available";
    static final String METRIC_FAILED_DOCUMENTS = "failed_documents";
    static final String METRIC_UNRESOLVED_SKIPPED_ITEMS = "unresolved_skipped_items";
    static final String METRIC_COVERED_CHUNKS = "covered_chunks";
    static final String METRIC_EMBEDDING_COVERAGE_RATIO = "embedding_coverage_ratio";
    static final String METRIC_SOURCES = "sources";
    static final String METRIC_ONLINE_METRICS = "online_metrics";

    private final RuntimeStatusService runtimeStatus;
    private final StatsService stats;
    private final MetricSnapshotService metricSnapshots;
    private final long ttlMillis;
    private final long maxPersistedAgeMillis;
    private final long staleAfterMillis;
    private final ObjectMapper mapper = JsonMapper.builder().findAndAddModules().build();

    private volatile Snapshot cached;

    @Autowired
    public StatusSnapshotService(RuntimeStatusService runtimeStatus, StatsService stats,
            MetricSnapshotService metricSnapshots) {
        this(runtimeStatus, stats, DEFAULT_TTL_MILLIS, metricSnapshots,
                DEFAULT_MAX_PERSISTED_AGE_MILLIS, DEFAULT_STALE_AFTER_MILLIS);
    }

    /** Constructor for callers that do not persist snapshots. */
    public StatusSnapshotService(RuntimeStatusService runtimeStatus, StatsService stats) {
        this(runtimeStatus, stats, DEFAULT_TTL_MILLIS, null,
                DEFAULT_MAX_PERSISTED_AGE_MILLIS, DEFAULT_STALE_AFTER_MILLIS);
    }

    StatusSnapshotService(RuntimeStatusService runtimeStatus, StatsService stats, long ttlMillis) {
        this(runtimeStatus, stats, ttlMillis, null,
                DEFAULT_MAX_PERSISTED_AGE_MILLIS, DEFAULT_STALE_AFTER_MILLIS);
    }

    StatusSnapshotService(RuntimeStatusService runtimeStatus, StatsService stats, long ttlMillis,
            MetricSnapshotService metricSnapshots, long maxPersistedAgeMillis,
            long staleAfterMillis) {
        this.runtimeStatus = runtimeStatus;
        this.stats = stats;
        this.metricSnapshots = metricSnapshots;
        this.ttlMillis = Math.max(0, ttlMillis);
        this.maxPersistedAgeMillis = Math.max(0, maxPersistedAgeMillis);
        this.staleAfterMillis = Math.max(0, staleAfterMillis);
    }

    /** Returns a cached or persisted snapshot, or recomputes one when needed. */
    public Snapshot snapshot() {
        Snapshot current = cached;
        long now = System.currentTimeMillis();
        if (fresh(current, now)) {
            return current;
        }
        synchronized (this) {
            current = cached;
            now = System.currentTimeMillis();
            if (fresh(current, now)) {
                return current;
            }
            Snapshot loaded = knownPersistedSnapshot();
            if (loaded == null) {
                loaded = loadLiveAndPersist();
            }
            cached = loaded;
            return loaded;
        }
    }

    private boolean fresh(Snapshot snapshot, long now) {
        return snapshot != null && now - snapshot.createdAtMillis() < ttlMillis;
    }

    private Snapshot knownPersistedSnapshot() {
        if (metricSnapshots == null) {
            return null;
        }
        try {
            List<MetricSnapshot> rows = metricSnapshots.latest(
                    MetricSnapshotService.SOURCE_KB, MetricSnapshotService.SCOPE_INSTANCE);
            if (rows.isEmpty()) {
                return null;
            }
            Snapshot decoded = decode(rows);
            if (decoded == null) {
                return null;
            }
            long age = System.currentTimeMillis() - decoded.capturedAt().toEpochMilli();
            if (age > maxPersistedAgeMillis) {
                return null;
            }
            // A persisted row may carry error text from an older build; never
            // pass it through to the read-only pages.
            String statsError = decoded.statsError() == null ? null : STATS_ERROR_HINT;
            return new Snapshot(decoded.status(), decoded.stats(), statsError,
                    System.currentTimeMillis(), decoded.capturedAt(),
                    age > staleAfterMillis, true);
        } catch (RuntimeException e) {
            log.warn("Reading persisted status snapshot failed: {}", message(e));
            return null;
        }
    }

    private Snapshot loadLiveAndPersist() {
        long now = System.currentTimeMillis();
        RuntimeStatus status = safeStatus();
        KbStats snapshot = null;
        String statsError = null;
        try {
            snapshot = stats.stats(status);
        } catch (RuntimeException e) {
            // The status page is public; details belong in the log, not the HTML.
            log.warn("Reading statistics for the status page failed", e);
            statsError = STATS_ERROR_HINT;
        }
        Instant capturedAt = Instant.ofEpochMilli(now);
        Snapshot live = new Snapshot(status, snapshot, statsError, now, capturedAt, false, false);
        if (persist(live)) {
            return new Snapshot(status, snapshot, statsError, now, capturedAt, false, true);
        }
        return live;
    }

    private boolean persist(Snapshot snapshot) {
        if (metricSnapshots == null) {
            return false;
        }
        try {
            metricSnapshots.write(encode(snapshot));
            return true;
        } catch (RuntimeException e) {
            log.warn("Writing persisted status snapshot failed: {}", message(e));
            return false;
        }
    }

    private RuntimeStatus safeStatus() {
        try {
            return runtimeStatus.status(false);
        } catch (RuntimeException e) {
            log.warn("Reading the runtime status failed", e);
            return new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Status check failed. See KB_HOME/logs/kb.log for details."),
                    "Inspect KB_HOME/logs/kb.log and the Derby log, then retry.",
                    Map.of());
        }
    }

    private List<MetricSnapshot> encode(Snapshot snapshot) {
        Instant capturedAt = snapshot.capturedAt();
        List<MetricSnapshot> rows = new ArrayList<>();
        RuntimeStatus status = snapshot.status();
        Map<String, Object> statusAttributes = new LinkedHashMap<>();
        statusAttributes.put("reasons", status.reasons());
        statusAttributes.put("next_step", status.nextStep());
        statusAttributes.put("details", status.details());
        rows.add(row(capturedAt, METRIC_STATUS, null, status.status().name(), null,
                json(statusAttributes)));
        if (snapshot.statsError() != null) {
            rows.add(row(capturedAt, METRIC_STATS_ERROR, null, snapshot.statsError(), null, null));
        }
        KbStats kb = snapshot.stats();
        if (kb == null) {
            return rows;
        }
        addNumber(rows, capturedAt, METRIC_DOCUMENTS, kb.documents(), "count");
        addNumber(rows, capturedAt, METRIC_CHUNKS, kb.chunks(), "count");
        addNumber(rows, capturedAt, METRIC_INDEXED_CHUNKS, kb.indexedChunks(), "count");
        addNumber(rows, capturedAt, METRIC_DERBY_REV, kb.derbyRev(), "revision");
        addNumber(rows, capturedAt, METRIC_LUCENE_GEN, kb.luceneGen(), "generation");
        addText(rows, capturedAt, METRIC_INDEXED_AT, kb.indexedAt());
        addText(rows, capturedAt, METRIC_RETRIEVED_AT, kb.retrievedAt());
        addNumber(rows, capturedAt, METRIC_QUERY_COUNT, kb.queryCount(), "count");
        addNumber(rows, capturedAt, METRIC_EMBEDDED_VECTORS, kb.embeddedVectors(), "count");
        addText(rows, capturedAt, METRIC_EMBEDDING_MODEL, kb.embeddingModel());
        addNumber(rows, capturedAt, METRIC_EMBEDDING_AVAILABLE,
                kb.embeddingAvailable() ? 1.0 : 0.0, "boolean");
        addNumber(rows, capturedAt, METRIC_FAILED_DOCUMENTS, kb.failedDocuments(), "count");
        addNumber(rows, capturedAt, METRIC_UNRESOLVED_SKIPPED_ITEMS,
                kb.unresolvedSkippedItems(), "count");
        addNumber(rows, capturedAt, METRIC_COVERED_CHUNKS, kb.coveredChunks(), "count");
        addNumber(rows, capturedAt, METRIC_EMBEDDING_COVERAGE_RATIO,
                kb.embeddingCoverageRatio(), "ratio");
        rows.add(row(capturedAt, METRIC_SOURCES, null, null, null, json(kb.sources())));
        rows.add(row(capturedAt, METRIC_ONLINE_METRICS, null, null, null,
                json(kb.onlineMetrics())));
        return rows;
    }

    private Snapshot decode(List<MetricSnapshot> rows) {
        Map<String, MetricSnapshot> byMetric = new LinkedHashMap<>();
        for (MetricSnapshot row : rows) {
            if (row.metric() != null) {
                byMetric.putIfAbsent(row.metric(), row);
            }
        }
        MetricSnapshot statusRow = byMetric.get(METRIC_STATUS);
        if (statusRow == null || statusRow.textValue() == null) {
            return null;
        }
        Map<String, Object> attributes = readMap(statusRow.attributes());
        RuntimeStatus status = new RuntimeStatus(
                RuntimeStatus.Status.valueOf(statusRow.textValue()),
                stringList(attributes.get("reasons")),
                string(attributes.get("next_step")),
                objectMap(attributes.get("details")));
        return new Snapshot(status, decodeStats(byMetric),
                text(byMetric.get(METRIC_STATS_ERROR)), System.currentTimeMillis(),
                statusRow.capturedAt(), false, true);
    }

    private KbStats decodeStats(Map<String, MetricSnapshot> byMetric) {
        if (byMetric.get(METRIC_DOCUMENTS) == null) {
            return null;
        }
        List<SourceSummary> sources = readList(attributes(byMetric.get(METRIC_SOURCES)),
                new TypeReference<List<SourceSummary>>() {
                });
        OnlineMetrics online = readObject(attributes(byMetric.get(METRIC_ONLINE_METRICS)),
                OnlineMetrics.class);
        return new KbStats(
                number(byMetric, METRIC_DOCUMENTS, 0L),
                number(byMetric, METRIC_CHUNKS, 0L),
                number(byMetric, METRIC_INDEXED_CHUNKS, -1L),
                number(byMetric, METRIC_DERBY_REV, 0L),
                number(byMetric, METRIC_LUCENE_GEN, 0L),
                instant(text(byMetric.get(METRIC_INDEXED_AT))),
                instant(text(byMetric.get(METRIC_RETRIEVED_AT))),
                number(byMetric, METRIC_QUERY_COUNT, 0L),
                number(byMetric, METRIC_EMBEDDED_VECTORS, 0L),
                text(byMetric.get(METRIC_EMBEDDING_MODEL)),
                booleanValue(byMetric.get(METRIC_EMBEDDING_AVAILABLE)),
                sources == null ? List.of() : sources,
                number(byMetric, METRIC_FAILED_DOCUMENTS, 0L),
                number(byMetric, METRIC_UNRESOLVED_SKIPPED_ITEMS, 0L),
                number(byMetric, METRIC_COVERED_CHUNKS, 0L),
                decimal(byMetric, METRIC_EMBEDDING_COVERAGE_RATIO, 0.0),
                online == null ? OnlineMetrics.empty() : online);
    }

    private MetricSnapshot row(Instant capturedAt, String metric, Double value, String textValue,
            String unit, String attributes) {
        return new MetricSnapshot(capturedAt, MetricSnapshotService.SCOPE_INSTANCE,
                MetricSnapshotService.SOURCE_KB, metric, value, textValue, unit, attributes);
    }

    private static void addNumber(List<MetricSnapshot> rows, Instant capturedAt, String metric,
            double value, String unit) {
        rows.add(new MetricSnapshot(capturedAt, MetricSnapshotService.SCOPE_INSTANCE,
                MetricSnapshotService.SOURCE_KB, metric, value, null, unit, null));
    }

    private static void addText(List<MetricSnapshot> rows, Instant capturedAt, String metric,
            String value) {
        if (value == null) {
            return;
        }
        rows.add(new MetricSnapshot(capturedAt, MetricSnapshotService.SCOPE_INSTANCE,
                MetricSnapshotService.SOURCE_KB, metric, null, value, null, null));
    }

    private static void addText(List<MetricSnapshot> rows, Instant capturedAt, String metric,
            Instant value) {
        if (value != null) {
            addText(rows, capturedAt, metric, value.toString());
        }
    }

    private String json(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot encode snapshot attributes: " + message(e), e);
        }
    }

    private Map<String, Object> readMap(String json) {
        if (json == null || json.isBlank()) {
            return Map.of();
        }
        try {
            Map<String, Object> value = mapper.readValue(json,
                    new TypeReference<Map<String, Object>>() {
                    });
            return value == null ? Map.of() : value;
        } catch (Exception e) {
            log.debug("Ignoring unreadable snapshot attributes: {}", message(e));
            return Map.of();
        }
    }

    private <T> List<T> readList(String json, TypeReference<List<T>> type) {
        if (json == null || json.isBlank()) {
            return List.of();
        }
        try {
            List<T> value = mapper.readValue(json, type);
            return value == null ? List.of() : value;
        } catch (Exception e) {
            log.debug("Ignoring unreadable snapshot list attributes: {}", message(e));
            return List.of();
        }
    }

    private <T> T readObject(String json, Class<T> type) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return mapper.readValue(json, type);
        } catch (Exception e) {
            log.debug("Ignoring unreadable snapshot object attributes: {}", message(e));
            return null;
        }
    }

    private static String attributes(MetricSnapshot row) {
        return row == null ? null : row.attributes();
    }

    private static String text(MetricSnapshot row) {
        return row == null ? null : row.textValue();
    }

    private static long number(Map<String, MetricSnapshot> byMetric, String metric, long fallback) {
        MetricSnapshot row = byMetric.get(metric);
        return row == null || row.value() == null ? fallback : Math.round(row.value());
    }

    private static double decimal(Map<String, MetricSnapshot> byMetric, String metric,
            double fallback) {
        MetricSnapshot row = byMetric.get(metric);
        return row == null || row.value() == null ? fallback : row.value();
    }

    private static boolean booleanValue(MetricSnapshot row) {
        if (row == null) {
            return false;
        }
        if (row.value() != null) {
            return row.value() != 0.0;
        }
        return "true".equalsIgnoreCase(row.textValue()) || "1".equals(row.textValue());
    }

    private static Instant instant(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (RuntimeException e) {
            return null;
        }
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>(list.size());
        for (Object entry : list) {
            if (entry != null) {
                result.add(String.valueOf(entry));
            }
        }
        return List.copyOf(result);
    }

    private static Map<String, Object> objectMap(Object value) {
        if (!(value instanceof Map<?, ?> map)) {
            return Map.of();
        }
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                result.put(String.valueOf(entry.getKey()), entry.getValue());
            }
        }
        return Map.copyOf(result);
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    /**
     * A status/stats pair rendered by both overview pages.
     *
     * @param capturedAt when the values were measured (persisted timestamp or
     *                   live computation time)
     * @param stale      true when the values came from a persisted run older
     *                   than the stale window
     * @param persisted  true when the values came from, or were written to,
     *                   {@code metric_snapshot}
     */
    public record Snapshot(RuntimeStatus status, KbStats stats, String statsError,
            long createdAtMillis, Instant capturedAt, boolean stale, boolean persisted) {

        public Snapshot(RuntimeStatus status, KbStats stats, String statsError,
                long createdAtMillis) {
            this(status, stats, statsError, createdAtMillis,
                    Instant.ofEpochMilli(createdAtMillis), false, false);
        }
    }
}
