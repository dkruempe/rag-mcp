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
}
