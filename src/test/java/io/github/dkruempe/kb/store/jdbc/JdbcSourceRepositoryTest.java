package io.github.dkruempe.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.List;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JdbcSourceRepositoryTest {

    @Test
    void insertsAndFindsByName() {
        JdbcClient jdbc = database();
        JdbcSourceRepository sources = new JdbcSourceRepository(jdbc);

        long id = sources.upsert(source(SourceKind.PDF_DIR, "docs", "/docs"));

        assertThat(id).isPositive();
        SourceRecord stored = sources.findByName("docs").orElseThrow();
        assertThat(stored.id()).isEqualTo(id);
        assertThat(stored.kind()).isEqualTo(SourceKind.PDF_DIR);
        assertThat(stored.baseUri()).isEqualTo("/docs");
        assertThat(sources.findByName("missing")).isEmpty();
    }

    @Test
    void sameKindUpsertIsIdempotent() {
        JdbcClient jdbc = database();
        JdbcSourceRepository sources = new JdbcSourceRepository(jdbc);

        long first = sources.upsert(source(SourceKind.PDF_DIR, "docs", "/old"));
        long second = sources.upsert(source(SourceKind.PDF_DIR, "docs", "/new"));

        assertThat(second).isEqualTo(first);
        assertThat(sources.count()).isEqualTo(1);
        assertThat(sources.findByKindAndName(SourceKind.PDF_DIR, "docs").orElseThrow().baseUri())
                .isEqualTo("/new");
    }

    @Test
    void rejectsInsertWithANameThatAnotherKindAlreadyUses() {
        JdbcClient jdbc = database();
        JdbcSourceRepository sources = new JdbcSourceRepository(jdbc);
        sources.upsert(source(SourceKind.PDF_DIR, "docs", "/docs"));

        assertThatThrownBy(() -> sources.upsert(source(SourceKind.HTML_DIR, "docs", "/html")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Source name 'docs' is already used by kind")
                .hasMessageContaining("PDF_DIR");
        assertThat(sources.count()).isEqualTo(1);
    }

    @Test
    void findsAllRowsWithTheSameNameAndTheKindNamePair() {
        JdbcClient jdbc = database();
        JdbcSourceRepository sources = new JdbcSourceRepository(jdbc);
        sources.upsert(source(SourceKind.PDF_DIR, "docs", "/docs"));
        sources.upsert(source(SourceKind.PDF_DIR, "other", "/other"));

        List<SourceRecord> byName = sources.findAllByName("docs");

        assertThat(byName).extracting(SourceRecord::name).containsExactly("docs");
        assertThat(sources.findAllByName("missing")).isEmpty();
        assertThat(sources.findByKindAndName(SourceKind.PDF_DIR, "docs")).isPresent();
        assertThat(sources.findByKindAndName(SourceKind.HTML_DIR, "docs")).isEmpty();
    }

    @Test
    void findByNameReportsLegacyDuplicateNamesWithTheRunbookAnchor() {
        JdbcClient jdbc = database();
        JdbcSourceRepository sources = new JdbcSourceRepository(jdbc);
        jdbc.sql("""
                INSERT INTO source (kind, name, base_uri, license_tag, config_json, enabled, last_sync_at)
                VALUES (:kind, :name, :baseUri, :licenseTag, :configJson, :enabled, NULL)
                """)
                .param("kind", SourceKind.PDF_DIR.name())
                .param("name", "docs")
                .param("baseUri", "/docs")
                .param("licenseTag", "COMPANY_INTERNAL")
                .param("configJson", "{}")
                .param("enabled", true)
                .update();
        jdbc.sql("""
                INSERT INTO source (kind, name, base_uri, license_tag, config_json, enabled, last_sync_at)
                VALUES (:kind, :name, :baseUri, :licenseTag, :configJson, :enabled, NULL)
                """)
                .param("kind", SourceKind.HTML_DIR.name())
                .param("name", "docs")
                .param("baseUri", "/html")
                .param("licenseTag", "COMPANY_INTERNAL")
                .param("configJson", "{}")
                .param("enabled", true)
                .update();
        List<Long> ids = jdbc.sql("SELECT id FROM source WHERE name = :name ORDER BY id")
                .param("name", "docs")
                .query(Long.class)
                .list();
        String expectedIds = ids.stream().map(String::valueOf).collect(Collectors.joining(", "));

        assertThatThrownBy(() -> sources.findByName("docs"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Source name 'docs' is not unique")
                .hasMessageContaining("ids " + expectedIds)
                .hasMessageContaining("docs/OPERATIONS.md#quellen-name-bereinigen");
    }

    private static JdbcClient database() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        return JdbcClient.create(dataSource);
    }

    private static SourceRecord source(SourceKind kind, String name, String baseUri) {
        return new SourceRecord(0L, kind, name, baseUri, "COMPANY_INTERNAL", "{}", true, null);
    }

    private static DataSource memoryDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-source-" + System.nanoTime() + ";create=true");
        return dataSource;
    }
}
