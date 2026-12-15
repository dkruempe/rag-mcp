package io.github.dkruempe.kb.web;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

import io.github.dkruempe.kb.config.RuntimeStatus;
import io.github.dkruempe.kb.config.RuntimeStatusService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Cheap liveness and full readiness probes.
 *
 * <p>Container orchestrators need a probe that never blocks on the corpus:
 * {@code /live} only proves the process answers HTTP. {@code /ready} runs the
 * store/index consistency check (without the expensive ANN self-recall) and is
 * the endpoint an operator or load balancer should use. The actuator health
 * endpoint stays the detailed diagnostic surface.</p>
 */
@RestController
public class HealthEndpoints {

    private final RuntimeStatusService runtimeStatus;

    public HealthEndpoints(RuntimeStatusService runtimeStatus) {
        this.runtimeStatus = runtimeStatus;
    }

    @GetMapping("/live")
    public ResponseEntity<Map<String, Object>> live() {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", "UP");
        body.put("checked_at", Instant.now().toString());
        return ResponseEntity.ok(body);
    }

    @GetMapping("/ready")
    public ResponseEntity<Map<String, Object>> ready() {
        RuntimeStatus status = runtimeStatus.status(false);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.status().name());
        body.put("checked_at", Instant.now().toString());
        body.put("reasons", status.reasons());
        body.put("next_step", status.nextStep());
        HttpStatus httpStatus = switch (status.status()) {
            case READY, DEGRADED -> HttpStatus.OK;
            case DOWN -> HttpStatus.SERVICE_UNAVAILABLE;
        };
        return ResponseEntity.status(httpStatus).body(body);
    }
}
