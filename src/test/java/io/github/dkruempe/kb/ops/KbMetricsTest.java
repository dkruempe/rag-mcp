package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.junit.jupiter.api.Test;

class KbMetricsTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final KbMetrics metrics = new KbMetrics(registry);

    @Test
    void recordsSearchLatencyAndHits() {
        metrics.search("hybrid", "ok", 2_000_000L, 3);

        Timer timer = registry.get(KbMetrics.SEARCH_LATENCY)
                .tags("mode", "hybrid", "outcome", "ok")
                .timer();
        assertThat(timer.count()).isEqualTo(1);
        assertThat(timer.totalTime(TimeUnit.MILLISECONDS)).isCloseTo(2.0, within(0.001));
        assertThat(registry.get(KbMetrics.SEARCH_HITS).tag("mode", "hybrid").counter().count())
                .isEqualTo(3.0);
    }

    @Test
    void doesNotCountZeroHits() {
        metrics.search("keyword", "error", 1_000_000L, 0);

        assertThat(registry.find(KbMetrics.SEARCH_HITS).counter()).isNull();
        assertThat(registry.get(KbMetrics.SEARCH_LATENCY)
                .tags("mode", "keyword", "outcome", "error")
                .timer().count()).isEqualTo(1);
    }

    @Test
    void recordsIngestDurationWithOutcome() {
        metrics.ingest("completed", 5_000_000L);

        assertThat(registry.get(KbMetrics.INGEST_DURATION).tag("outcome", "completed")
                .timer().totalTime(TimeUnit.MILLISECONDS)).isCloseTo(5.0, within(0.001));
    }

    @Test
    void recordsIndexCatchUpAndChunkCounter() {
        metrics.indexCatchUp("ok", 1_500_000L, 7);

        assertThat(registry.get(KbMetrics.INDEX_CATCHUP_DURATION).tag("outcome", "ok")
                .timer().totalTime(TimeUnit.MILLISECONDS)).isCloseTo(1.5, within(0.001));
        assertThat(registry.get(KbMetrics.INDEX_CATCHUP_CHUNKS).counter().count()).isEqualTo(7.0);
    }

    @Test
    void recordsStageAndCacheMetrics() {
        metrics.searchStage("embedding", "hybrid", "deep", 2_000_000L);
        metrics.searchCache("hit");

        assertThat(registry.get(KbMetrics.SEARCH_STAGE)
                .tags("stage", "embedding", "mode", "hybrid", "requested_mode", "deep")
                .timer().count()).isEqualTo(1);
        assertThat(registry.get(KbMetrics.SEARCH_CACHE).tag("event", "hit")
                .counter().count()).isEqualTo(1.0);
    }

    @Test
    void keepsBoundedToolHttpAndStatsRefreshWindows() {
        metrics.mcpTool("kb_search", "ok", 30_000_000L);
        metrics.mcpTool("kb_search", "ok", 50_000_000L);
        metrics.mcpHttp("POST", 200, "reused", "http", 70_000_000L);
        metrics.mcpHttp("GET", 200, "reused", "http", 900_000_000L);
        metrics.statsRefresh("kb_search", 4_000_000L);

        assertThat(metrics.mcpSearchToolLatency().count()).isEqualTo(2);
        assertThat(metrics.mcpSearchToolLatency().p50Ms()).isEqualTo(30);
        assertThat(metrics.mcpSearchToolLatency().p95Ms()).isEqualTo(50);
        // GET streams never enter the POST request window.
        assertThat(metrics.mcpHttpLatency().count()).isEqualTo(1);
        assertThat(metrics.mcpHttpLatency().p95Ms()).isEqualTo(70);
        assertThat(metrics.statsRefreshSearchLatency().p50Ms()).isEqualTo(4);
    }

    @Test
    void emptyLatencyRingReturnsNullNotZero() {
        LatencyRing ring = new LatencyRing(4);
        assertThat(ring.snapshot().count()).isZero();
        assertThat(ring.snapshot().p50Ms()).isNull();
        assertThat(ring.snapshot().p95Ms()).isNull();
    }

    @Test
    void normalizesMissingTags() {
        metrics.ingest(null, 1_000_000L);

        assertThat(registry.get(KbMetrics.INGEST_DURATION).tag("outcome", "unknown")
                .timer().count()).isEqualTo(1);
    }
}
