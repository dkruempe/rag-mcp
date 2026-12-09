package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.search.StatsService;
import org.junit.jupiter.api.Test;

class DashboardPageRendererTest {

    @Test
    void rendersSourceBaseUriWithoutCredentialsQueryOrFragment() {
        SourceSummary source = new SourceSummary(
                3L, SourceKind.GIT_REPO, "zeta",
                "https://user:secret@git.example/repo.git?token=abc#x",
                "TEST", true, null, 2);
        StatsService.KbStats stats = new StatsService.KbStats(
                1, 1, 1, 0, 0, Instant.EPOCH, Instant.EPOCH, 0, 0, "none", false,
                List.of(source));
        RuntimeStatus status = new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "none", Map.of("derby", "ok"));

        String html = DashboardPageRenderer.render(status, stats, null, List.of(), null);

        assertThat(html)
                .contains("https://git.example/repo.git")
                .doesNotContain("secret")
                .doesNotContain("token=")
                .doesNotContain("user@");
    }

    @Test
    void degradedDashboardExplainsCauseImpactAndNextStep() {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.DEGRADED,
                List.of("Chunk counts differ: Derby=34, Lucene=30"),
                "Run --kb.mode=rebuild-index to catch up the Lucene index.",
                Map.of("lucene_segments", 2));
        StatsService.OnlineMetrics online = new StatsService.OnlineMetrics(
                41, 5, 0.12, 40, 36, 0.9, 40, 120, List.of());
        StatsService.KbStats stats = new StatsService.KbStats(
                12, 34, 30, 8, 7, Instant.EPOCH, Instant.EPOCH, 41, 30,
                "multilingual-e5-small", true, List.of(), 2, 3, 30, 0.88, online);

        String html = DashboardPageRenderer.render(status, stats, null, List.of(), null);

        assertThat(html).contains("Running with limitations");
        assertThat(html).contains("Chunk counts differ: Derby=34, Lucene=30");
        assertThat(html).contains("Search index (Lucene)");
        assertThat(html).contains("Recommended next step");
        assertThat(html).contains("Run --kb.mode=rebuild-index");
        assertThat(html).contains("Content and search quality");
        assertThat(html).contains("Failed documents");
        assertThat(html).contains("Answerable rate");
        assertThat(html).contains("90 %");
        assertThat(html).contains("120 ms");
        assertThat(html).contains("Open system diagnostics");
    }
}
