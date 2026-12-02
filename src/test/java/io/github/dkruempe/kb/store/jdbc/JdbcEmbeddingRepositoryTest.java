package io.github.dkruempe.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.store.EmbeddingRepository;
import io.github.dkruempe.kb.util.Hashes;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * Orphan GC runs as a single DELETE, so the Derby (default system of record)
 * dialect has to be exercised directly: subquery, CHAR(64) hash comparison and
 * the model-scoped predicate are the risky parts.
 */
class JdbcEmbeddingRepositoryTest {

    private static final String MODEL = "intfloat/multilingual-e5-small";

    private final String bodyHash = Hashes.sha256Hex("body");
    private final String headingHash = Hashes.sha256Hex("heading text");
    private final String orphanHash = Hashes.sha256Hex("no longer chunked");

    private JdbcEmbeddingRepository embeddings;
    private JdbcDocumentRepository documents;
    private long docId;

    @BeforeEach
    void setUp() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-embedding-" + System.nanoTime() + ";create=true");
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        embeddings = new JdbcEmbeddingRepository(jdbc);
        documents = new JdbcDocumentRepository(jdbc);

        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.IBM_DOCS, "ibm-db2", "https://www.ibm.com/docs/en/db2",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-28T00:00:00Z");
        docId = documents.createPending(new DocumentRecord(0L, sourceId,
                "/docs/topic", "https://www.ibm.com/docs/topic", "Topic", "db2", "11.5", "en",
                "text/html", "IBM_COPYRIGHT", "paper-hash", null, null, null, 1L,
                DocumentStatus.PENDING, now, now));
        long sectionId = new JdbcSectionRepository(jdbc).insert(new SectionRecord(0L, docId, null,
                0, 1, "Db2 > SQL > LOCK TABLE", null, 412, 415));
        new JdbcChunkRepository(jdbc).insert(new ChunkRecord(0L, docId, sectionId, 1,
                "LOCK TABLE text", 3, bodyHash, ChunkKind.PROSE, 10, 12, 412, 415));
    }

    @Test
    void deletesOnlyOrphansOfTheGivenModelAndIsIdempotent() {
        float[] vector = {1f, 0f, 0f};
        embeddings.save(bodyHash, MODEL, vector);
        embeddings.save(orphanHash, MODEL, vector);
        embeddings.save(bodyHash, "other", vector);
        // Heading rows are keyed by heading text, not chunk hash; they are never
        // referenced by chunk and must survive a body-model prune.
        embeddings.save(headingHash, MODEL + "#heading", vector);
        embeddings.save(orphanHash, MODEL + "#heading", vector);

        assertThat(embeddings.deleteOrphans(MODEL)).isEqualTo(1);

        assertThat(embeddings.find(bodyHash, MODEL)).isPresent();
        assertThat(embeddings.find(orphanHash, MODEL)).isEmpty();
        assertThat(embeddings.find(bodyHash, "other")).isPresent();
        assertThat(embeddings.find(headingHash, MODEL + "#heading")).isPresent();
        assertThat(embeddings.find(orphanHash, MODEL + "#heading")).isPresent();
        assertThat(embeddings.count(MODEL)).isEqualTo(1);

        assertThat(embeddings.countOrphans(MODEL)).isZero();
        assertThat(embeddings.deleteOrphans(MODEL)).isZero();
        assertThat(embeddings.count(MODEL)).isEqualTo(1);
    }

    @Test
    void countsOnlyModelScopedOrphansWithoutDeletingThem() {
        float[] vector = {1f, 0f, 0f};
        embeddings.save(bodyHash, MODEL, vector);
        embeddings.save(orphanHash, MODEL, vector);
        embeddings.save(orphanHash, "other", vector);
        embeddings.save(orphanHash, MODEL + "#heading", vector);

        assertThat(embeddings.countOrphans(MODEL)).isEqualTo(1);
        // Scoped by model: the other model's copy is also orphaned but not counted.
        assertThat(embeddings.countOrphans("other")).isEqualTo(1);

        // Counting is read-only; a subsequent prune still finds the row.
        assertThat(embeddings.count(MODEL)).isEqualTo(2);
        assertThat(embeddings.deleteOrphans(MODEL)).isEqualTo(1);
    }

    @Test
    void coverageReportsVectorsCoveredChunksAndOrphansTogether() {
        documents.markActive(docId, 2L, Instant.parse("2026-10-28T00:01:00Z"));
        float[] vector = {1f, 0f, 0f};
        embeddings.save(bodyHash, MODEL, vector);
        embeddings.save(orphanHash, MODEL, vector);
        embeddings.save(bodyHash, "other", vector);

        assertThat(embeddings.coverage(MODEL))
                .isEqualTo(new EmbeddingRepository.Coverage(2, 1, 1));
        assertThat(embeddings.coverage("other"))
                .isEqualTo(new EmbeddingRepository.Coverage(1, 1, 0));
    }

    @Test
    void keepsRowsOfModelsThatWereNotRequested() {
        float[] vector = {1f, 0f, 0f};
        embeddings.save(bodyHash, "other", vector);
        embeddings.save(orphanHash, "other", vector);

        assertThat(embeddings.deleteOrphans(MODEL)).isZero();
        assertThat(embeddings.count("other")).isEqualTo(2);
    }
}
