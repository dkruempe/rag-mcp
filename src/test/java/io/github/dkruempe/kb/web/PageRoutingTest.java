package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import io.github.dkruempe.kb.progress.IngestProgressTracker;
import io.github.dkruempe.kb.search.StatsService;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.repository.explore.JobExplorer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

/**
 * Verifies the landing-page contract across both controllers: {@code /} and
 * {@code /dashboard} serve the dashboard while {@code /status} keeps the status
 * page. Building the MVC slice with both controllers also fails fast on an
 * ambiguous root mapping.
 */
class PageRoutingTest {

    private MockMvc mockMvc;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setUp() {
        RuntimeStatusService runtimeStatus = mock(RuntimeStatusService.class);
        StatsService statsService = mock(StatsService.class);
        ObjectProvider<JobExplorer> explorer = mock(ObjectProvider.class);
        when(explorer.getIfAvailable()).thenReturn(null);
        IngestProgressTracker progress = mock(IngestProgressTracker.class);
        when(progress.snapshot()).thenReturn(new IngestProgressTracker.Snapshot(
                IngestProgressTracker.Status.IDLE, "idle", "items", 0, 0, 0, 0, null,
                "", null, null, null, null, false));
        when(runtimeStatus.status(false)).thenReturn(new RuntimeStatus(RuntimeStatus.Status.READY,
                List.of(), "No action required.", Map.of()));
        when(statsService.stats(any())).thenReturn(new KbStats(1, 2, 2, 1, 1, null, null, 3, 2,
                "model", true, List.of()));

        StatusSnapshotService snapshots =
                new StatusSnapshotService(runtimeStatus, statsService, 60_000L);
        mockMvc = MockMvcBuilders.standaloneSetup(
                new DashboardPageController(snapshots, explorer, progress, new io.github.dkruempe.kb.config.KbProperties()),
                new StatusPageController(snapshots)).build();
    }

    @Test
    void rootRendersTheDashboardLandingPage() throws Exception {
        MvcResult response = mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<title>kb dashboard</title>");
        assertThat(html).contains("<h1>Knowledge base overview</h1>");
        assertThat(html).contains(
                "<a class=\"nav-link is-active\" href=\"/dashboard\" aria-current=\"page\">Dashboard</a>");
        assertThat(html).doesNotContain("<h1>Knowledge base is ready</h1>");
    }

    @Test
    void dashboardRouteStillRendersTheDashboard() throws Exception {
        MvcResult response = mockMvc.perform(get("/dashboard"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<title>kb dashboard</title>");
        assertThat(html).contains(
                "<a class=\"nav-link is-active\" href=\"/dashboard\" aria-current=\"page\">Dashboard</a>");
    }

    @Test
    void statusRouteRendersTheStatusPage() throws Exception {
        MvcResult response = mockMvc.perform(get("/status"))
                .andExpect(status().isOk())
                .andReturn();
        String html = response.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<title>kb status</title>");
        assertThat(html).contains("<h1>Knowledge base is ready</h1>");
        assertThat(html).contains(
                "<a class=\"nav-link is-active\" href=\"/status\" aria-current=\"page\">Status</a>");
        assertThat(html).doesNotContain("<h1>Knowledge base overview</h1>");
    }
}
