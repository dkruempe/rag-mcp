package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.search.StatsService.KbStats;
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
        String html = AdminSourcePageRenderer.form(null, SourceConfig.defaults(), "admin",
                "csrf", null);

        assertThat(html).contains("action=\"/admin/sources\"");
        assertThat(html).contains("COMPANY_INTERNAL");
        assertThat(html).contains("name=\"_csrf\" value=\"csrf\"");
        assertThat(html).contains("name=\"product\"");
        assertThat(html).contains("name=\"recursive\"");
        assertThat(html).doesNotContain("<script>");
    }

    @Test
    void sourceListEscapesStoredValues() {
        SourceRecord source = new SourceRecord(1L, SourceKind.HTML_DIR,
                "<script>alert(1)</script>", "\"><script>alert(2)</script>",
                "<img src=x onerror=alert(3)>", "{}", true, Instant.now());

        String html = AdminSourcePageRenderer.list(List.of(source), "admin", "csrf", null,
                null);

        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).doesNotContain("<img src=x");
        assertThat(html).contains("&lt;script&gt;");
        assertThat(html).contains("action=\"/admin/sources/1/disable\"");
    }

    @Test
    void documentListShowsSourceStatusAndDisableAction() {
        DocumentRecord document = new DocumentRecord(9L, 2L, "manual.pdf", "file:/docs/manual.pdf",
                "<script>alert(1)</script>", "db2", "11.5", "en", "application/pdf",
                "IBM_COPYRIGHT", "hash", null, null, null, 3L, DocumentStatus.ACTIVE,
                Instant.now(), Instant.now());

        String html = AdminDocumentPageRenderer.list(List.of(document),
                Map.of(2L, "ibm-db2"), null, null, "admin", "csrf", null, null);

        assertThat(html).contains("Documents");
        assertThat(html).contains("ibm-db2");
        assertThat(html).contains("db2 11.5");
        assertThat(html).contains("ACTIVE");
        assertThat(html).contains("action=\"/admin/documents/9/disable\"");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).contains("&lt;script&gt;");
    }

    @Test
    void statusOnlyJobsDoNotShowFakeProgress() {
        AdminJob job = new AdminJob("job-eval", AdminJobType.EVAL, AdminJobStatus.RUNNING,
                "{}", "Running evaluation", "admin", Instant.now(), Instant.now(), null,
                null, 0, 0, "items", 0, null, null);

        String html = AdminPageRenderer.job(job, "admin", "csrf");

        assertThat(html).contains("n/a");
        assertThat(html).doesNotContain("0 / 0 items");
        assertThat(html).contains("Cancel is cooperative");
    }

    @Test
    void jobPageExposesLiveProgressHooks() {
        AdminJob job = new AdminJob("job-live", AdminJobType.SOURCE_TEST,
                AdminJobStatus.RUNNING, "{}", "Inspecting sources", "admin",
                Instant.now(), Instant.now(), null, null, 5, 44, "documents",
                1.5, 12L, null);

        String html = AdminPageRenderer.job(job, "admin", "csrf");

        assertThat(html).contains("data-job-url=\"/api/admin/jobs/job-live\"");
        assertThat(html).contains("data-job-status=\"RUNNING\"");
        assertThat(html).contains("data-job-field=\"progress\"");
        assertThat(html).contains("data-job-progress-bar");
        assertThat(html).contains("data-job-message");
    }

    @Test
    void completedSampleJobIsRenderedAsFinishedEvenWithOldCounters() {
        AdminJob job = new AdminJob("job-old", AdminJobType.SOURCE_TEST,
                AdminJobStatus.COMPLETED, "{}", "5 ok (sample 5/44)", "admin",
                Instant.now(), Instant.now(), Instant.now(), null, 5, 44, "documents",
                0, null, null);

        assertThat(job.percent()).isEqualTo(100);
        String html = AdminPageRenderer.job(job, "admin", "csrf");
        assertThat(html).contains("100 %");
        assertThat(html).contains("5 / 44 documents");
    }

    @Test
    void jobsTableExposesPollingHooksWhileAJobIsRunning() {
        AdminJob job = new AdminJob("job-live", AdminJobType.SOURCE_TEST,
                AdminJobStatus.RUNNING, "{}", "Inspecting sources", "admin",
                Instant.now(), Instant.now(), null, null, 5, 44, "documents",
                0, null, null);

        String html = AdminPageRenderer.jobs(List.of(job), "admin", "csrf");

        assertThat(html).contains("data-jobs-url=\"/api/admin/jobs\"");
        assertThat(html).contains("data-jobs-active=\"true\"");
        assertThat(html).contains("data-job-id=\"job-live\"");
        assertThat(html).contains("data-job-progress");
    }

    @Test
    void backupPageStatesRestoreAndContainerBoundaries() {
        String html = AdminBackupPageRenderer.render(List.of(), "admin", "csrf", null);

        assertThat(html).contains("CLI-only");
        assertThat(html).contains("Docker/Compose");
        assertThat(html).contains("action=\"/admin/backups\"");
    }

    @Test
    void sourceFormGuidesThroughWizardStepsAndCollapsesAdvancedJson() {
        String html = AdminSourcePageRenderer.form(null, SourceConfig.defaults(), "admin",
                "csrf", null);

        assertThat(html).contains("wizard-steps");
        assertThat(html).contains("Type and identity");
        assertThat(html).contains("Location and discovery");
        assertThat(html).contains("Search metadata");
        assertThat(html).contains("Review and enable");
        assertThat(html).contains("Advanced connector configuration");
        assertThat(html).contains("data-source-form");
        assertThat(html).contains("data-source-kind");
        assertThat(html).contains("data-hint=");
        assertThat(html).contains("name=\"product\"");
        assertThat(html).contains("name=\"recursive\"");
        assertThat(html).contains("data-config-json");
        assertThat(html).contains("data-config-json-error");

        String saved = AdminSourcePageRenderer.form(null, SourceConfig.defaults(), "admin",
                "csrf", "Source saved. Next: run a preflight.", null);
        assertThat(saved).contains("callout-success");
        assertThat(saved).contains("Source saved. Next: run a preflight.");
    }

    @Test
    void overviewSeparatesQuickActionsFromTheAdvancedLauncher() {
        SourceSummary source = new SourceSummary(1, SourceKind.PDF_DIR, "ibm-db2",
                "/data/ibm/db2", "IBM_COPYRIGHT", true, Instant.now(), 9);
        String html = AdminPageRenderer.overview(
                new RuntimeStatus(RuntimeStatus.Status.READY, List.of(), "ok", Map.of()),
                null, List.of(), List.of(source), "admin", "csrf");

        assertThat(html).contains("Start a job");
        assertThat(html).contains("Ingest a source");
        assertThat(html).contains("Rebuild the search index");
        assertThat(html).contains("Retry failed items");
        assertThat(html).contains("Create a backup");
        assertThat(html).contains("Advanced job launcher");
        assertThat(html).contains("data-job-launcher");
        assertThat(html).contains("data-job-for=\"EVAL\"");
        assertThat(html).contains("href=\"/admin/sources\"");
    }

    @Test
    void adminShellGroupsNavigationAndKeepsTheOperatorIdentity() {
        String html = AdminPageChrome.header("sources", "operator", "csrf");

        assertThat(html).contains("admin-shell");
        assertThat(html).contains("admin-nav-group\">Operate");
        assertThat(html).contains("admin-nav-group\">Data");
        assertThat(html).contains("admin-nav-group\">Quality");
        assertThat(html).contains("admin-nav-link is-active\" href=\"/admin/sources\"");
        assertThat(html).contains("Signed in as <strong>operator</strong>");
        assertThat(html).contains("Back to knowledge base");
        assertThat(html).contains("name=\"_csrf\" value=\"csrf\"");
    }

    @Test
    void backupVerifyLinkUrlEncodesTheName() {
        AdminBackupService.BackupEntry entry = new AdminBackupService.BackupEntry(
                "kb test#1", Instant.now(), 1024L, true);

        String html = AdminBackupPageRenderer.render(List.of(entry), "admin", "csrf", null);

        assertThat(html).contains("/admin/backups/kb%20test%231/verify");
        assertThat(html).contains("kb test#1");
    }
}
