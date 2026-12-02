package io.github.dkruempe.kb.store.jdbc;

import java.util.Optional;

import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.store.IndexStateRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcIndexStateRepository implements IndexStateRepository {

    private final JdbcClient jdbc;

    public JdbcIndexStateRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public IndexState load() {
        Optional<IndexState> state = jdbc.sql("SELECT * FROM index_state WHERE id = 1")
                .query((rs, rowNum) -> new IndexState(
                        rs.getLong("derby_rev"),
                        rs.getLong("lucene_gen"),
                        rs.getLong("chunk_count"),
                        JdbcMapping.instant(rs, "updated_at")))
                .optional();
        return state.orElse(IndexState.empty());
    }

    @Override
    public void save(IndexState state) {
        int updated = jdbc.sql("""
                UPDATE index_state
                SET derby_rev = :derbyRev, lucene_gen = :luceneGen, chunk_count = :chunkCount,
                    updated_at = :updatedAt
                WHERE id = 1
                """)
                .param("derbyRev", state.derbyRev())
                .param("luceneGen", state.luceneGen())
                .param("chunkCount", state.chunkCount())
                .param("updatedAt", JdbcMapping.timestamp(state.updatedAt()))
                .update();
        if (updated == 0) {
            jdbc.sql("""
                    INSERT INTO index_state (id, derby_rev, lucene_gen, chunk_count, updated_at)
                    VALUES (1, :derbyRev, :luceneGen, :chunkCount, :updatedAt)
                    """)
                    .param("derbyRev", state.derbyRev())
                    .param("luceneGen", state.luceneGen())
                    .param("chunkCount", state.chunkCount())
                    .param("updatedAt", JdbcMapping.timestamp(state.updatedAt()))
                    .update();
        }
    }
}
