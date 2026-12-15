package io.github.dkruempe.kb.web;

import org.springframework.http.MediaType;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.ResponseBody;

/**
 * Read-only status page. It is a thin HTML view over the same services that back
 * {@code --kb.mode=status}, {@code /actuator/health} and {@code kb_health}; there are
 * no forms and no mutating endpoints. The page uses a short-lived snapshot so a
 * refresh does not repeat the expensive Derby counts.
 */
@Controller
public class StatusPageController {

    private final StatusSnapshotService snapshots;

    public StatusPageController(StatusSnapshotService snapshots) {
        this.snapshots = snapshots;
    }

    @GetMapping(value = "/status", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public String statusPage() {
        StatusSnapshotService.Snapshot snapshot = snapshots.snapshot();
        // Render boundary: pages only ever see the constant hint, never stored
        // exception text from a snapshot row.
        String statsError = snapshot.stats() == null
                ? StatusSnapshotService.STATS_ERROR_HINT
                : null;
        return StatusPageRenderer.render(snapshot.status(), snapshot.stats(),
                statsError, snapshot.capturedAt(), snapshot.stale());
    }

    @GetMapping(value = "/api/status", produces = MediaType.APPLICATION_JSON_VALUE)
    @ResponseBody
    public StatusView statusData() {
        StatusSnapshotService.Snapshot snapshot = snapshots.snapshot();
        String statsError = snapshot.stats() == null
                ? StatusSnapshotService.STATS_ERROR_HINT
                : null;
        return new StatusView(snapshot.status(), snapshot.stats(), statsError,
                snapshot.capturedAt(), snapshot.stale());
    }

    /** JSON shape consumed by the React status page. */
    public record StatusView(io.github.dkruempe.kb.config.RuntimeStatus status,
            io.github.dkruempe.kb.search.StatsService.KbStats stats, String statsError,
            java.time.Instant capturedAt, boolean stale) {
    }
}
