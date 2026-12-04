package io.github.dkruempe.kb.config;

import org.springframework.boot.health.contributor.Health;
import org.springframework.boot.health.contributor.HealthIndicator;
import org.springframework.stereotype.Component;

/**
 * Actuator adapter for {@link RuntimeStatusService}. Health is only UP when Derby and
 * Lucene agree; a lagging or divergent index is DEGRADED, an unreachable store is DOWN.
 */
@Component("kb")
public class KbHealthIndicator implements HealthIndicator {

    private final RuntimeStatusService runtimeStatus;

    public KbHealthIndicator(RuntimeStatusService runtimeStatus) {
        this.runtimeStatus = runtimeStatus;
    }

    @Override
    public Health health() {
        RuntimeStatus status = runtimeStatus.status(false);
        Health.Builder builder = switch (status.status()) {
            case READY -> Health.up();
            case DEGRADED -> Health.status("DEGRADED");
            case DOWN -> Health.down();
        };
        status.details().forEach(builder::withDetail);
        return builder
                .withDetail("reasons", status.reasons())
                .withDetail("next_step", status.nextStep())
                .build();
    }
}
