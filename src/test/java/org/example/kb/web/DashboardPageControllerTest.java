package org.example.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.config.RuntimeStatusService;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceSummary;
import org.example.kb.search.StatsService;
import org.example.kb.search.StatsService.KbStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.ExitStatus;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobInstance;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.explore.JobExplorer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DashboardPageControllerTest {

    private RuntimeStatusService runtimeStatus;
    private StatsService statsService;
    private ObjectProvider<JobExplorer> jobExplorerProvider;
    private JobExplorer jobExplorer;
    private MockMvc mockMvc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        runtimeStatus = mock(RuntimeStatusService.class);
        statsService = mock(StatsService.class);
        jobExplorer = mock(JobExplorer.class);
        jobExplorerProvider = mock(ObjectProvider.class);
        when(jobExplorerProvider.getIfAvailable()).thenReturn(jobExplorer);
        mockMvc = MockMvcBuilders.standaloneSetup(
                new DashboardPageController(runtimeStatus, statsService, jobExplorerProvider)).build();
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
        when(runtimeStatus.status()).thenReturn(status);
        when(statsService.stats()).thenReturn(stats);
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).startsWith("<!doctype html>");
        assertThat(html).contains("<title>kb dashboard</title>");
        assertThat(html).contains("READY");
        assertThat(html).contains("No action required; Derby and Lucene are consistent.");
        assertThat(html).contains("Reasons: none.");
        assertThat(html).contains("<dt>Documents</dt><dd>12</dd>");
        assertThat(html).contains("<dt>Chunks (Derby)</dt><dd>34</dd>");
        assertThat(html).contains("<dt>Chunks (Lucene)</dt><dd>34</dd>");
        assertThat(html).contains(
                "<dt>Index lag</dt><dd>no (derby_rev=8, max_document_rev=8)</dd>");
        assertThat(html).contains("<dt>Embedded chunks</dt><dd>34</dd>");
        assertThat(html).contains("available (multilingual-e5-small)");
        assertThat(html).contains("<dt>Queries logged</dt><dd>41</dd>");
        assertThat(html).contains("IBM &lt;script&gt;alert(&#39;src&#39;)&lt;/script&gt;");
        assertThat(html).contains("https://example.test/docs");
        assertThat(html).contains("<td>PUBLIC_WEB</td>");
        assertThat(html).contains("<td>IBM_INTERNAL</td>");
        assertThat(html).contains("<td>12</td>");
        assertThat(html).contains("No <code>ingestJob</code> executions recorded yet.");
        assertThat(html).contains("href=\"/status\"");
        assertThat(html).contains("href=\"/search\"");
        assertThat(html).contains("href=\"/dashboard\"");
        assertThat(html).doesNotContain("<script>alert");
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
        when(runtimeStatus.status()).thenReturn(status);
        when(statsService.stats()).thenReturn(stats);
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("DEGRADED");
        assertThat(html).contains("Chunk counts differ: Derby=34, Lucene=30");
        assertThat(html).contains("Lucene is behind Derby: derby_rev=8, max_document_rev=9");
        assertThat(html).contains("Run --kb.mode=rebuild-index");
        assertThat(html).contains(
                "<dt>Index lag</dt><dd>yes (derby_rev=8, max_document_rev=9)</dd>");
        assertThat(html).contains("<dt>Chunks (Lucene)</dt><dd>30</dd>");
        assertThat(html).contains("unavailable; keyword search only");
        assertThat(html).contains("No sources registered.");
    }

    @Test
    void jobHistoryUnavailableWhenExplorerIsMissing() throws Exception {
        when(jobExplorerProvider.getIfAvailable()).thenReturn(null);
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "No action required.", Map.of()));
        when(statsService.stats()).thenThrow(new RuntimeException("stats offline"));

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains(
                "Job history unavailable: JobExplorer is not available in this context.");
        assertThat(html).contains("Stats unavailable: stats offline.");
        assertThat(html).contains("Source list unavailable: stats offline.");
    }

    @Test
    void jobHistoryFailureDoesNotFailThePage() throws Exception {
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "No action required.", Map.of()));
        when(statsService.stats()).thenReturn(new KbStats(0, 0, 0, 0, 0, null, null, 0, 0,
                "model", false, List.of()));
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenThrow(new RuntimeException("batch tables missing"));

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("Job history unavailable: batch tables missing.");
    }

    @Test
    void rendersTheLatestJobExecution() throws Exception {
        when(runtimeStatus.status()).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "No action required.", Map.of()));
        when(statsService.stats()).thenReturn(new KbStats(1, 2, 2, 1, 1, null, null, 3, 2,
                "model", true, List.of()));

        JobInstance instance = new JobInstance(5L, "ingestJob");
        JobExecution execution = new JobExecution(77L,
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

        assertThat(html).contains("<td>77</td><td>COMPLETED</td>"
                + "<td>2026-10-25T09:00</td><td>2026-10-25T09:04</td><td>COMPLETED</td>");
    }

    @Test
    void escapesStatusReasonsAndNextStep() throws Exception {
        RuntimeStatus status = new RuntimeStatus(RuntimeStatus.Status.DOWN,
                List.of("<script>alert('reason')</script>"),
                "<img src=x onerror=alert('next')>",
                Map.of());
        when(runtimeStatus.status()).thenReturn(status);
        when(statsService.stats()).thenThrow(new RuntimeException("<b>stats failed</b>"));
        when(jobExplorer.getJobInstances(eq("ingestJob"), anyInt(), anyInt()))
                .thenReturn(List.of());

        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("DOWN");
        assertThat(html).contains("&lt;script&gt;alert(&#39;reason&#39;)&lt;/script&gt;");
        assertThat(html).contains("&lt;img src=x onerror=alert(&#39;next&#39;)&gt;");
        assertThat(html).contains("Stats unavailable: &lt;b&gt;stats failed&lt;/b&gt;.");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).doesNotContain("<img src=x");
    }
}
