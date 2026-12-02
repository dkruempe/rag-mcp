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
import io.github.dkruempe.kb.store.ChunkRepository;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;

/**
 * Cheap H2 smoke test for the JDBC stores: identity keys, the revision
 * sequence, CLOB chunk text and timestamp mapping must behave like Derby.
 */
class H2ChunkRepositoryTest {

    @Test
    void storesAndReadsDocumentsAndChunksOnH2() {
        JdbcDataSource dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:kb-store-" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        new DatabaseBootstrap(dataSource).afterPropertiesSet();

        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        JdbcChunkRepository chunks = new JdbcChunkRepository(jdbc);

        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.IBM_DOCS, "ibm-db2", "https://www.ibm.com/docs/en/db2",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-25T00:00:00Z");
        long docId = documents.createPending(new DocumentRecord(0L, sourceId,
                "/docs/topic", "https://www.ibm.com/docs/topic", "Topic", "db2", "11.5", "en",
                "text/html", "IBM_COPYRIGHT", "paper-hash", null, null, null, 1L,
                DocumentStatus.PENDING, now, now));

        assertThat(documents.nextRev()).isEqualTo(1L);
        assertThat(documents.nextRev()).isEqualTo(2L);
        long sectionId = new JdbcSectionRepository(jdbc).insert(new SectionRecord(0L, docId, null,
                0, 1, "Db2 > SQL > LOCK TABLE", null, 412, 415));

        long chunkId = chunks.insert(new ChunkRecord(0L, docId, sectionId, 1,
                "LOCK TABLE text with an umlaut: Größe", 8, "hash-h2", ChunkKind.PROSE,
                10, 12, 412, 415));

        DocumentRecord document = documents.findById(docId).orElseThrow();
        assertThat(document.title()).isEqualTo("Topic");
        assertThat(document.product()).isEqualTo("db2");

        // lineBounds must behave like Derby: inclusive overlap, NULL aggregates -> 0.
        ChunkRepository.LineBounds bounds = chunks.lineBounds(docId, 10, 12);
        assertThat(bounds.minLine()).isEqualTo(10);
        assertThat(bounds.maxLine()).isEqualTo(12);
        assertThat(bounds.overlappingChunks()).isEqualTo(1);
        assertThat(chunks.lineBounds(docId, 13, 20).overlappingChunks()).isZero();
        ChunkRepository.LineBounds empty = chunks.lineBounds(docId + 99, 1, 5);
        assertThat(empty.minLine()).isZero();
        assertThat(empty.maxLine()).isZero();
        assertThat(empty.overlappingChunks()).isZero();

        ChunkRecord chunk = chunks.findById(chunkId).orElseThrow();
        assertThat(chunk.text()).isEqualTo("LOCK TABLE text with an umlaut: Größe");
        assertThat(chunk.pageFrom()).isEqualTo(412);
        assertThat(chunk.pageTo()).isEqualTo(415);
        assertThat(chunks.findByDocId(docId)).hasSize(1);
        assertThat(chunks.findIndexableByDocId(docId)).hasSize(1);
    }
}
