package io.github.dkruempe.kb.store;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

/** Persistence for optimizer policies, runs, candidates and retention. */
public interface OptimizerRepository {

    List<OptimizerPolicyRecord> policies();

    Optional<OptimizerPolicyRecord> policy(String name);

    OptimizerPolicyRecord upsertPolicy(String name, String policyJson, long expectedRev,
            String updatedBy);

    boolean deletePolicy(String name);

    void insertRun(OptimizerRunRecord run);

    void updateRun(OptimizerRunRecord run);

    Optional<OptimizerRunRecord> run(String id);

    List<OptimizerRunRecord> recentRuns(int limit);

    OptimizerCandidateRecord insertCandidate(OptimizerCandidateRecord candidate);

    List<OptimizerCandidateRecord> candidates(String runId);

    Optional<OptimizerCandidateRecord> candidate(long id);

    /**
     * Deletes candidates first, then runs, for runs older than {@code olderThan}
     * or beyond {@code keepPerProduct}. Returns the number of deleted runs.
     */
    int prune(Instant olderThan, int keepPerProduct);
}
