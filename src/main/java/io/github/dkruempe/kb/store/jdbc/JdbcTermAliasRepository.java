package io.github.dkruempe.kb.store.jdbc;

import java.util.List;

import io.github.dkruempe.kb.domain.TermAlias;
import io.github.dkruempe.kb.store.TermAliasRepository;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcTermAliasRepository implements TermAliasRepository {

    private final JdbcClient jdbc;

    public JdbcTermAliasRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<TermAlias> findAll() {
        return jdbc.sql("SELECT term_de, term_en, product FROM term_alias")
                .query((rs, rowNum) -> new TermAlias(
                        rs.getString("term_de"),
                        rs.getString("term_en"),
                        rs.getString("product")))
                .list();
    }
}
