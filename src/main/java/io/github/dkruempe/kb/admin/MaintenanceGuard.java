package io.github.dkruempe.kb.admin;

import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.springframework.stereotype.Component;

/**
 * Serializes optimizer sweeps against MCP-triggered ingestion, index
 * catch-up and admin jobs. Admin jobs, direct {@code kb_ingest} launches and
 * the ingest scheduler all acquire the same exclusive mutation slot.
 */
@Component
public class MaintenanceGuard {

    private final AtomicBoolean optimization = new AtomicBoolean();
    private final AtomicReference<String> exclusive = new AtomicReference<>();
    private final ThreadLocal<String> ownedScope = new ThreadLocal<>();

    public boolean tryStartOptimization() {
        return optimization.compareAndSet(false, true);
    }

    public void finishOptimization() {
        optimization.set(false);
    }

    public boolean isOptimizationRunning() {
        return optimization.get();
    }

    /**
     * Acquires the single exclusive mutation slot for {@code owner}. Returns
     * false when any other admin job, ingest or maintenance mutation owns it.
     */
    public boolean tryAcquireExclusive(String owner) {
        return exclusive.compareAndSet(null, owner == null ? "job" : owner);
    }

    /** Releases the slot only when {@code owner} is the current holder. */
    public void releaseExclusive(String owner) {
        if (owner == null) {
            return;
        }
        while (true) {
            String current = exclusive.get();
            if (current == null || !current.equals(owner)) {
                return;
            }
            if (exclusive.compareAndSet(current, null)) {
                return;
            }
        }
    }

    public boolean isExclusiveActive() {
        return exclusive.get() != null;
    }

    /** Diagnostic owner label of the active exclusive slot, or null. */
    public String exclusiveOwner() {
        return exclusive.get();
    }

    /** Marks the current thread as acting for an already-acquired exclusive owner. */
    public void enterOwnedScope(String owner) {
        ownedScope.set(owner);
    }

    public void exitOwnedScope() {
        ownedScope.remove();
    }

    /** True when this thread acts inside the currently held exclusive lease. */
    public boolean isOwnedByCurrentThread() {
        String owner = ownedScope.get();
        return owner != null && owner.equals(exclusive.get());
    }
}
