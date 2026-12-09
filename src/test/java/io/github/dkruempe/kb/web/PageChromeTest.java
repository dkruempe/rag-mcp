package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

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
    void headDeclaresIosWebAppAndPwaMetadata() {
        String html = PageChrome.head("kb");

        assertThat(html).contains(
                "<meta name=\"viewport\" content=\"width=device-width, initial-scale=1, viewport-fit=cover\">");
        assertThat(html).doesNotContain("user-scalable=no");
        assertThat(html).doesNotContain("maximum-scale");
        assertThat(html).contains(
                "<meta name=\"theme-color\" content=\"#1d4ed8\" media=\"(prefers-color-scheme: light)\">");
        assertThat(html).contains(
                "<meta name=\"theme-color\" content=\"#0b1220\" media=\"(prefers-color-scheme: dark)\">");
        assertThat(html).contains("<meta name=\"format-detection\" content=\"telephone=no\">");
        assertThat(html).contains("<meta name=\"apple-mobile-web-app-capable\" content=\"yes\">");
        assertThat(html).contains(
                "<meta name=\"apple-mobile-web-app-status-bar-style\" content=\"black-translucent\">");
        assertThat(html).contains("<meta name=\"apple-mobile-web-app-title\" content=\"kb\">");
        assertThat(html).contains("<meta name=\"mobile-web-app-capable\" content=\"yes\">");
        assertThat(html).contains(
                "<link rel=\"manifest\" href=\"/assets/manifest.webmanifest\">");
        assertThat(html).contains(
                "<link rel=\"apple-touch-icon\" sizes=\"180x180\" href=\"/assets/icon-180.png\">");
        assertThat(html).contains(
                "<link rel=\"icon\" type=\"image/svg+xml\" href=\"/assets/favicon.svg\">");
        assertThat(html).contains(
                "<link rel=\"icon\" type=\"image/png\" sizes=\"192x192\" href=\"/assets/icon-192.png\">");
    }

    @Test
    void headerMarksExactlyTheActiveNavigationItem() {
        String dashboard = PageChrome.header("dashboard");

        assertThat(dashboard).contains("<header class=\"site-header\">");
        assertThat(dashboard).contains(
                "<a class=\"nav-link is-active\" href=\"/dashboard\" aria-current=\"page\">Dashboard</a>");
        assertThat(dashboard).contains("<a class=\"nav-link\" href=\"/status\">Status</a>");
        assertThat(dashboard).contains(
                "<a class=\"nav-link\" href=\"/documents\">Documents</a>");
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
    void breadcrumbsLinkEarlierEntriesAndLeaveTheCurrentOnePlain() {
        String html = PageChrome.breadcrumbs(List.of(
                new PageChrome.Breadcrumb("Dashboard", "/dashboard"),
                new PageChrome.Breadcrumb("Document <12>")));

        assertThat(html).contains("<nav class=\"breadcrumbs\" aria-label=\"Breadcrumb\">");
        assertThat(html).contains("<a href=\"/dashboard\">Dashboard</a>");
        assertThat(html).contains("<span class=\"breadcrumb-current\">Document &lt;12&gt;</span>");
        assertThat(html).doesNotContain("aria-current");
        assertThat(PageChrome.breadcrumbs(List.of())).isEmpty();
    }

    @Test
    void noticeEscapesTextAndSelectsTheTone() {
        String html = PageChrome.notice("danger", "Failed <save>", "Value <b>x</b>", true);

        assertThat(html).contains("callout-danger");
        assertThat(html).contains("role=\"status\"");
        assertThat(html).contains("<h2>Failed &lt;save&gt;</h2>");
        assertThat(html).contains("Value &lt;b&gt;x&lt;/b&gt;");
        assertThat(html).doesNotContain("<b>x</b>");
        assertThat(PageChrome.notice("info", null, "  ", false)).isEmpty();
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
