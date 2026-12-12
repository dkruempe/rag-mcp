package io.github.dkruempe.kb.store;

import java.time.Instant;

/** One stored optimizer policy (schema v10). */
public record OptimizerPolicyRecord(String name, String policyJson, long rev, Instant updatedAt,
        String updatedBy) {
}
