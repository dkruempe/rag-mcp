package io.github.dkruempe.kb.store.jdbc;

import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import io.github.dkruempe.kb.store.RankingProfileConflictException;
import io.github.dkruempe.kb.store.RankingProfileRecord;
import io.github.dkruempe.kb.store.RankingProfileRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcRankingProfileRepository implements RankingProfileRepository {

    private final JdbcClient jdbc;

    public JdbcRankingProfileRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<RankingProfileRecord> find(String product) {
        return jdbc.sql("""
                SELECT product, profile_json, rev, updated_at, updated_by
                  FROM ranking_profile
                 WHERE product = :product
                """)
                .param("product", key(product))
                .query((rs, rowNum) -> new RankingProfileRecord(
                        rs.getString("product"),
                        rs.getString("profile_json"),
                        rs.getLong("rev"),
                        JdbcMapping.instant(rs, "updated_at"),
                        rs.getString("updated_by")))
                .optional();
    }

    @Override
    public List<RankingProfileRecord> findAll() {
        return jdbc.sql("""
                SELECT product, profile_json, rev, updated_at, updated_by
                  FROM ranking_profile
                 ORDER BY product
                """)
                .query((rs, rowNum) -> new RankingProfileRecord(
                        rs.getString("product"),
                        rs.getString("profile_json"),
                        rs.getLong("rev"),
                        JdbcMapping.instant(rs, "updated_at"),
                        rs.getString("updated_by")))
                .list();
    }

    @Override
    @Transactional
    public RankingProfileRecord upsert(String product, String profileJson, long expectedRev,
            String updatedBy) {
        String key = key(product);
        RankingProfileRecord existing = find(key).orElse(null);
        long currentRev = existing == null ? 0L : existing.rev();
        if (currentRev != expectedRev) {
            throw new RankingProfileConflictException(
                    "Ranking profile for " + key + " changed; reload and retry");
        }
        long nextRev = currentRev + 1;
        Instant now = Instant.now();
        if (existing == null) {
            try {
                jdbc.sql("""
                        INSERT INTO ranking_profile
                            (product, profile_json, rev, updated_at, updated_by)
                        VALUES
                            (:product, :profile, :rev, :updatedAt, :updatedBy)
                        """)
                        .param("product", key)
                        .param("profile", profileJson, Types.CLOB)
                        .param("rev", nextRev)
                        .param("updatedAt", JdbcMapping.timestamp(now), Types.TIMESTAMP)
                        .param("updatedBy", updatedBy)
                        .update();
            } catch (DataIntegrityViolationException e) {
                throw new RankingProfileConflictException(
                        "Ranking profile for " + key + " was created concurrently");
            }
        } else {
            int updated = jdbc.sql("""
                    UPDATE ranking_profile
                       SET profile_json = :profile,
                           rev = :rev,
                           updated_at = :updatedAt,
                           updated_by = :updatedBy
                     WHERE product = :product
                       AND rev = :expectedRev
                    """)
                    .param("profile", profileJson, Types.CLOB)
                    .param("rev", nextRev)
                    .param("updatedAt", JdbcMapping.timestamp(now), Types.TIMESTAMP)
                    .param("updatedBy", updatedBy)
                    .param("product", key)
                    .param("expectedRev", expectedRev)
                    .update();
            if (updated == 0) {
                throw new RankingProfileConflictException(
                        "Ranking profile for " + key + " changed; reload and retry");
            }
        }
        return new RankingProfileRecord(key, profileJson, nextRev, now, updatedBy);
    }

    @Override
    @Transactional
    public boolean delete(String product) {
        return jdbc.sql("DELETE FROM ranking_profile WHERE product = :product")
                .param("product", key(product))
                .update() > 0;
    }

    private static String key(String product) {
        if (product == null || product.isBlank()) {
            throw new IllegalArgumentException("Product is required");
        }
        return product.strip().toLowerCase(Locale.ROOT);
    }
}
