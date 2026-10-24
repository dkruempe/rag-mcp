package org.example.kb.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.search.StatsService.KbStats;
import org.junit.jupiter.api.Test;

class StatusPageRendererTest {

    @Test
    void rendersStatusReasonsNextStepCountsAndDetails() {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.DEGRADED,
                List.of("Chunk counts differ: Derby=34, Lucene=30"),
                "Run --kb.mode=rebuild-index to catch up the Lucene index.",
                Map.of("derby", "up", "lucene_segments", 2, "checked_at", "2026-10-24T10:00:00Z",
                        "failed_documents", 2L, "unresolved_skipped_items", 3L));
        KbStats stats = new KbStats(12, 34, 30, 8, 7, Instant.parse("2026-10-24T09:59:00Z"),
                Instant.parse("2026-10-24T10:00:00Z"), 41, 30, "multilingual-e5-small", true,
                List.of());

        String html = StatusPageRenderer.render(status, stats, null);

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains("<title>kb status</title>");
        assertThat(html).contains("DEGRADED");
        assertThat(html).contains("Chunk counts differ: Derby=34, Lucene=30");
        assertThat(html).contains("Run --kb.mode=rebuild-index");
        assertThat(html).contains("<dt>Documents</dt><dd>12</dd>");
        assertThat(html).contains("<dt>Chunks (Derby)</dt><dd>34</dd>");
        assertThat(html).contains("<dt>Chunks (Lucene)</dt><dd>30</dd>");
        assertThat(html).contains("<dt>Sources</dt><dd>0</dd>");
        assertThat(html).contains("available (multilingual-e5-small)");
        assertThat(html).contains("lucene_segments");
        assertThat(html).contains("<th>failed_documents</th><td>2</td>");
        assertThat(html).contains("<th>unresolved_skipped_items</th><td>3</td>");
        assertThat(html).doesNotContain("<script");
    }

    @Test
    void escapesEveryDynamicValue() {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.DOWN,
                List.of("<script>alert('reason')</script>"),
                "<img src=x onerror=alert('next')>",
                Map.of("<key>", "<value>"));
        String statsError = "<b>stats failed</b>";

        String html = StatusPageRenderer.render(status, null, statsError);

        assertThat(html).contains("DOWN");
        assertThat(html).contains("&lt;script&gt;alert(&#39;reason&#39;)&lt;/script&gt;");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).contains("&lt;img src=x onerror=alert(&#39;next&#39;)&gt;");
        assertThat(html).doesNotContain("<img src=x");
        assertThat(html).contains("&lt;key&gt;");
        assertThat(html).contains("&lt;value&gt;");
        assertThat(html).contains("Stats unavailable: &lt;b&gt;stats failed&lt;/b&gt;");
    }

    @Test
    void rendersReadyWithoutReasons() {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.READY, List.of(),
                "No action required; Derby and Lucene are consistent.", Map.of("derby", "up"));

        String html = StatusPageRenderer.render(status, null, "boom");

        assertThat(html).contains("READY");
        assertThat(html).contains("Reasons</h2>\n<p>None.</p>");
        assertThat(html).contains("No action required");
    }
}
