package org.example.kb.web;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class PageChromeTest {

    @Test
    void headEscapesTitleAndLinksSharedAssets() {
        String html = PageChrome.head("kb <status>");

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains("<html lang=\"en\">");
        assertThat(html).contains("<title>kb &lt;status&gt;</title>");
        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/assets/app.css\">");
        assertThat(html).contains("<script defer src=\"/assets/app.js\"></script>");
        assertThat(html).contains("<body>");
        assertThat(html).contains("href=\"#main\"");
        assertThat(html).contains("</head>");

        assertThat(PageChrome.head(null)).contains("<title>kb</title>");
        assertThat(PageChrome.head("  ")).contains("<title>kb</title>");
    }

    @Test
    void headerMarksExactlyTheActiveNavigationItem() {
        String dashboard = PageChrome.header("dashboard");

        assertThat(dashboard).contains("<header class=\"site-header\">");
        assertThat(dashboard).contains(
                "<a class=\"nav-link is-active\" href=\"/dashboard\" aria-current=\"page\">Dashboard</a>");
        assertThat(dashboard).contains("<a class=\"nav-link\" href=\"/status\">Status</a>");
        assertThat(dashboard).contains("data-theme-toggle");
        assertThat(dashboard).contains("data-nav-toggle");
        assertThat(dashboard).contains("aria-controls=\"site-nav\"");
        assertThat(dashboard).contains("href=\"/search\"");

        String none = PageChrome.header(null);
        assertThat(none).doesNotContain("aria-current=\"page\"");
        assertThat(none).doesNotContain("nav-link is-active");
    }

    @Test
    void badgeMapsRuntimeAndJobStates() {
        assertThat(PageChrome.badge("READY"))
                .isEqualTo("<span class=\"badge badge-success\">READY</span>");
        assertThat(PageChrome.badge("COMPLETED"))
                .isEqualTo("<span class=\"badge badge-success\">COMPLETED</span>");
        assertThat(PageChrome.badge("DEGRADED"))
                .isEqualTo("<span class=\"badge badge-warning\">DEGRADED</span>");
        assertThat(PageChrome.badge("RUNNING"))
                .isEqualTo("<span class=\"badge badge-warning\">RUNNING</span>");
        assertThat(PageChrome.badge("DOWN"))
                .isEqualTo("<span class=\"badge badge-danger\">DOWN</span>");
        assertThat(PageChrome.badge("FAILED"))
                .isEqualTo("<span class=\"badge badge-danger\">FAILED</span>");
        assertThat(PageChrome.badge("ENABLED"))
                .isEqualTo("<span class=\"badge badge-success\">ENABLED</span>");
        assertThat(PageChrome.badge("SOMETHING"))
                .isEqualTo("<span class=\"badge badge-neutral\">SOMETHING</span>");
        assertThat(PageChrome.badge(null))
                .isEqualTo("<span class=\"badge badge-neutral\">UNKNOWN</span>");
        assertThat(PageChrome.badge("<script>"))
                .isEqualTo("<span class=\"badge badge-neutral\">&lt;script&gt;</span>");
    }

    @Test
    void metricCardEscapesValuesAndHandlesUnknown() {
        String card = PageChrome.metricCard("Documents <all>", "<12>", "from <derby>");

        assertThat(card).contains("<p class=\"metric-label\">Documents &lt;all&gt;</p>");
        assertThat(card).contains("<p class=\"metric-value\">&lt;12&gt;</p>");
        assertThat(card).contains("<p class=\"metric-hint\">from &lt;derby&gt;</p>");
        assertThat(card).doesNotContain("<12>");

        String unknown = PageChrome.metricCard("Index", null, null);
        assertThat(unknown).contains("<p class=\"metric-value\">"
                + "<span class=\"text-muted\">unknown</span></p>");
        assertThat(unknown).doesNotContain("metric-hint");
    }

    @Test
    void footerIsReadOnlyAndHasNoInventedVersion() {
        String footer = PageChrome.footer();

        assertThat(footer).contains("kb &middot; local knowledge base");
        assertThat(footer).contains("Read-only, server-rendered view.");
        assertThat(footer).contains("href=\"/dashboard\"");
        assertThat(footer).contains("href=\"/status\"");
        assertThat(footer).contains("href=\"/search\"");
        assertThat(footer).contains("href=\"/actuator/health\"");
        assertThat(footer).doesNotContain("0.1.0");
        assertThat(footer).doesNotContain("SNAPSHOT");
    }
}
