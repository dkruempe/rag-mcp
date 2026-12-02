package io.github.dkruempe.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;

import javax.sql.DataSource;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JdbcChunkRepositoryTest {

    private JdbcChunkRepository chunks;
    private long docId;
    private long sectionId;

    @BeforeEach
    void setUp() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        chunks = new JdbcChunkRepository(jdbc);

        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.IBM_DOCS, "ibm-db2", "https://www.ibm.com/docs/en/db2",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        docId = new JdbcDocumentRepository(jdbc).createPending(new DocumentRecord(0L, sourceId,
                "/docs/topic", "https://www.ibm.com/docs/topic", "Topic", "db2", "11.5", "en",
                "text/html", "IBM_COPYRIGHT", "paper-hash", null, null, null, 1L,
                DocumentStatus.PENDING, now, now));
        new JdbcDocumentRepository(jdbc).replaceContent(docId, "Topic", "db2", "11.5", "en",
                "text/html", "paper-hash", null, null, null, 2L, now);
        sectionId = new JdbcSectionRepository(jdbc).insert(new SectionRecord(0L, docId, null, 0, 1,
                "Db2 > SQL > LOCK TABLE", null, 412, 415));
    }

    @Test
    void persistsAndReadsChunkPageRanges() {
        chunks.insert(chunk(1, 412, 415));
        chunks.insert(chunk(2, null, null));

        List<ChunkRecord> stored = chunks.findByDocId(docId);
        assertThat(stored).hasSize(2);
        assertThat(stored.get(0).pageFrom()).isEqualTo(412);
        assertThat(stored.get(0).pageTo()).isEqualTo(415);
        assertThat(stored.get(1).pageFrom()).isNull();
        assertThat(stored.get(1).pageTo()).isNull();

        ChunkRecord reloaded = chunks.findById(stored.get(0).id()).orElseThrow();
        assertThat(reloaded.pageFrom()).isEqualTo(412);
        assertThat(reloaded.pageTo()).isEqualTo(415);
    }

    @Test
    void indexableChunksCarryPageRanges() {
        chunks.insert(chunk(1, 412, 415));

        List<IndexedChunk> indexable = chunks.findIndexableByDocId(docId);
        assertThat(indexable).hasSize(1);
        assertThat(indexable.get(0).pageFrom()).isEqualTo(412);
        assertThat(indexable.get(0).pageTo()).isEqualTo(415);
    }

    @Test
    void maxPageUsesPageToOrPageFromAndFallsBackToNull() {
        assertThat(chunks.maxPageByDocId(docId)).isNull();

        chunks.insert(chunk(1, 10, 12));
        chunks.insert(chunk(2, 40, null));
        chunks.insert(chunk(3, null, null));

        assertThat(chunks.maxPageByDocId(docId)).isEqualTo(40);
        assertThat(chunks.maxPageByDocId(docId + 1)).isNull();
    }

    @Test
    void lineBoundsReportsMinMaxAndOverlapWithoutLoadingTexts() {
        chunks.insert(chunk(1, null, null));
        chunks.insert(new ChunkRecord(0L, docId, sectionId, 2, "later", 3, "hash-2",
                ChunkKind.PROSE, 20, 22, null, null));

        ChunkRepository.LineBounds all = chunks.lineBounds(docId, 1, 30);
        assertThat(all.minLine()).isEqualTo(10);
        assertThat(all.maxLine()).isEqualTo(22);
        assertThat(all.overlappingChunks()).isEqualTo(2);

        assertThat(chunks.lineBounds(docId, 13, 19).overlappingChunks()).isZero();
        assertThat(chunks.lineBounds(docId, 10, 12).overlappingChunks()).isEqualTo(1);

        ChunkRepository.LineBounds empty = chunks.lineBounds(docId + 99, 1, 30);
        assertThat(empty.minLine()).isZero();
        assertThat(empty.maxLine()).isZero();
        assertThat(empty.overlappingChunks()).isZero();
    }

    @Test
    void countsActiveChunksByKind() {
        chunks.insert(chunk(1, null, null));
        chunks.insert(new ChunkRecord(0L, docId, sectionId, 2, "table", 1,
                "hash-table", ChunkKind.TABLE, 20, 22));
        chunks.insert(new ChunkRecord(0L, docId, sectionId, 3, "code", 1,
                "hash-code", ChunkKind.CODE, 30, 32));

        assertThat(chunks.countByKind())
                .containsEntry(ChunkKind.PROSE, 1L)
                .containsEntry(ChunkKind.TABLE, 1L)
                .containsEntry(ChunkKind.CODE, 1L);
    }

    @Test
    void persistsAndReadsSourceLineRangesAndPresentation() {
        String html = "<pre class=\"source-code\">x</pre>";
        long withPresentation = chunks.insert(new ChunkRecord(0L, docId, sectionId, 1,
                "text with presentation", 3, "hash-p", ChunkKind.PROSE, 10, 12, null, null,
                5, 7, html));
        long plain = chunks.insert(new ChunkRecord(0L, docId, sectionId, 2, "plain", 1,
                "hash-q", ChunkKind.PROSE, 20, 22));

        ChunkRecord reloaded = chunks.findById(withPresentation).orElseThrow();
        assertThat(reloaded.sourceLineStart()).isEqualTo(5);
        assertThat(reloaded.sourceLineEnd()).isEqualTo(7);
        assertThat(reloaded.presentation()).isEqualTo(html);

        ChunkRecord without = chunks.findById(plain).orElseThrow();
        assertThat(without.sourceLineStart()).isNull();
        assertThat(without.sourceLineEnd()).isNull();
        assertThat(without.presentation()).isNull();

        assertThat(chunks.findPresentationsByIds(List.of(withPresentation, plain)))
                .containsOnlyKeys(Long.valueOf(withPresentation))
                .containsEntry(Long.valueOf(withPresentation), html);
    }

    private ChunkRecord chunk(int ordinal, Integer pageFrom, Integer pageTo) {
        return new ChunkRecord(0L, docId, sectionId, ordinal, "LOCK TABLE text " + ordinal, 3,
                "hash-" + ordinal, ChunkKind.PROSE, 10, 12, pageFrom, pageTo);
    }

    private static DataSource memoryDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-chunk-" + System.nanoTime() + ";create=true");
        return dataSource;
    }
}
