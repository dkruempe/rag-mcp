package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Read-only JSON views for admin polling. Mutations use HTML forms. */
@RestController
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminApiController {

    private final AdminJobService jobs;
    private final RuntimeStatusService runtimeStatus;
    private final AdminBackupService backups;
    private final AdminEvalService evals;

    public AdminApiController(AdminJobService jobs, RuntimeStatusService runtimeStatus,
            AdminBackupService backups, AdminEvalService evals) {
        this.jobs = jobs;
        this.runtimeStatus = runtimeStatus;
        this.backups = backups;
        this.evals = evals;
    }

    @GetMapping("/api/admin/status")
    public Map<String, Object> status() {
        RuntimeStatus status = runtimeStatus.status();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.status().name());
        body.put("reasons", status.reasons());
        body.put("nextStep", status.nextStep());
        body.put("jobs", jobs.recent());
        return body;
    }

    @GetMapping("/api/admin/jobs")
    public List<AdminJob> jobs() {
        return jobs.recent();
    }

    @GetMapping("/api/admin/jobs/{id}")
    public AdminJob job(@PathVariable String id) {
        AdminJob job = jobs.get(id);
        if (job == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Unknown admin job");
        }
        return job;
    }

    @GetMapping("/api/admin/jobs/{id}/progress")
    @ResponseBody
    public AdminJob progress(@PathVariable String id) {
        return job(id);
    }

    @GetMapping("/api/admin/backups")
    public Object backups() throws IOException {
        return backups.list();
    }

    @GetMapping("/api/admin/evals")
    public Map<String, Object> evals() throws IOException {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("files", evals.files());
        body.put("runs", evals.runs());
        return body;
    }
}
