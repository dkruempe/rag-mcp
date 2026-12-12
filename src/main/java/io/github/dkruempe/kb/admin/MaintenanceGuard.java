package io.github.dkruempe.kb.admin;

import java.util.concurrent.atomic.AtomicBoolean;

import org.springframework.stereotype.Component;

/**
 * Serializes optimizer sweeps against MCP-triggered ingestion and index
 * catch-up. Admin jobs already share a single slot; this guard closes the
 * separate {@code kb_ingest} path.
 */
@Component
public class MaintenanceGuard {

    private final AtomicBoolean optimization = new AtomicBoolean();

    public boolean tryStartOptimization() {
        return optimization.compareAndSet(false, true);
    }

    public void finishOptimization() {
        optimization.set(false);
    }

    public boolean isOptimizationRunning() {
        return optimization.get();
    }
}
