package io.github.dkruempe.kb.store;

import java.time.Instant;

/** One candidate profile and its measured metrics (schema v10). */
public record OptimizerCandidateRecord(
        Long id,
        String runId,
        int seq,
        String stage,
        String profileJson,
        String metricsJson,
        boolean feasible,
        double score,
        String note,
        Instant capturedAt) {
}
