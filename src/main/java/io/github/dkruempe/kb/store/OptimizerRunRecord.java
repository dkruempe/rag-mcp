package io.github.dkruempe.kb.store;

import java.time.Instant;

/** One optimizer run and its baseline/apply state (schema v10). */
public record OptimizerRunRecord(
        String id,
        String product,
        String evalFile,
        String policyJson,
        String baselineJson,
        long baselineRankingRev,
        String baselineProfileJson,
        String yamlProfileHash,
        String status,
        String jobId,
        String corpusFingerprint,
        String createdBy,
        Instant createdAt,
        Instant startedAt,
        Instant finishedAt,
        Long recommendationCandidateId,
        Long appliedCandidateId,
        Instant appliedAt,
        String appliedBy,
        Long appliedRev,
        String appliedFingerprint,
        Instant discardedAt,
        long rev) {
}
