package org.example.kb.admin;

import java.time.Instant;

/**
 * Immutable view of one admin job. The service keeps the live state in memory
 * and persists snapshots for the history page.
 */
public record AdminJob(
        String id,
        AdminJobType type,
        AdminJobStatus status,
        String paramsJson,
        String message,
        String createdBy,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt,
        Long executionId,
        long processed,
        long total,
        String unit,
        double ratePerSecond,
        Long etaSeconds,
        String detail) {

    public int percent() {
        if (total <= 0) {
            return 0;
        }
        long bounded = Math.max(0, Math.min(processed, total));
        return (int) Math.round(bounded * 100.0 / total);
    }

    public boolean running() {
        return status != null && status.running();
    }
}
