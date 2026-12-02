package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.search.StatsService.KbStats;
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
        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/assets/app.css\">");
        assertThat(html).contains("<script defer src=\"/assets/app.js\"></script>");
        assertThat(html).doesNotContain("<style>");
        assertThat(html).contains("<header class=\"site-header\">");
        assertThat(html).contains(
                "<a class=\"nav-link is-active\" href=\"/status\" aria-current=\"page\">Status</a>");
        assertThat(html).contains("<h1>Knowledge base is degraded</h1>");
        assertThat(html).contains("<div class=\"hero-status\" role=\"status\">");
        assertThat(html).contains("<span class=\"badge badge-warning\">DEGRADED</span>");
        assertThat(html).contains("Checked at <span class=\"checked-at\">2026-10-24T10:00:00Z</span>");
        assertThat(html).contains("<h2 id=\"next-step-title\">Next step</h2>");
        assertThat(html).contains("Run --kb.mode=rebuild-index");
        assertThat(html).contains("<li>Chunk counts differ: Derby=34, Lucene=30</li>");
        assertThat(html).contains(
                "<p class=\"metric-label\">Documents</p>\n<p class=\"metric-value\">12</p>");
        assertThat(html).contains("<p class=\"metric-label\">Chunks (Derby)</p>\n"
                + "<p class=\"metric-value\">34</p>\n"
                + "<p class=\"metric-hint\">derby_rev=8</p>");
        assertThat(html).contains("<p class=\"metric-label\">Indexed chunks (Lucene)</p>\n"
                + "<p class=\"metric-value\">30</p>");
        assertThat(html).contains("<p class=\"metric-label\">Sources</p>\n"
                + "<p class=\"metric-value\">0</p>");
        assertThat(html).contains("<p class=\"metric-label\">Embeddings</p>\n"
                + "<p class=\"metric-value\">Available</p>");
        assertThat(html).contains("Model multilingual-e5-small");
        assertThat(html).contains("<dt>lucene_segments</dt><dd>2</dd>");
        assertThat(html).contains("<dt>failed_documents</dt><dd>2</dd>");
        assertThat(html).contains("<dt>unresolved_skipped_items</dt><dd>3</dd>");
        assertThat(html).contains("kb &middot; local knowledge base");
        assertThat(html).contains("href=\"/dashboard\"");
        assertThat(html).contains("href=\"/search\"");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).doesNotContain("onclick=");
    }

    @Test
    void escapesEveryDynamicValue() {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.DOWN,
                List.of("<script>alert('reason')</script>"),
                "<img src=x onerror=alert('next')>",
                Map.of("<key>", "<value>"));
        String statsError = "<b>stats failed</b>";

        String html = StatusPageRenderer.render(status, null, statsError);

        assertThat(html).contains("<span class=\"badge badge-danger\">DOWN</span>");
        assertThat(html).contains("&lt;script&gt;alert(&#39;reason&#39;)&lt;/script&gt;");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).contains("&lt;img src=x onerror=alert(&#39;next&#39;)&gt;");
        assertThat(html).doesNotContain("<img src=x");
        assertThat(html).contains("<dt>&lt;key&gt;</dt><dd>&lt;value&gt;</dd>");
        assertThat(html).contains("Stats unavailable: &lt;b&gt;stats failed&lt;/b&gt;.");
        assertThat(html).contains("callout-danger");
        assertThat(html).doesNotContain("onclick=");
    }

    @Test
    void rendersReadyWithoutReasons() {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.READY, List.of(),
                "No action required; Derby and Lucene are consistent.", Map.of("derby", "up"));

        String html = StatusPageRenderer.render(status, null, "boom");

        assertThat(html).contains("<h1>Knowledge base is ready</h1>");
        assertThat(html).contains("<span class=\"badge badge-success\">READY</span>");
        assertThat(html).contains("callout-success");
        assertThat(html).contains("<p class=\"empty-state empty-state-success\">"
                + "No issues reported. Derby and Lucene agree.</p>");
        assertThat(html).contains("No action required; Derby and Lucene are consistent.");
        assertThat(html).contains("Stats unavailable: boom.");
        assertThat(html).contains("<dt>derby</dt><dd>up</dd>");
    }
}
