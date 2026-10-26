package org.example.kb.admin;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceSummary;
import org.example.kb.search.StatsService.KbStats;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class AdminPageRendererTest {

    @Test
    void overviewContainsJobFormSourcesAndCsrf() {
        AdminJob job = new AdminJob("job-1", AdminJobType.PREFLIGHT, AdminJobStatus.COMPLETED,
                "{\"limit\":\"1\"}", "0 ok", "admin", Instant.now(), Instant.now(),
                Instant.now(), null, 1, 1, "documents", 0.5, 1L, null);
        SourceSummary source = new SourceSummary(1, SourceKind.PDF_DIR, "ibm-db2",
                "/data/ibm/db2", "IBM_COPYRIGHT", true, Instant.now(), 9);
        KbStats stats = new KbStats(9, 100, 100, 1, 1, Instant.now(), Instant.now(),
                1, 100, "e5", true, List.of(source));

        String html = AdminPageRenderer.overview(
                new RuntimeStatus(RuntimeStatus.Status.READY, List.of(), "ok", Map.of()),
                stats, List.of(job), List.of(source), "admin", "csrf-token");

        assertThat(html).contains("Operations");
        assertThat(html).contains("action=\"/admin/jobs\"");
        assertThat(html).contains("name=\"_csrf\" value=\"csrf-token\"");
        assertThat(html).contains("ibm-db2");
        assertThat(html).contains("PREFLIGHT");
        assertThat(html).contains("href=\"/admin/sources\"");
    }

    @Test
    void sourceFormEscapesUserValues() {
        String html = AdminSourcePageRenderer.form(null, "admin", "csrf", null);

        assertThat(html).contains("action=\"/admin/sources\"");
        assertThat(html).contains("COMPANY_INTERNAL");
        assertThat(html).contains("name=\"_csrf\" value=\"csrf\"");
        assertThat(html).doesNotContain("<script>");
    }
}
