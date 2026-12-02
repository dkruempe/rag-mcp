package io.github.dkruempe.kb.store.jdbc;

import java.sql.Types;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.store.SourceRepository;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcSourceRepository implements SourceRepository {

    private static final RowMapper<SourceRecord> SOURCE_MAPPER = (rs, rowNum) -> new SourceRecord(
            rs.getLong("id"),
            SourceKind.valueOf(rs.getString("kind")),
            rs.getString("name"),
            rs.getString("base_uri"),
            rs.getString("license_tag"),
            rs.getString("config_json"),
            rs.getBoolean("enabled"),
            JdbcMapping.instant(rs, "last_sync_at"));

    private static final RowMapper<SourceSummary> SUMMARY_MAPPER = (rs, rowNum) -> new SourceSummary(
            rs.getLong("id"),
            SourceKind.valueOf(rs.getString("kind")),
            rs.getString("name"),
            rs.getString("base_uri"),
            rs.getString("license_tag"),
            rs.getBoolean("enabled"),
            JdbcMapping.instant(rs, "last_sync_at"),
            rs.getLong("document_count"));

    private final JdbcClient jdbc;

    public JdbcSourceRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public List<SourceRecord> findAll() {
        return jdbc.sql("SELECT * FROM source ORDER BY name").query(SOURCE_MAPPER).list();
    }

    @Override
    public List<SourceRecord> findEnabled() {
        return jdbc.sql("SELECT * FROM source WHERE enabled = TRUE ORDER BY name").query(SOURCE_MAPPER).list();
    }

    @Override
    public List<SourceSummary> findAllSummaries() {
        return jdbc.sql("""
                SELECT s.id, s.kind, s.name, s.base_uri, s.license_tag, s.enabled, s.last_sync_at,
                       COUNT(d.id) AS document_count
                FROM source s LEFT JOIN document d ON d.source_id = s.id
                GROUP BY s.id, s.kind, s.name, s.base_uri, s.license_tag, s.enabled, s.last_sync_at
                ORDER BY s.name
                """).query(SUMMARY_MAPPER).list();
    }

    @Override
    public Optional<SourceRecord> findById(long id) {
        return jdbc.sql("SELECT * FROM source WHERE id = :id")
                .param("id", id)
                .query(SOURCE_MAPPER)
                .optional();
    }

    @Override
    public Optional<SourceRecord> findByName(String name) {
        try {
            return jdbc.sql("SELECT * FROM source WHERE name = :name")
                    .param("name", name)
                    .query(SOURCE_MAPPER)
                    .optional();
        } catch (DataAccessException e) {
            IncorrectResultSizeDataAccessException ambiguous = findIncorrectResultSize(e);
            if (ambiguous == null) {
                throw e;
            }
            throw new IllegalStateException(duplicateNameMessage(name), ambiguous);
        }
    }

    @Override
    public List<SourceRecord> findAllByName(String name) {
        return jdbc.sql("SELECT * FROM source WHERE name = :name ORDER BY id")
                .param("name", name)
                .query(SOURCE_MAPPER)
                .list();
    }

    @Override
    public Optional<SourceRecord> findByKindAndName(SourceKind kind, String name) {
        return jdbc.sql("SELECT * FROM source WHERE kind = :kind AND name = :name")
                .param("kind", kind.name())
                .param("name", name)
                .query(SOURCE_MAPPER)
                .optional();
    }

    @Override
    public long upsert(SourceRecord source) {
        Optional<SourceRecord> existing = findByKindAndName(source.kind(), source.name());
        if (existing.isPresent()) {
            jdbc.sql("""
                    UPDATE source
                    SET base_uri = :baseUri, license_tag = :licenseTag,
                        config_json = :configJson, enabled = :enabled
                    WHERE id = :id
                    """)
                    .param("baseUri", source.baseUri(), Types.VARCHAR)
                    .param("licenseTag", source.licenseTag())
                    .param("configJson", source.configJson(), Types.CLOB)
                    .param("enabled", source.enabled())
                    .param("id", existing.get().id())
                    .update();
            return existing.get().id();
        }
        List<SourceRecord> sameName = findAllByName(source.name());
        if (!sameName.isEmpty()) {
            String kinds = sameName.stream()
                    .map(row -> row.kind().name())
                    .distinct()
                    .sorted()
                    .collect(Collectors.joining(", "));
            throw new IllegalArgumentException(
                    "Source name '" + source.name() + "' is already used by kind " + kinds);
        }
        jdbc.sql("""
                INSERT INTO source (kind, name, base_uri, license_tag, config_json, enabled, last_sync_at)
                VALUES (:kind, :name, :baseUri, :licenseTag, :configJson, :enabled, :lastSyncAt)
                """)
                .param("kind", source.kind().name())
                .param("name", source.name())
                .param("baseUri", source.baseUri(), Types.VARCHAR)
                .param("licenseTag", source.licenseTag())
                .param("configJson", source.configJson(), Types.CLOB)
                .param("enabled", source.enabled())
                .param("lastSyncAt", JdbcMapping.timestamp(source.lastSyncAt()), Types.TIMESTAMP)
                .update();
        return jdbc.sql("SELECT id FROM source WHERE kind = :kind AND name = :name")
                .param("kind", source.kind().name())
                .param("name", source.name())
                .query(Long.class)
                .single();
    }

    @Override
    public void touchSync(long id, Instant at) {
        jdbc.sql("UPDATE source SET last_sync_at = :at WHERE id = :id")
                .param("at", JdbcMapping.timestamp(at))
                .param("id", id)
                .update();
    }

    @Override
    public long count() {
        Long count = jdbc.sql("SELECT COUNT(*) FROM source").query(Long.class).single();
        return count == null ? 0 : count;
    }

    private String duplicateNameMessage(String name) {
        List<Long> ids = jdbc.sql("SELECT id FROM source WHERE name = :name ORDER BY id")
                .param("name", name)
                .query(Long.class)
                .list();
        String idList = ids.stream().map(String::valueOf).collect(Collectors.joining(", "));
        return "Source name '" + name + "' is not unique (ids " + idList
                + "); see docs/OPERATIONS.md#quellen-name-bereinigen";
    }

    private static IncorrectResultSizeDataAccessException findIncorrectResultSize(Throwable error) {
        Throwable current = error;
        while (current != null) {
            if (current instanceof IncorrectResultSizeDataAccessException incorrect) {
                return incorrect;
            }
            current = current.getCause();
        }
        return null;
    }
}
