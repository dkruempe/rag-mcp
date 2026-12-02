package io.github.dkruempe.kb.store.jdbc;

import java.sql.Types;
import java.util.List;

import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.store.SectionRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcSectionRepository implements SectionRepository {

    private static final RowMapper<SectionRecord> SECTION_MAPPER = (rs, rowNum) -> new SectionRecord(
            rs.getLong("id"),
            rs.getLong("doc_id"),
            (Long) rs.getObject("parent_id", Long.class),
            rs.getInt("ordinal"),
            rs.getInt("level"),
            rs.getString("heading_path"),
            rs.getString("anchor"),
            (Integer) rs.getObject("page_from", Integer.class),
            (Integer) rs.getObject("page_to", Integer.class));

    private final JdbcClient jdbc;

    public JdbcSectionRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public long insert(SectionRecord section) {
        jdbc.sql("""
                INSERT INTO section (doc_id, parent_id, ordinal, level, heading_path, anchor, page_from, page_to)
                VALUES (:docId, :parentId, :ordinal, :level, :headingPath, :anchor, :pageFrom, :pageTo)
                """)
                .param("docId", section.docId())
                .param("parentId", section.parentId(), Types.BIGINT)
                .param("ordinal", section.ordinal())
                .param("level", section.level())
                .param("headingPath", section.headingPath())
                .param("anchor", section.anchor(), Types.VARCHAR)
                .param("pageFrom", section.pageFrom(), Types.INTEGER)
                .param("pageTo", section.pageTo(), Types.INTEGER)
                .update();
        return jdbc.sql("SELECT id FROM section WHERE doc_id = :docId AND ordinal = :ordinal")
                .param("docId", section.docId())
                .param("ordinal", section.ordinal())
                .query(Long.class)
                .single();
    }

    @Override
    public void deleteByDocId(long docId) {
        jdbc.sql("DELETE FROM section WHERE doc_id = :docId").param("docId", docId).update();
    }

    @Override
    public List<SectionRecord> findByDocId(long docId) {
        return jdbc.sql("SELECT * FROM section WHERE doc_id = :docId ORDER BY ordinal")
                .param("docId", docId)
                .query(SECTION_MAPPER)
                .list();
    }

    @Override
    public long count() {
        Long count = jdbc.sql("SELECT COUNT(*) FROM section").query(Long.class).single();
        return count == null ? 0 : count;
    }
}
