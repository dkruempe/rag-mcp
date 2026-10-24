package org.example.kb.ops;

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
    void normalizesMissingTags() {
        metrics.ingest(null, 1_000_000L);

        assertThat(registry.get(KbMetrics.INGEST_DURATION).tag("outcome", "unknown")
                .timer().count()).isEqualTo(1);
    }
}
