package org.example.kb.store.jdbc;

import java.sql.Types;
import java.util.List;
import java.util.Optional;

import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.IndexedChunk;
import org.example.kb.store.ChunkRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcChunkRepository implements ChunkRepository {

    private static final RowMapper<ChunkRecord> CHUNK_MAPPER = (rs, rowNum) -> new ChunkRecord(
            rs.getLong("id"),
            rs.getLong("doc_id"),
            (Long) rs.getObject("section_id", Long.class),
            rs.getInt("ordinal"),
            rs.getString("text"),
            rs.getInt("token_count"),
            rs.getString("chunk_hash"),
            ChunkKind.valueOf(rs.getString("kind")),
            rs.getInt("line_start"),
            rs.getInt("line_end"),
            (Integer) rs.getObject("page_from", Integer.class),
            (Integer) rs.getObject("page_to", Integer.class));

    private static final String INDEXABLE_SELECT = """
            SELECT c.id AS chunk_id, c.chunk_hash, c.doc_id, d.uri, d.title, s.heading_path, c.text AS body,
                   d.product, d.product_ver, src.kind AS source_kind, d.license_tag, d.lang,
                   c.ordinal, c.kind, s.ordinal AS section_ordinal,
                   c.line_start, c.line_end, c.page_from, c.page_to
            FROM chunk c
            JOIN document d ON d.id = c.doc_id
            JOIN source src ON src.id = d.source_id
            LEFT JOIN section s ON s.id = c.section_id
            """;

    private static final RowMapper<IndexedChunk> INDEXED_CHUNK_MAPPER = (rs, rowNum) -> new IndexedChunk(
            rs.getLong("chunk_id"),
            rs.getString("chunk_hash"),
            rs.getLong("doc_id"),
            rs.getString("uri"),
            rs.getString("title"),
            rs.getString("heading_path") == null ? "" : rs.getString("heading_path"),
            rs.getString("body"),
            rs.getString("product"),
            rs.getString("product_ver"),
            rs.getString("source_kind"),
            rs.getString("license_tag"),
            rs.getString("lang"),
            rs.getInt("ordinal"),
            rs.getInt("line_start"),
            rs.getInt("line_end"),
            null,
            null,
            (Integer) rs.getObject("page_from", Integer.class),
            (Integer) rs.getObject("page_to", Integer.class),
            chunkKindOrNull(rs.getString("kind")),
            (Integer) rs.getObject("section_ordinal", Integer.class));

    private final JdbcClient jdbc;

    public JdbcChunkRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** Legacy rows predate the {@code kind} column; treat them as unknown, not PROSE. */
    private static ChunkKind chunkKindOrNull(String value) {
        return value == null || value.isBlank() ? null : ChunkKind.valueOf(value);
    }

    @Override
    public long insert(ChunkRecord chunk) {
        jdbc.sql("""
                INSERT INTO chunk (doc_id, section_id, ordinal, text, token_count, chunk_hash, kind,
                                   line_start, line_end, page_from, page_to)
                VALUES (:docId, :sectionId, :ordinal, :text, :tokenCount, :chunkHash, :kind,
                        :lineStart, :lineEnd, :pageFrom, :pageTo)
                """)
                .param("docId", chunk.docId())
                .param("sectionId", chunk.sectionId(), Types.BIGINT)
                .param("ordinal", chunk.ordinal())
                .param("text", chunk.text())
                .param("tokenCount", chunk.tokenCount())
                .param("chunkHash", chunk.chunkHash())
                .param("kind", chunk.kind().name())
                .param("lineStart", chunk.lineStart())
                .param("lineEnd", chunk.lineEnd())
                .param("pageFrom", chunk.pageFrom(), Types.INTEGER)
                .param("pageTo", chunk.pageTo(), Types.INTEGER)
                .update();
        return jdbc.sql("SELECT id FROM chunk WHERE doc_id = :docId AND ordinal = :ordinal")
                .param("docId", chunk.docId())
                .param("ordinal", chunk.ordinal())
                .query(Long.class)
                .single();
    }

    @Override
    public void deleteByDocId(long docId) {
        jdbc.sql("DELETE FROM chunk WHERE doc_id = :docId").param("docId", docId).update();
    }

    @Override
    public List<ChunkRecord> findByDocId(long docId) {
        return jdbc.sql("SELECT * FROM chunk WHERE doc_id = :docId ORDER BY ordinal")
                .param("docId", docId)
                .query(CHUNK_MAPPER)
                .list();
    }

    @Override
    public Optional<ChunkRecord> findById(long id) {
        return jdbc.sql("SELECT * FROM chunk WHERE id = :id")
                .param("id", id)
                .query(CHUNK_MAPPER)
                .optional();
    }

    @Override
    public List<IndexedChunk> findIndexableByDocId(long docId) {
        return jdbc.sql(INDEXABLE_SELECT + " WHERE c.doc_id = :docId ORDER BY c.ordinal")
                .param("docId", docId)
                .query(INDEXED_CHUNK_MAPPER)
                .list();
    }

    @Override
    public ChunkRepository.LineBounds lineBounds(long docId, int from, int to) {
        // Two cheap aggregate queries instead of one portable scalar-subquery
        // SELECT: Derby needs a FROM clause for that form, H2 does not.
        return jdbc.sql("""
                SELECT MIN(line_start) AS min_line, MAX(line_end) AS max_line
                FROM chunk WHERE doc_id = :doc
                """)
                .param("doc", docId)
                .query((rs, rowNum) -> {
                    int min = rs.getInt("min_line");
                    int max = rs.getInt("max_line");
                    long overlaps = jdbc.sql("""
                            SELECT COUNT(*) FROM chunk
                            WHERE doc_id = :doc AND line_start <= :to AND line_end >= :from
                            """)
                            .param("doc", docId)
                            .param("from", from)
                            .param("to", to)
                            .query(Long.class)
                            .single();
                    return new ChunkRepository.LineBounds(min, max, overlaps);
                })
                .single();
    }

    @Override
    public long countByDocId(long docId) {
        Long count = jdbc.sql("SELECT COUNT(*) FROM chunk WHERE doc_id = :docId")
                .param("docId", docId)
                .query(Long.class)
                .single();
        return count == null ? 0 : count;
    }

    @Override
    public Integer maxPageByDocId(long docId) {
        return jdbc.sql("""
                SELECT MAX(COALESCE(page_to, page_from)) FROM chunk WHERE doc_id = :docId
                """)
                .param("docId", docId)
                .query(Integer.class)
                .optional()
                .orElse(null);
    }

    @Override
    public List<IndexedChunk> findIndexableAfter(long afterChunkId, int limit) {
        return jdbc.sql(INDEXABLE_SELECT
                + " WHERE c.id > :afterId AND d.status = 'ACTIVE'"
                + " ORDER BY c.id FETCH FIRST " + Math.max(1, limit) + " ROWS ONLY")
                .param("afterId", afterChunkId)
                .query(INDEXED_CHUNK_MAPPER)
                .list();
    }

    @Override
    public long count() {
        Long count = jdbc.sql("SELECT COUNT(*) FROM chunk").query(Long.class).single();
        return count == null ? 0 : count;
    }

    @Override
    public long countActive() {
        Long count = jdbc.sql("""
                SELECT COUNT(*) FROM chunk c
                JOIN document d ON d.id = c.doc_id
                WHERE d.status = 'ACTIVE'
                """).query(Long.class).single();
        return count == null ? 0 : count;
    }
}
