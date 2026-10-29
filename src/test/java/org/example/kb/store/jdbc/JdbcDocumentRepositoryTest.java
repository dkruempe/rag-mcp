package org.example.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.example.kb.config.DatabaseBootstrap;
import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.domain.SectionRecord;
import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

class JdbcDocumentRepositoryTest {

    @Test
    void persistsHttpValidatorsOnContentReplace() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.IBM_DOCS, "ibm-db2", "https://www.ibm.com/docs/en/db2",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        long id = documents.createPending(new DocumentRecord(0L, sourceId, "/docs/topic",
                "https://www.ibm.com/docs/topic", "Topic", "db2", "11.5", "en", "text/html",
                "IBM_COPYRIGHT", "old-hash", null, null, null, 1L, DocumentStatus.PENDING,
                now, now));

        documents.replaceContent(id, "Topic", "db2", "11.5", "en", "text/html", "new-hash",
                "\"v2\"", "Fri, 23 Oct 2026 07:28:00 GMT", "raw/new", 2L, now.plusSeconds(60));

        DocumentRecord stored = documents.findById(id).orElseThrow();
        assertThat(stored.contentHash().trim()).isEqualTo("new-hash");
        assertThat(stored.etag()).isEqualTo("\"v2\"");
        assertThat(stored.lastModified()).isEqualTo("Fri, 23 Oct 2026 07:28:00 GMT");
        assertThat(stored.rev()).isEqualTo(2L);
        assertThat(stored.status()).isEqualTo(DocumentStatus.ACTIVE);
    }

    @Test
    void countsChunksPerSourceWithOneGroupedQuery() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long firstSource = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.IBM_DOCS, "ibm-db2", "https://www.ibm.com/docs/en/db2",
                "IBM_COPYRIGHT", "{}", true, null));
        long secondSource = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PDF_DIR, "ibm-zos", "/documents/zos",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        long docId = documents.createPending(document(firstSource, "a.pdf", "Alpha", now));
        long sectionId = new JdbcSectionRepository(jdbc).insert(new SectionRecord(0L, docId, null,
                0, 1, "Db2 > SQL", null, 1, 2));
        JdbcChunkRepository chunks = new JdbcChunkRepository(jdbc);
        chunks.insert(new ChunkRecord(0L, docId, sectionId, 1, "one", 1, "hash-1",
                ChunkKind.PROSE, 1, 1));
        chunks.insert(new ChunkRecord(0L, docId, sectionId, 2, "two", 1, "hash-2",
                ChunkKind.PROSE, 2, 2));

        Map<Long, Long> counts = documents.countChunksBySource();

        assertThat(counts).containsEntry(firstSource, 2L);
        // Sources without chunks are absent, not zero.
        assertThat(counts).doesNotContainKey(secondSource);
    }

    @Test
    void updatesDiscoveryMetadataWithoutTouchingChunks() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PDF_DIR, "ibm-zos", "/documents/zos",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        long id = documents.createPending(document(sourceId, "codes.pdf", "Codes", now));

        documents.updateMetadata(id, "Db2 12 for z/OS Codes", "db2", "12", "en",
                "application/pdf", 7L, now.plusSeconds(60));

        DocumentRecord stored = documents.findById(id).orElseThrow();
        assertThat(stored.title()).isEqualTo("Db2 12 for z/OS Codes");
        assertThat(stored.product()).isEqualTo("db2");
        assertThat(stored.productVersion()).isEqualTo("12");
        assertThat(stored.rev()).isEqualTo(7L);
    }

    @Test
    void disabledDocumentsKeepTheirChunksAndCanBeListedByStatus() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PDF_DIR, "ibm-db2", "/documents/db2",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");
        long activeId = documents.createPending(document(sourceId, "a.pdf", "Alpha", now));
        long otherId = documents.createPending(document(sourceId, "b.pdf", "Beta", now));
        documents.markActive(activeId, 2L, now);
        documents.markActive(otherId, 3L, now);

        documents.markDisabled(activeId, 4L, now.plusSeconds(60));

        DocumentRecord disabled = documents.findById(activeId).orElseThrow();
        assertThat(disabled.status()).isEqualTo(DocumentStatus.DISABLED);
        assertThat(disabled.rev()).isEqualTo(4L);
        assertThat(documents.findRecent("alpha", null, 10))
                .extracting(DocumentRecord::id).containsExactly(activeId);
        assertThat(documents.findRecent(null, DocumentStatus.DISABLED, 10))
                .extracting(DocumentRecord::id).containsExactly(activeId);
        assertThat(documents.findRecent(null, DocumentStatus.ACTIVE, 10))
                .extracting(DocumentRecord::id).containsExactly(otherId);

        documents.markActive(activeId, 5L, now.plusSeconds(120));
        assertThat(documents.findById(activeId).orElseThrow().status())
                .isEqualTo(DocumentStatus.ACTIVE);
    }

    @Test
    void findsDistinctSortedFilterValuesOfActiveDocuments() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PDF_DIR, "filters", "/documents/filters",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");

        active(documents, sourceId, "cics-a.pdf", "cics", "en", "IBM_COPYRIGHT", now);
        active(documents, sourceId, "cics-b.pdf", "cics", "de", "APACHE2", now);
        active(documents, sourceId, "db2.pdf", "db2", "en", "APACHE2", now);
        active(documents, sourceId, "batch.pdf", "spring-batch", "en", "APACHE2", now);

        long disabled = documents.createPending(document(sourceId, "disabled.pdf", "Disabled",
                "zos", "fr", "MIT", now));
        documents.markActive(disabled, 2L, now);
        documents.markDisabled(disabled, 3L, now);
        long deleted = documents.createPending(document(sourceId, "deleted.pdf", "Deleted",
                "cobol", "en", "MIT", now));
        documents.markActive(deleted, 4L, now);
        documents.markDeleted(deleted, 5L, now);
        long blank = documents.createPending(document(sourceId, "blank.pdf", "Blank",
                null, "  ", "", now));
        documents.markActive(blank, 6L, now);

        assertThat(documents.findDistinctProducts()).containsExactly("cics", "db2", "spring-batch");
        assertThat(documents.findDistinctLanguages()).containsExactly("de", "en");
        assertThat(documents.findDistinctLicenseTags())
                .containsExactly("APACHE2", "IBM_COPYRIGHT");
    }

    @Test
    void groupsDistinctActiveProductVersionsBySource() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        JdbcSourceRepository sources = new JdbcSourceRepository(jdbc);
        long db2 = sources.upsert(new SourceRecord(0L, SourceKind.PDF_DIR, "ibm-db2",
                "/documents/db2", "IBM_COPYRIGHT", "{}", true, null));
        long batch = sources.upsert(new SourceRecord(0L, SourceKind.GIT_REPO, "spring-batch-docs",
                "https://example.org/spring-batch.git", "APACHE2", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");

        activeVersion(documents, db2, "db2-115.pdf", "11.5", now);
        activeVersion(documents, db2, "db2-12.pdf", "12", now);
        activeVersion(documents, db2, "db2-12-codes.pdf", "12", now);
        activeVersion(documents, db2, "db2-blank.pdf", "  ", now);
        long disabled = documents.createPending(versionedDocument(db2, "db2-13.pdf", "13", now));
        documents.markActive(disabled, 2L, now);
        documents.markDisabled(disabled, 3L, now);
        activeVersion(documents, batch, "spring-batch.adoc", "6.0", now);
        long unversioned = documents.createPending(
                versionedDocument(batch, "spring-batch-null.adoc", null, now));
        documents.markActive(unversioned, 4L, now);

        assertThat(documents.findVersionsBySource()).containsExactlyInAnyOrderEntriesOf(
                Map.of(db2, List.of("11.5", "12"), batch, List.of("6.0")));

        assertThat(documents.attachVersions(sources.findAllSummaries()))
                .extracting(org.example.kb.domain.SourceSummary::name,
                        org.example.kb.domain.SourceSummary::versions)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("ibm-db2", List.of("11.5", "12")),
                        org.assertj.core.groups.Tuple.tuple("spring-batch-docs", List.of("6.0")));
    }

    private static void activeVersion(JdbcDocumentRepository documents, long sourceId,
            String externalId, String productVersion, Instant now) {
        long id = documents.createPending(
                versionedDocument(sourceId, externalId, productVersion, now));
        documents.markActive(id, 2L, now);
    }

    private static DocumentRecord versionedDocument(long sourceId, String externalId,
            String productVersion, Instant now) {
        return new DocumentRecord(0L, sourceId, externalId, "file:/docs/" + externalId,
                externalId, "db2", productVersion, "en", "application/pdf", "IBM_COPYRIGHT",
                "hash", null, null, null, 1L, DocumentStatus.PENDING, now, now);
    }

    private static void active(JdbcDocumentRepository documents, long sourceId, String externalId,
            String product, String lang, String licenseTag, Instant now) {
        long id = documents.createPending(document(sourceId, externalId, externalId, product, lang,
                licenseTag, now));
        documents.markActive(id, 2L, now);
    }

    private static DocumentRecord document(long sourceId, String externalId, String title,
            Instant now) {
        return document(sourceId, externalId, title, "db2", "en", "IBM_COPYRIGHT", now);
    }

    private static DocumentRecord document(long sourceId, String externalId, String title,
            String product, String lang, String licenseTag, Instant now) {
        return new DocumentRecord(0L, sourceId, externalId, "file:/docs/" + externalId, title,
                product, "11.5", lang, "application/pdf", licenseTag, "hash",
                null, null, null, 1L, DocumentStatus.PENDING, now, now);
    }

    private static DataSource memoryDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-document-" + System.nanoTime() + ";create=true");
        return dataSource;
    }
}
