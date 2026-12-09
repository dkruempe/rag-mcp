package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.search.StatsService.KbStats;
import io.github.dkruempe.kb.store.SourceRepository;
import io.github.dkruempe.kb.web.StatusSnapshotService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/** HTML admin pages and form actions. */
@Controller
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminPageController {

    private final AdminJobService jobs;
    private final SourceRepository sources;
    private final StatusSnapshotService snapshots;
    private final KbProperties properties;

    public AdminPageController(AdminJobService jobs, SourceRepository sources,
            StatusSnapshotService snapshots, KbProperties properties) {
        this.jobs = jobs;
        this.sources = sources;
        this.snapshots = snapshots;
        this.properties = properties;
    }

    @GetMapping(value = "/admin", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String overview(Authentication authentication, CsrfToken csrfToken) {
        // Reuse the cached status/stats snapshot instead of repeating the same
        // Derby and Lucene probes that /dashboard and /status already made.
        StatusSnapshotService.Snapshot snapshot = snapshots.snapshot();
        RuntimeStatus status = snapshot.status();
        KbStats stats = snapshot.stats();
        List<SourceSummary> sourceList = stats != null && stats.sources() != null
                && !stats.sources().isEmpty()
                        ? stats.sources()
                        : sources.findAllSummaries();
        return AdminPageRenderer.overview(status, stats, jobs.recent(), sourceList,
                user(authentication), csrfToken.getToken(), snapshot.capturedAt(),
                snapshot.stale());
    }

    @GetMapping(value = "/admin/jobs", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String jobs(Authentication authentication, CsrfToken csrfToken) {
        return AdminPageRenderer.jobs(jobs.recent(), user(authentication), csrfToken.getToken());
    }

    @GetMapping(value = "/admin/jobs/{id}", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String job(@PathVariable String id, Authentication authentication,
            CsrfToken csrfToken) {
        AdminJob job = jobs.get(id);
        if (job == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown admin job");
        }
        return AdminPageRenderer.job(job, user(authentication), csrfToken.getToken());
    }

    @PostMapping("/admin/jobs")
    public String start(@RequestParam Map<String, String> form, Authentication authentication) {
        String type = form.get("type");
        AdminJobType jobType;
        try {
            jobType = AdminJobType.valueOf(type);
        } catch (RuntimeException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown job type");
        }
        Map<String, String> params = new java.util.LinkedHashMap<>(form);
        params.remove("_csrf");
        params.remove("type");
        try {
            AdminJob job = jobs.start(jobType, params, user(authentication));
            return "redirect:/admin/jobs/" + job.id();
        } catch (AdminJobConflictException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    @PostMapping("/admin/jobs/{id}/cancel")
    public String cancel(@PathVariable String id, Authentication authentication) {
        jobs.cancel(id, user(authentication));
        return "redirect:/admin/jobs/" + id;
    }

    @PostMapping("/admin/jobs/{id}/retry")
    public String retry(@PathVariable String id, Authentication authentication) {
        AdminJob job = jobs.retry(id, user(authentication));
        return job == null ? "redirect:/admin/jobs" : "redirect:/admin/jobs/" + job.id();
    }

    @GetMapping(value = "/admin/settings", produces = "text/html;charset=UTF-8")
    @ResponseBody
    public String settings(Authentication authentication, CsrfToken csrfToken) {
        return AdminPageRenderer.settings(
                properties.getDb() == null ? "-" : properties.getDb().getUrl(),
                properties.getIndex() == null ? "-" : properties.getIndex().getPath(),
                properties.getEmbedding() == null ? "-" : properties.getEmbedding().getModel(),
                user(authentication), csrfToken.getToken());
    }

    private static String user(Authentication authentication) {
        return authentication == null || authentication.getName() == null
                ? "admin" : authentication.getName();
    }
}
