package io.github.dkruempe.kb.admin;

import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonProperty;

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

    /**
     * Serialized so the React job monitor can render progress and know when to
     * stop polling. The method name alone is not a JavaBean getter, so Jackson
     * would otherwise omit both values from the JSON API.
     */
    @JsonProperty("percent")
    public int percent() {
        if (total <= 0) {
            return 0;
        }
        // A completed job has no remaining work, even when its counter stopped
        // below the discovered total (preflight samples, skipped or failed
        // items). This also keeps old history rows from showing a terminal
        // job at e.g. 5/44 = 11 %.
        if (status == AdminJobStatus.COMPLETED) {
            return 100;
        }
        long bounded = Math.max(0, Math.min(processed, total));
        return (int) Math.round(bounded * 100.0 / total);
    }

    @JsonProperty("running")
    public boolean running() {
        return status != null && status.running();
    }
}
