package io.github.dkruempe.kb.store.jdbc;

import java.time.Instant;
import java.util.Optional;

import io.github.dkruempe.kb.embed.VectorCodec;
import io.github.dkruempe.kb.store.EmbeddingRepository;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcEmbeddingRepository implements EmbeddingRepository {

    private final JdbcClient jdbc;

    public JdbcEmbeddingRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<float[]> find(String chunkHash, String model) {
        return jdbc.sql("SELECT dim, vector FROM embedding WHERE chunk_hash = :hash AND model = :model")
                .param("hash", chunkHash)
                .param("model", model)
                .query((rs, rowNum) -> VectorCodec.decode(rs.getBytes("vector"), rs.getInt("dim")))
                .optional();
    }

    @Override
    public void save(String chunkHash, String model, float[] vector) {
        byte[] bytes = VectorCodec.encode(vector);
        int updated = jdbc.sql("""
                UPDATE embedding SET dim = :dim, vector = :vector, created_at = :createdAt
                WHERE chunk_hash = :hash AND model = :model
                """)
                .param("dim", vector.length)
                .param("vector", bytes)
                .param("createdAt", JdbcMapping.timestamp(Instant.now()))
                .param("hash", chunkHash)
                .param("model", model)
                .update();
        if (updated > 0) {
            return;
        }
        try {
            jdbc.sql("""
                    INSERT INTO embedding (chunk_hash, model, dim, vector, created_at)
                    VALUES (:hash, :model, :dim, :vector, :createdAt)
                    """)
                    .param("hash", chunkHash)
                    .param("model", model)
                    .param("dim", vector.length)
                    .param("vector", bytes)
                    .param("createdAt", JdbcMapping.timestamp(Instant.now()))
                    .update();
        } catch (DuplicateKeyException e) {
            // Concurrent embed of the same chunk: the other writer won, which is fine.
            jdbc.sql("""
                    UPDATE embedding SET dim = :dim, vector = :vector, created_at = :createdAt
                    WHERE chunk_hash = :hash AND model = :model
                    """)
                    .param("dim", vector.length)
                    .param("vector", bytes)
                    .param("createdAt", JdbcMapping.timestamp(Instant.now()))
                    .param("hash", chunkHash)
                    .param("model", model)
                    .update();
        }
    }

    @Override
    public long count(String model) {
        Long count = jdbc.sql("SELECT COUNT(*) FROM embedding WHERE model = :model")
                .param("model", model)
                .query(Long.class)
                .single();
        return count == null ? 0 : count;
    }

    @Override
    public int deleteOrphans(String model) {
        // Set-based delete: one statement, idempotent, scoped to this model.
        // chunk.chunk_hash is NOT NULL and indexed, so NOT IN cannot be poisoned
        // by a NULL and the subquery stays index-backed.
        return jdbc.sql("""
                DELETE FROM embedding
                WHERE model = :model
                  AND chunk_hash NOT IN (SELECT chunk_hash FROM chunk)
                """)
                .param("model", model)
                .update();
    }

    @Override
    public Coverage coverage(String model) {
        return jdbc.sql("""
                SELECT
                  (SELECT COUNT(*) FROM embedding WHERE model = :model) AS vectors,
                  (SELECT COUNT(*) FROM chunk c
                     JOIN document d ON d.id = c.doc_id
                    WHERE d.status = 'ACTIVE'
                      AND EXISTS (SELECT 1 FROM embedding e
                                   WHERE e.chunk_hash = c.chunk_hash
                                     AND e.model = :model)) AS covered,
                  (SELECT COUNT(*) FROM embedding e
                    WHERE e.model = :model
                      AND NOT EXISTS (SELECT 1 FROM chunk c
                                       WHERE c.chunk_hash = e.chunk_hash)) AS orphans
                FROM (VALUES (1)) AS t (x)
                """)
                .param("model", model)
                .query((rs, rowNum) -> new Coverage(
                        rs.getLong("vectors"), rs.getLong("covered"), rs.getLong("orphans")))
                .single();
    }

    @Override
    public long countOrphans(String model) {
        Long count = jdbc.sql("""
                SELECT COUNT(*) FROM embedding e
                WHERE e.model = :model
                  AND NOT EXISTS (SELECT 1 FROM chunk c WHERE c.chunk_hash = e.chunk_hash)
                """)
                .param("model", model)
                .query(Long.class)
                .single();
        return count == null ? 0 : count;
    }

    @Override
    public long countCovered(String model) {
        Long count = jdbc.sql("""
                SELECT COUNT(*) FROM chunk c
                JOIN document d ON d.id = c.doc_id
                WHERE d.status = 'ACTIVE'
                  AND EXISTS (SELECT 1 FROM embedding e
                               WHERE e.chunk_hash = c.chunk_hash AND e.model = :model)
                """)
                .param("model", model)
                .query(Long.class)
                .single();
        return count == null ? 0 : count;
    }
}
