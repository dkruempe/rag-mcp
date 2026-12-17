package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.job.JobExecution;
import org.springframework.batch.core.job.JobInstance;
import org.springframework.batch.core.job.parameters.JobParametersBuilder;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DashboardPageControllerTest {

    private RuntimeStatusService runtimeStatus;
    private StatsService statsService;
    private ObjectProvider<JobExplorer> jobExplorerProvider;
    private JobExplorer jobExplorer;
    private IngestProgressTracker progress;
    private MockMvc mockMvc;
    private DashboardPageController controller;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        runtimeStatus = mock(RuntimeStatusService.class);
        statsService = mock(StatsService.class);
        jobExplorer = mock(JobExplorer.class);
        jobExplorerProvider = mock(ObjectProvider.class);
        progress = mock(IngestProgressTracker.class);
        when(progress.snapshot()).thenReturn(new IngestProgressTracker.Snapshot(
                IngestProgressTracker.Status.IDLE, "idle", "items", 0, 0, 0, 0, null,
                "", null, null, null, null, false));
        when(jobExplorerProvider.getIfAvailable()).thenReturn(jobExplorer);
        controller = new DashboardPageController(
                new StatusSnapshotService(runtimeStatus, statsService, 60_000L),
                jobExplorerProvider, progress, new io.github.dkruempe.kb.config.KbProperties());
        mockMvc = MockMvcBuilders.standaloneSetup(controller).build();
    }

    @Test
    void theJsonDashboardAlwaysCarriesHealthAndBackupState() throws Exception {
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "No action required.", Map.of()));
        when(statsService.stats(any())).thenReturn(null);
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());

        mockMvc.perform(get("/api/dashboard"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.health.live").value(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.health.ready").value(true))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.health.status").value("READY"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.backup").exists())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.backup.available").value(false))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.retention").exists())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.failedJobs").isArray())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath("$.runningJobs").isArray());
    }

    @Test
    void rendersReadyStateMetricsSourcesAndLinks() throws Exception {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.READY, List.of(),
                "No action required; Derby and Lucene are consistent.",
                Map.of("checked_at", "2026-10-25T10:00:00Z", "derby_rev", 8L,
                        "max_document_rev", 8L, "index_lag", false));
        SourceSummary source = new SourceSummary(1, SourceKind.PUBLIC_WEB,
                "IBM <script>alert('src')</script>", "https://example.test/docs",
                "IBM_INTERNAL", true, Instant.parse("2026-10-25T09:00:00Z"), 12);
        KbStats stats = new KbStats(12, 34, 34, 8, 7, Instant.parse("2026-10-25T09:59:00Z"),
                Instant.parse("2026-10-25T10:00:00Z"), 41, 34, "multilingual-e5-small", true,
                List.of(source));
        when(runtimeStatus.status(false)).thenReturn(status);
        when(statsService.stats(any())).thenReturn(stats);
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains("<title>kb dashboard</title>");
        assertThat(html).contains("<link rel=\"stylesheet\" href=\"/assets/app.css\">");
        assertThat(html).contains("<script defer src=\"/assets/app.js\"></script>");
        assertThat(html).doesNotContain("<style>");
        assertThat(html).contains(
                "<a class=\"nav-link is-active\" href=\"/dashboard\" aria-current=\"page\">Dashboard</a>");
        assertThat(html).contains("<h1>Knowledge base overview</h1>");
        assertThat(html).contains("<span class=\"badge badge-success\">READY</span>");
        assertThat(html).contains("Checked at <span class=\"checked-at\">2026-10-25T10:00:00Z</span>");
        assertThat(html).contains("No action required; Derby and Lucene are consistent.");

        assertThat(html).contains("<p class=\"metric-label\">Documents</p>\n"
                + "<p class=\"metric-value\">12</p>");
        assertThat(html).contains("<p class=\"metric-label\">Chunks (Derby)</p>\n"
                + "<p class=\"metric-value\">34</p>");
        assertThat(html).contains("<p class=\"metric-label\">Indexed chunks (Lucene)</p>\n"
                + "<p class=\"metric-value\">34</p>");
        assertThat(html).contains("<p class=\"metric-label\">Embedded chunks</p>\n"
                + "<p class=\"metric-value\">34</p>");
        assertThat(html).contains("<p class=\"metric-label\">Embedding model</p>\n"
                + "<p class=\"metric-value\">multilingual-e5-small</p>");
        assertThat(html).contains("Vector search enabled");
        assertThat(html).contains("<p class=\"metric-label\">Queries logged</p>\n"
                + "<p class=\"metric-value\">41</p>");

        assertThat(html).contains("<p class=\"metric-label\">Index lag</p>");
        assertThat(html).contains("<span class=\"badge badge-success\">Up to date</span>");
        assertThat(html).contains("Lucene is caught up. derby_rev=8, max_document_rev=8");
        assertThat(html).contains("class=\"lag-bar-fill lag-bar-fill-success\" data-width=\"100\"");
        assertThat(html).contains("Coverage</span><span>100%");

        assertThat(html).contains("<span class=\"cell-title\">"
                + "IBM &lt;script&gt;alert(&#39;src&#39;)&lt;/script&gt;</span>");
        assertThat(html).contains("<span class=\"cell-sub\">https://example.test/docs</span>");
        assertThat(html).contains("<span class=\"badge badge-neutral\">PUBLIC_WEB</span>");
        assertThat(html).contains("<code>IBM_INTERNAL</code>");
        assertThat(html).contains("<span class=\"badge badge-success\">Enabled</span>");
        assertThat(html).contains("<span class=\"nowrap\">2026-10-25T09:00:00Z</span>");
        assertThat(html).contains("<td class=\"numeric\">12</td>");
        assertThat(html).contains("No <code>ingestJob</code> executions recorded yet.");
        assertThat(html).contains("href=\"/status\"");
        assertThat(html).contains("href=\"/search\"");
        assertThat(html).contains("<code>/document/{id}</code>");
        assertThat(html).contains("kb &middot; local knowledge base");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).doesNotContain("onclick=");
    }

    @Test
    void rendersDegradedStateWithReasonsAndIndexLag() throws Exception {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.DEGRADED,
                List.of("Chunk counts differ: Derby=34, Lucene=30",
                        "Lucene is behind Derby: derby_rev=8, max_document_rev=9"),
                "Run --kb.mode=rebuild-index to catch up the Lucene index.",
                Map.of("derby_rev", 8L, "max_document_rev", 9L, "index_lag", true));
        KbStats stats = new KbStats(12, 34, 30, 8, 7, Instant.parse("2026-10-25T09:59:00Z"),
                Instant.parse("2026-10-25T10:00:00Z"), 41, 30, "multilingual-e5-small", false,
                List.of());
        when(runtimeStatus.status(false)).thenReturn(status);
        when(statsService.stats(any())).thenReturn(stats);
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<span class=\"badge badge-warning\">DEGRADED</span>");
        assertThat(html).contains("Chunk counts differ: Derby=34, Lucene=30");
        assertThat(html).contains("Lucene is behind Derby: derby_rev=8, max_document_rev=9");
        assertThat(html).contains("Run --kb.mode=rebuild-index");
        assertThat(html).contains("<span class=\"badge badge-warning\">Behind</span>");
        assertThat(html).contains("Lucene is behind Derby. derby_rev=8, max_document_rev=9");
        assertThat(html).contains("class=\"lag-bar-fill lag-bar-fill-warning\" data-width=\"89\"");
        assertThat(html).contains("<p class=\"metric-label\">Indexed chunks (Lucene)</p>\n"
                + "<p class=\"metric-value\">30</p>");
        assertThat(html).contains("<p class=\"metric-label\">Embedding model</p>\n"
                + "<p class=\"metric-value\">Unavailable</p>");
        assertThat(html).contains("Keyword search only");
        assertThat(html).contains("No sources registered.");
        assertThat(html).contains("callout-warning");
    }

    @Test
    void rendersRunningIngestProgress() throws Exception {
        IngestProgressTracker.Snapshot snapshot = new IngestProgressTracker.Snapshot(
                IngestProgressTracker.Status.RUNNING, "INDEX", "chunks",
                12_000, 29_000, 780.0, 600, 1_320L,
                "Embedding LOCK TABLE", Instant.parse("2026-10-25T10:00:00Z"),
                Instant.parse("2026-10-25T10:10:00Z"), 42L, "ibm-db2", true);
        when(progress.snapshot()).thenReturn(snapshot);
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "No action required.", Map.of()));
        when(statsService.stats(any())).thenReturn(new KbStats(1, 2, 2, 1, 1, null, null, 3, 2,
                "model", true, List.of()));
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("Ingest in progress");
        assertThat(html).contains("Embedding and indexing");
        assertThat(html).contains("41 %");
        assertThat(html).contains("12,000 / 29,000 chunks");
        assertThat(html).contains("ETA 22 min");
        assertThat(html).contains("780.0 / s");
        assertThat(html).contains("Embedding LOCK TABLE");
        assertThat(html).contains("data-progress-url=\"/api/dashboard/progress\"");
        assertThat(html).contains("Search keeps serving the previous index");
        assertThat(html).contains("data-progress-rate");
        assertThat(html).contains("data-progress-elapsed");
        assertThat(html).contains("data-progress-source");
        assertThat(html).contains("data-progress-job");
        assertThat(html).contains("data-progress-mode");
        assertThat(html).contains("full rescan");
    }

    @Test
    void exposesProgressAsJson() throws Exception {
        IngestProgressTracker.Snapshot snapshot = new IngestProgressTracker.Snapshot(
                IngestProgressTracker.Status.RUNNING, "INGEST", "documents",
                7, 23, 0.5, 14, 32L, "Parsing", Instant.parse("2026-10-25T10:00:00Z"),
                Instant.parse("2026-10-25T10:00:14Z"), 42L, null, false);
        when(progress.snapshot()).thenReturn(snapshot);

        mockMvc.perform(get("/api/dashboard/progress"))
                .andExpect(status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.status").value("RUNNING"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.processed").value(7))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers
                        .jsonPath("$.total").value(23));
    }

    @Test
    void jobHistoryUnavailableWhenExplorerIsMissing() throws Exception {
        when(jobExplorerProvider.getIfAvailable()).thenReturn(null);
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "No action required.", Map.of()));
        when(statsService.stats(any())).thenThrow(new RuntimeException("stats offline"));

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains(
                "Job history unavailable: JobExplorer is not available in this context.");
        assertThat(html).contains("Stats unavailable: see KB_HOME/logs/kb.log for details.");
        assertThat(html).contains("Source list unavailable: see KB_HOME/logs/kb.log for details.");
    }

    @Test
    void jobHistoryFailureDoesNotFailThePage() throws Exception {
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "No action required.", Map.of()));
        when(statsService.stats(any())).thenReturn(new KbStats(0, 0, 0, 0, 0, null, null, 0, 0,
                "model", false, List.of()));
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenThrow(new RuntimeException("batch tables missing"));

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html)
                .contains("Job history unavailable: see KB_HOME/logs/kb.log for details.");
    }

    @Test
    void rendersTheLatestJobExecution() throws Exception {
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "No action required.", Map.of()));
        when(statsService.stats(any())).thenReturn(new KbStats(1, 2, 2, 1, 1, null, null, 3, 2,
                "model", true, List.of()));

        JobInstance instance = new JobInstance(5L, "ingestJob");
        JobExecution execution = new JobExecution(77L, instance,
                new JobParametersBuilder().addLong("run.id", 1L).toJobParameters());
        execution.setStatus(BatchStatus.COMPLETED);
        execution.setStartTime(LocalDateTime.of(2026, 10, 25, 9, 0));
        execution.setEndTime(LocalDateTime.of(2026, 10, 25, 9, 4));
        execution.setExitStatus(new ExitStatus("COMPLETED"));
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of(instance));
        when(jobExplorer.getJobExecutions(instance)).thenReturn(List.of(execution));

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<td class=\"nowrap\">77</td>"
                + "<td><span class=\"badge badge-success\">COMPLETED</span></td>"
                + "<td>2026-10-25T09:00</td><td>2026-10-25T09:04</td>"
                + "<td>4 min</td><td>COMPLETED</td>");
    }

    @Test
    void escapesStatusReasonsAndNextStep() throws Exception {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.DOWN,
                List.of("<script>alert('reason')</script>"),
                "<img src=x onerror=alert('next')>",
                Map.of());
        when(runtimeStatus.status(false)).thenReturn(status);
        when(statsService.stats(any())).thenThrow(new RuntimeException("<b>stats failed</b>"));
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<span class=\"badge badge-danger\">DOWN</span>");
        assertThat(html).contains("&lt;script&gt;alert(&#39;reason&#39;)&lt;/script&gt;");
        assertThat(html).contains("&lt;img src=x onerror=alert(&#39;next&#39;)&gt;");
        assertThat(html).contains("Stats unavailable: see KB_HOME/logs/kb.log for details.");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).doesNotContain("<img src=x");
        assertThat(html).doesNotContain("onclick=");
    }

    @Test
    void cachesBackupAndRetentionViewsWithinTheTtlAndRefreshesAfterExpiry() {
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(
                RuntimeStatus.Status.READY, List.of(), "No action required.", Map.of()));
        when(statsService.stats(any())).thenReturn(null);
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());
        DashboardPageController.BackupInspector inspector =
                mock(DashboardPageController.BackupInspector.class);
        io.github.dkruempe.kb.ops.BackupStatus.Status firstBackup =
                backupStatus("bundle-1", 2L);
        io.github.dkruempe.kb.ops.BackupStatus.Status secondBackup =
                backupStatus("bundle-2", 1L);
        when(inspector.inspect(any(), any(), any())).thenReturn(firstBackup, secondBackup);
        controller.useBackupInspector(inspector);
        io.github.dkruempe.kb.ops.RetentionService retention =
                mock(io.github.dkruempe.kb.ops.RetentionService.class);
        when(retention.plan()).thenReturn(retentionPlan(3, firstBackup),
                retentionPlan(7, secondBackup));
        controller.setRetentionService(retention);
        controller.useClock(Clock.fixed(Instant.parse("2026-12-17T10:00:00Z"), ZoneOffset.UTC));

        DashboardPageController.DashboardView first = controller.dashboardData();
        DashboardPageController.DashboardView cached = controller.dashboardData();

        assertThat(first.backup().newest()).isEqualTo("bundle-1");
        assertThat(cached.backup().newest()).isEqualTo("bundle-1");
        assertThat(first.retention().queryLogRows()).isEqualTo(3);
        assertThat(cached.retention().queryLogRows()).isEqualTo(3);
        verify(inspector, times(1)).inspect(any(), any(), any());
        verify(retention, times(1)).plan();
        verify(jobExplorer, times(2)).getJobInstances(eq("ingestJob"), anyInt(), anyInt());
        verify(progress, times(2)).snapshot();

        controller.useClock(Clock.fixed(Instant.parse("2026-12-17T10:00:31Z"), ZoneOffset.UTC));
        DashboardPageController.DashboardView refreshed = controller.dashboardData();

        assertThat(refreshed.backup().newest()).isEqualTo("bundle-2");
        assertThat(refreshed.retention().queryLogRows()).isEqualTo(7);
        verify(inspector, times(2)).inspect(any(), any(), any());
        verify(retention, times(2)).plan();
    }

    private static io.github.dkruempe.kb.ops.BackupStatus.Status backupStatus(
            String newest, long ageDays) {
        return new io.github.dkruempe.kb.ops.BackupStatus.Status(Path.of("/backup"), true,
                newest, Instant.parse("2026-12-15T10:00:00Z"), ageDays, 1, 0, null);
    }

    private static io.github.dkruempe.kb.ops.RetentionService.Plan retentionPlan(
            long queryLogRows, io.github.dkruempe.kb.ops.BackupStatus.Status backup) {
        Instant now = Instant.parse("2026-12-17T10:00:00Z");
        return new io.github.dkruempe.kb.ops.RetentionService.Plan(now, now.minusSeconds(3600),
                now.minusSeconds(7200), queryLogRows, 0, 0, 0, 0, 0, List.of(), backup,
                false, false, List.of(), queryLogRows, 0, 0, 0, 0, false);
    }
}
