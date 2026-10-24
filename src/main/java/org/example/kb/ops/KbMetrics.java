package org.example.kb.ops;

import java.util.concurrent.TimeUnit;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

/**
 * Small, additive Micrometer facade for the operational metrics promised in PLAN §11.
 * Metrics are recorded after the work is done and never influence search or ingestion.
 */
@Component
public class KbMetrics {

    static final String SEARCH_LATENCY = "kb.search.latency";
    static final String SEARCH_HITS = "kb.search.hits";
    static final String INGEST_DURATION = "kb.ingest.duration";
    static final String INDEX_CATCHUP_DURATION = "kb.index.catchup.duration";
    static final String INDEX_CATCHUP_CHUNKS = "kb.index.catchup.chunks";

    private final MeterRegistry registry;

    public KbMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void search(String mode, String outcome, long nanos, int hits) {
        Timer.builder(SEARCH_LATENCY)
                .description("Search latency including embedding and Lucene")
                .tag("mode", tag(mode))
                .tag("outcome", tag(outcome))
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
        if (hits > 0) {
            Counter.builder(SEARCH_HITS)
                    .description("Total hits returned to clients")
                    .tag("mode", tag(mode))
                    .register(registry)
                    .increment(hits);
        }
    }

    public void ingest(String outcome, long nanos) {
        Timer.builder(INGEST_DURATION)
                .description("Wall-clock duration of the ingest job")
                .tag("outcome", tag(outcome))
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
    }

    public void indexCatchUp(String outcome, long nanos, int chunks) {
        Timer.builder(INDEX_CATCHUP_DURATION)
                .description("Derby to Lucene catch-up duration")
                .tag("outcome", tag(outcome))
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
        if (chunks > 0) {
            Counter.builder(INDEX_CATCHUP_CHUNKS)
                    .description("Chunks written during index catch-up")
                    .register(registry)
                    .increment(chunks);
        }
    }

    private static String tag(String value) {
        return value == null || value.isBlank() ? "unknown" : value;
    }
}
