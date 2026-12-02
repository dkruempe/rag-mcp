package io.github.dkruempe.kb.config;

import java.util.List;
import java.util.Map;

/**
 * Honest runtime view shared by the CLI ({@code status}/{@code doctor}), the actuator
 * health endpoint and the MCP {@code kb_health} tool.
 */
public record RuntimeStatus(Status status, List<String> reasons, String nextStep,
        Map<String, Object> details) {

    public enum Status {
        READY, DEGRADED, DOWN
    }

    public RuntimeStatus {
        reasons = reasons == null ? List.of() : List.copyOf(reasons);
        details = details == null ? Map.of() : Map.copyOf(details);
    }
}
