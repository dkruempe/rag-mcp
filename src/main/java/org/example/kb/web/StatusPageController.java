package org.example.kb.web;

import java.util.List;
import java.util.Map;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.config.RuntimeStatusService;
import org.example.kb.search.StatsService;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Read-only status page. It is a thin HTML view over the same services that back
 * {@code --kb.mode=status}, {@code /actuator/health} and {@code kb_health}; there are
 * no forms and no mutating endpoints.
 */
@Controller
public class StatusPageController {

    private final RuntimeStatusService runtimeStatus;
    private final StatsService stats;

    public StatusPageController(RuntimeStatusService runtimeStatus, StatsService stats) {
        this.runtimeStatus = runtimeStatus;
        this.stats = stats;
    }

    @GetMapping(value = {"/", "/status"}, produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public String statusPage() {
        RuntimeStatus status;
        try {
            status = runtimeStatus.status();
        } catch (RuntimeException e) {
            status = new RuntimeStatus(RuntimeStatus.Status.DOWN,
                    List.of("Status check failed: " + message(e)),
                    "Inspect KB_HOME/logs/kb.log and the Derby log, then retry.",
                    Map.of());
        }

        StatsService.KbStats snapshot = null;
        String statsError = null;
        try {
            snapshot = stats.stats();
        } catch (RuntimeException e) {
            statsError = message(e);
        }
        return StatusPageRenderer.render(status, snapshot, statsError);
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
