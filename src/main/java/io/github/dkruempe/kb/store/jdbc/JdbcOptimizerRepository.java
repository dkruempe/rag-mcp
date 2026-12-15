package io.github.dkruempe.kb.store.jdbc;

import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import io.github.dkruempe.kb.store.OptimizerCandidateRecord;
import io.github.dkruempe.kb.store.OptimizerConflictException;
import io.github.dkruempe.kb.store.OptimizerPolicyRecord;
import io.github.dkruempe.kb.store.OptimizerRepository;
import io.github.dkruempe.kb.store.OptimizerRunRecord;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcOptimizerRepository implements OptimizerRepository {

    private final JdbcClient jdbc;

    public JdbcOptimizerRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<OptimizerPolicyRecord> policies() {
        return jdbc.sql("""
                SELECT name, policy_json, rev, updated_at, updated_by
                  FROM optimizer_policy
                 ORDER BY name
                """).query((rs, rowNum) -> new OptimizerPolicyRecord(
                        rs.getString("name"), rs.getString("policy_json"), rs.getLong("rev"),
                        JdbcMapping.instant(rs, "updated_at"), rs.getString("updated_by")))
                .list();
    }

    @Override
    public Optional<OptimizerPolicyRecord> policy(String name) {
        return jdbc.sql("""
                SELECT name, policy_json, rev, updated_at, updated_by
                  FROM optimizer_policy
                 WHERE name = :name
                """).param("name", name)
                .query((rs, rowNum) -> new OptimizerPolicyRecord(
                        rs.getString("name"), rs.getString("policy_json"), rs.getLong("rev"),
                        JdbcMapping.instant(rs, "updated_at"), rs.getString("updated_by")))
                .optional();
    }

    @Override
    @Transactional
    public OptimizerPolicyRecord upsertPolicy(String name, String policyJson, long expectedRev,
            String updatedBy) {
        String key = name == null ? "" : name.strip().toLowerCase(Locale.ROOT);
        if (key.isEmpty()) {
            throw new IllegalArgumentException("Policy name is required");
        }
        OptimizerPolicyRecord existing = policy(key).orElse(null);
        long currentRev = existing == null ? 0L : existing.rev();
        if (currentRev != expectedRev) {
            throw new OptimizerConflictException("Optimizer policy changed; reload and retry");
        }
        long nextRev = currentRev + 1;
        Instant now = Instant.now();
        if (existing == null) {
            try {
                jdbc.sql("""
                        INSERT INTO optimizer_policy (name, policy_json, rev, updated_at, updated_by)
                        VALUES (:name, :json, :rev, :updatedAt, :updatedBy)
                        """).param("name", key).param("json", policyJson, Types.CLOB)
                        .param("rev", nextRev)
                        .param("updatedAt", JdbcMapping.timestamp(now), Types.TIMESTAMP)
                        .param("updatedBy", updatedBy).update();
            } catch (DataIntegrityViolationException e) {
                throw new OptimizerConflictException("Optimizer policy was created concurrently");
            }
        } else {
            int updated = jdbc.sql("""
                    UPDATE optimizer_policy
                       SET policy_json = :json, rev = :rev, updated_at = :updatedAt,
                           updated_by = :updatedBy
                     WHERE name = :name AND rev = :expectedRev
                    """).param("json", policyJson, Types.CLOB).param("rev", nextRev)
                    .param("updatedAt", JdbcMapping.timestamp(now), Types.TIMESTAMP)
                    .param("updatedBy", updatedBy).param("name", key)
                    .param("expectedRev", expectedRev).update();
            if (updated == 0) {
                throw new OptimizerConflictException("Optimizer policy changed; reload and retry");
            }
        }
        return new OptimizerPolicyRecord(key, policyJson, nextRev, now, updatedBy);
    }

    @Override
    @Transactional
    public boolean deletePolicy(String name) {
        return jdbc.sql("DELETE FROM optimizer_policy WHERE name = :name")
                .param("name", name == null ? "" : name.strip().toLowerCase(Locale.ROOT))
                .update() > 0;
    }

    @Override
    @Transactional
    public void insertRun(OptimizerRunRecord run) {
        jdbc.sql("""
                INSERT INTO optimizer_run
                    (id, product, eval_file, policy_json, baseline_json, baseline_ranking_rev,
                     baseline_profile_json, yaml_profile_hash, status, job_id, corpus_fingerprint,
                     created_by, created_at, started_at, finished_at, recommendation_candidate_id,
                     applied_candidate_id, applied_at, applied_by, applied_rev, applied_fingerprint,
                     discarded_at, rev)
                VALUES
                    (:id, :product, :evalFile, :policy, :baseline, :baselineRev, :baselineProfile,
                     :yamlHash, :status, :jobId, :fingerprint, :createdBy, :createdAt, :startedAt,
                     :finishedAt, :recommendation, :appliedCandidate, :appliedAt, :appliedBy,
                     :appliedRev, :appliedFingerprint, :discardedAt, :rev)
                """).param("id", run.id()).param("product", run.product())
                .param("evalFile", run.evalFile()).param("policy", run.policyJson(), Types.CLOB)
                .param("baseline", run.baselineJson(), Types.CLOB)
                .param("baselineRev", run.baselineRankingRev())
                .param("baselineProfile", run.baselineProfileJson(), Types.CLOB)
                .param("yamlHash", run.yamlProfileHash()).param("status", run.status())
                .param("jobId", run.jobId()).param("fingerprint", run.corpusFingerprint())
                .param("createdBy", run.createdBy())
                .param("createdAt", JdbcMapping.timestamp(run.createdAt()), Types.TIMESTAMP)
                .param("startedAt", JdbcMapping.timestamp(run.startedAt()), Types.TIMESTAMP)
                .param("finishedAt", JdbcMapping.timestamp(run.finishedAt()), Types.TIMESTAMP)
                .param("recommendation", run.recommendationCandidateId())
                .param("appliedCandidate", run.appliedCandidateId())
                .param("appliedAt", JdbcMapping.timestamp(run.appliedAt()), Types.TIMESTAMP)
                .param("appliedBy", run.appliedBy()).param("appliedRev", run.appliedRev())
                .param("appliedFingerprint", run.appliedFingerprint())
                .param("discardedAt", JdbcMapping.timestamp(run.discardedAt()), Types.TIMESTAMP)
                .param("rev", run.rev()).update();
    }

    @Override
    @Transactional
    public void updateRun(OptimizerRunRecord run) {
        jdbc.sql("""
                UPDATE optimizer_run
                   SET baseline_json = :baseline, baseline_ranking_rev = :baselineRev,
                       baseline_profile_json = :baselineProfile, yaml_profile_hash = :yamlHash,
                       status = :status, job_id = :jobId, corpus_fingerprint = :fingerprint,
                       started_at = :startedAt, finished_at = :finishedAt,
                       recommendation_candidate_id = :recommendation,
                       applied_candidate_id = :appliedCandidate, applied_at = :appliedAt,
                       applied_by = :appliedBy, applied_rev = :appliedRev,
                       applied_fingerprint = :appliedFingerprint, discarded_at = :discardedAt,
                       rev = :rev
                 WHERE id = :id AND rev = :expectedRev
                """).param("baseline", run.baselineJson(), Types.CLOB)
                .param("baselineRev", run.baselineRankingRev())
                .param("baselineProfile", run.baselineProfileJson(), Types.CLOB)
                .param("yamlHash", run.yamlProfileHash()).param("status", run.status())
                .param("jobId", run.jobId()).param("fingerprint", run.corpusFingerprint())
                .param("startedAt", JdbcMapping.timestamp(run.startedAt()), Types.TIMESTAMP)
                .param("finishedAt", JdbcMapping.timestamp(run.finishedAt()), Types.TIMESTAMP)
                .param("recommendation", run.recommendationCandidateId())
                .param("appliedCandidate", run.appliedCandidateId())
                .param("appliedAt", JdbcMapping.timestamp(run.appliedAt()), Types.TIMESTAMP)
                .param("appliedBy", run.appliedBy()).param("appliedRev", run.appliedRev())
                .param("appliedFingerprint", run.appliedFingerprint())
                .param("discardedAt", JdbcMapping.timestamp(run.discardedAt()), Types.TIMESTAMP)
                .param("rev", run.rev()).param("id", run.id())
                .param("expectedRev", run.rev() - 1).update();
    }

    @Override
    public Optional<OptimizerRunRecord> run(String id) {
        return jdbc.sql("SELECT %s FROM optimizer_run WHERE id = :id".formatted(RUN_COLUMNS))
                .param("id", id).query((rs, rowNum) -> run(rs)).optional();
    }

    @Override
    public List<OptimizerRunRecord> recentRuns(int limit) {
        return jdbc.sql("SELECT %s FROM optimizer_run ORDER BY created_at DESC FETCH FIRST "
                .formatted(RUN_COLUMNS) + Math.max(1, limit) + " ROWS ONLY")
                .query((rs, rowNum) -> run(rs)).list();
    }

    @Override
    @Transactional
    public OptimizerCandidateRecord insertCandidate(OptimizerCandidateRecord candidate) {
        jdbc.sql("""
                INSERT INTO optimizer_candidate
                    (run_id, seq, stage, profile_json, metrics_json, feasible, score, note,
                     captured_at)
                VALUES
                    (:runId, :seq, :stage, :profile, :metrics, :feasible, :score, :note,
                     :capturedAt)
                """).param("runId", candidate.runId()).param("seq", candidate.seq())
                .param("stage", candidate.stage()).param("profile", candidate.profileJson(),
                        Types.CLOB)
                .param("metrics", candidate.metricsJson(), Types.CLOB)
                .param("feasible", candidate.feasible()).param("score", candidate.score())
                .param("note", candidate.note())
                .param("capturedAt", JdbcMapping.timestamp(candidate.capturedAt()), Types.TIMESTAMP)
                .update();
        Long id = jdbc.sql("""
                SELECT id FROM optimizer_candidate
                 WHERE run_id = :runId AND seq = :seq
                """).param("runId", candidate.runId()).param("seq", candidate.seq())
                .query(Long.class).single();
        return new OptimizerCandidateRecord(id, candidate.runId(), candidate.seq(),
                candidate.stage(), candidate.profileJson(), candidate.metricsJson(),
                candidate.feasible(), candidate.score(), candidate.note(),
                candidate.capturedAt());
    }

    @Override
    public List<OptimizerCandidateRecord> candidates(String runId) {
        return jdbc.sql("""
                SELECT id, run_id, seq, stage, profile_json, metrics_json, feasible, score, note,
                       captured_at
                  FROM optimizer_candidate
                 WHERE run_id = :runId
                 ORDER BY seq
                """).param("runId", runId).query((rs, rowNum) -> candidate(rs)).list();
    }

    @Override
    public Optional<OptimizerCandidateRecord> candidate(long id) {
        return jdbc.sql("""
                SELECT id, run_id, seq, stage, profile_json, metrics_json, feasible, score, note,
                       captured_at
                  FROM optimizer_candidate WHERE id = :id
                """).param("id", id).query((rs, rowNum) -> candidate(rs)).optional();
    }

    @Override
    @Transactional
    public int prune(Instant olderThan, int keepPerProduct) {
        List<OptimizerRunRecord> runs = recentRuns(1000);
        Map<String, Integer> counts = new LinkedHashMap<>();
        List<String> delete = new ArrayList<>();
        for (OptimizerRunRecord run : runs) {
            int seen = counts.merge(run.product(), 1, Integer::sum);
            boolean old = run.createdAt() != null && run.createdAt().isBefore(olderThan);
            if (old || seen > Math.max(1, keepPerProduct)) {
                delete.add(run.id());
            }
        }
        for (String id : delete) {
            jdbc.sql("DELETE FROM optimizer_candidate WHERE run_id = :id").param("id", id).update();
            jdbc.sql("DELETE FROM optimizer_run WHERE id = :id").param("id", id).update();
        }
        return delete.size();
    }

    private static final String RUN_COLUMNS = "id, product, eval_file, policy_json, baseline_json, "
            + "baseline_ranking_rev, baseline_profile_json, yaml_profile_hash, status, job_id, "
            + "corpus_fingerprint, created_by, created_at, started_at, finished_at, "
            + "recommendation_candidate_id, applied_candidate_id, applied_at, applied_by, "
            + "applied_rev, applied_fingerprint, discarded_at, rev";

    private static OptimizerRunRecord run(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new OptimizerRunRecord(rs.getString("id"), rs.getString("product"),
                rs.getString("eval_file"), rs.getString("policy_json"),
                rs.getString("baseline_json"), rs.getLong("baseline_ranking_rev"),
                rs.getString("baseline_profile_json"), rs.getString("yaml_profile_hash"),
                rs.getString("status"), rs.getString("job_id"), rs.getString("corpus_fingerprint"),
                rs.getString("created_by"), JdbcMapping.instant(rs, "created_at"),
                JdbcMapping.instant(rs, "started_at"), JdbcMapping.instant(rs, "finished_at"),
                (Long) rs.getObject("recommendation_candidate_id"),
                (Long) rs.getObject("applied_candidate_id"), JdbcMapping.instant(rs, "applied_at"),
                rs.getString("applied_by"), (Long) rs.getObject("applied_rev"),
                rs.getString("applied_fingerprint"), JdbcMapping.instant(rs, "discarded_at"),
                rs.getLong("rev"));
    }

    private static OptimizerCandidateRecord candidate(java.sql.ResultSet rs)
            throws java.sql.SQLException {
        return new OptimizerCandidateRecord(rs.getLong("id"), rs.getString("run_id"),
                rs.getInt("seq"), rs.getString("stage"), rs.getString("profile_json"),
                rs.getString("metrics_json"), rs.getBoolean("feasible"), rs.getDouble("score"),
                rs.getString("note"), JdbcMapping.instant(rs, "captured_at"));
    }
}
