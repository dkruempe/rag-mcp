package io.github.dkruempe.kb.ops;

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
    static final String SEARCH_STAGE = "kb.search.stage";
    static final String SEARCH_CACHE = "kb.search.cache";
    static final String MCP_TOOL = "kb.mcp.tool";
    public static final String MCP_HTTP = "kb.mcp.http";
    public static final String MCP_HTTP_STREAM = "kb.mcp.http.stream";
    static final String STATS_REFRESH = "kb.mcp.stats.refresh";
    static final String INGEST_DURATION = "kb.ingest.duration";
    static final String INDEX_CATCHUP_DURATION = "kb.index.catchup.duration";
    static final String INDEX_CATCHUP_CHUNKS = "kb.index.catchup.chunks";

    private final MeterRegistry registry;
    private final LatencyRing mcpSearchToolRing = new LatencyRing(1024);
    private final LatencyRing mcpHttpRing = new LatencyRing(1024);
    private final LatencyRing statsRefreshSearchRing = new LatencyRing(1024);

    public KbMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public LatencyRing.Snapshot mcpSearchToolLatency() {
        return mcpSearchToolRing.snapshot();
    }

    public LatencyRing.Snapshot mcpHttpLatency() {
        return mcpHttpRing.snapshot();
    }

    public LatencyRing.Snapshot statsRefreshSearchLatency() {
        return statsRefreshSearchRing.snapshot();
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

    /** One independently timed search stage; stages are not additive. */
    public void searchStage(String stage, String mode, String requestedMode, long nanos) {
        Timer.builder(SEARCH_STAGE)
                .description("Per-stage search latency (not additive)")
                .tag("stage", tag(stage))
                .tag("mode", tag(mode))
                .tag("requested_mode", tag(requestedMode))
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
    }

    /**
     * One executed multi-query variant. Kept out of {@code SEARCH_LATENCY} so
     * the reported search latency stays one timer per caller request.
     */
    public void multiQueryVariant(String variant) {
        Counter.builder("kb.search.variants")
                .description("Executed multi-query retrieval variants")
                .tag("variant", tag(variant))
                .register(registry)
                .increment();
    }

    /** Result-cache event: hit, miss, coalesced or put. */
    public void searchCache(String event) {
        Counter.builder(SEARCH_CACHE)
                .description("Search result cache events")
                .tag("event", tag(event))
                .register(registry)
                .increment();
    }

    /** Complete MCP tool-handler latency. */
    public void mcpTool(String tool, String outcome, long nanos) {
        if ("kb_search".equals(tool)) {
            mcpSearchToolRing.add(nanos);
        }
        Timer.builder(MCP_TOOL)
                .description("MCP tool handler latency")
                .tag("tool", tag(tool))
                .tag("outcome", tag(outcome))
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
    }

    /** POST /mcp request latency; GET stream is recorded separately. */
    public void mcpHttp(String method, int status, String session, String transport, long nanos) {
        if ("POST".equalsIgnoreCase(method)) {
            mcpHttpRing.add(nanos);
        }
        Timer.builder(MCP_HTTP)
                .description("MCP HTTP request latency")
                .tag("method", tag(method))
                .tag("status", Integer.toString(status))
                .tag("session", tag(session))
                .tag("transport", tag(transport))
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
    }

    /** Long-lived GET /mcp SSE stream lifetime; never mixed into POST percentiles. */
    public void mcpHttpStream(String session, long nanos) {
        Timer.builder(MCP_HTTP_STREAM)
                .description("MCP GET stream lifetime")
                .tag("session", tag(session))
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
    }

    /** Cost of a provenance/stats refresh. */
    public void statsRefresh(String tool, long nanos) {
        if ("kb_search".equals(tool)) {
            statsRefreshSearchRing.add(nanos);
        }
        Timer.builder(STATS_REFRESH)
                .description("Provenance/stats refresh latency")
                .tag("tool", tag(tool))
                .register(registry)
                .record(nanos, TimeUnit.NANOSECONDS);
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
