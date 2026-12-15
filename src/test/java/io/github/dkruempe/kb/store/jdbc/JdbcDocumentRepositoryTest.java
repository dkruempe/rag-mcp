package io.github.dkruempe.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.DuplicateDocument;
import io.github.dkruempe.kb.domain.DuplicateTitleGroup;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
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
    void persistsAndReadsPageCountAndOutline() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PDF_DIR, "ibm-pdf", "file:///pdfs", "IBM_COPYRIGHT", "{}", true,
                null));
        Instant now = Instant.parse("2026-12-14T00:00:00Z");
        long id = documents.createPending(new DocumentRecord(0L, sourceId, "manual.pdf",
                "file:///manual.pdf", "Manual", "db2-zos", "12", "en", "application/pdf",
                "IBM_COPYRIGHT", "hash-1", null, null, "raw/ab/cdef", 1L,
                DocumentStatus.PENDING, now, now));

        documents.updatePageInfo(id, 1414, List.of(
                new io.github.dkruempe.kb.domain.DocumentOutlineEntry(0, 1, "Chapter", 3),
                new io.github.dkruempe.kb.domain.DocumentOutlineEntry(1, 2, "Section", 5)));

        DocumentRepository.PageInfo info = documents.findPageInfo(id);
        assertThat(info.pageCount()).isEqualTo(1414);
        assertThat(info.outline()).hasSize(2);
        assertThat(info.outline().get(1).title()).isEqualTo("Section");
        assertThat(info.outline().get(1).page()).isEqualTo(5);

        // Replacement is per document, not additive.
        documents.updatePageInfo(id, 10, List.of());
        assertThat(documents.findPageInfo(id).outline()).isEmpty();
        assertThat(documents.findPageInfo(id).pageCount()).isEqualTo(10);
    }

    @Test
    void exactContentGroupsAndReferencedRawPathsAreQueryable() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PUBLIC_WEB, "web", "https://example.test", "TEST", "{}", true,
                null));
        Instant now = Instant.parse("2026-12-14T00:00:00Z");
        long first = documents.createPending(new DocumentRecord(0L, sourceId, "a",
                "https://example.test/a", "A", "demo", "1", "en", "text/html", "TEST",
                "same-hash", null, null, "aa/one", 1L, DocumentStatus.PENDING, now, now));
        long second = documents.createPending(new DocumentRecord(0L, sourceId, "b",
                "https://example.test/b", "B", "demo", "1", "en", "text/html", "TEST",
                "same-hash", null, null, "bb/two", 2L, DocumentStatus.PENDING, now, now));
        documents.replaceContent(first, "A", "demo", "1", "en", "text/html", "same-hash",
                null, null, "aa/one", 2L, now);
        documents.replaceContent(second, "B", "demo", "1", "en", "text/html", "same-hash",
                null, null, "bb/two", 3L, now);

        assertThat(documents.findDuplicateContentGroups()).singleElement()
                .satisfies(group -> assertThat(group.documents()).hasSize(2));
        assertThat(documents.referencedRawPaths()).containsExactlyInAnyOrder("aa/one",
                "bb/two");
        assertThat(first).isPositive();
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
                .extracting(io.github.dkruempe.kb.domain.SourceSummary::name,
                        io.github.dkruempe.kb.domain.SourceSummary::versions)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("ibm-db2", List.of("11.5", "12")),
                        org.assertj.core.groups.Tuple.tuple("spring-batch-docs", List.of("6.0")));
    }

    @Test
    void listsPagedDocumentSummariesWithChunkCounts() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PDF_DIR, "ibm-db2", "/documents/db2",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");

        long alpha = activeTitled(documents, sourceId, "alpha.pdf", "Alpha", "db2-zos", "en", now);
        long beta = activeTitled(documents, sourceId, "beta.pdf", "Beta", "db2-luw", "de", now);
        long gamma = activeTitled(documents, sourceId, "gamma.pdf", "Gamma", "cics", "en", now);
        addChunks(jdbc, alpha, 2);
        addChunks(jdbc, gamma, 1);

        List<io.github.dkruempe.kb.domain.DocumentSummary> first = documents.findSummaries(
                null, List.of(), null, DocumentStatus.ACTIVE, 2, 0);

        assertThat(first).extracting(io.github.dkruempe.kb.domain.DocumentSummary::title)
                .containsExactly("Alpha", "Beta");
        assertThat(first.get(0).chunks()).isEqualTo(2L);
        assertThat(first.get(0).source()).isEqualTo("ibm-db2");
        assertThat(first.get(0).product()).isEqualTo("db2-zos");
        assertThat(first.get(0).productVersion()).isEqualTo("11.5");
        // LEFT JOIN: a document without chunks is listed with zero, not dropped.
        assertThat(first.get(1).id()).isEqualTo(beta);
        assertThat(first.get(1).chunks()).isZero();
        assertThat(documents.countSummaries(null, List.of(), null, DocumentStatus.ACTIVE))
                .isEqualTo(3);

        List<io.github.dkruempe.kb.domain.DocumentSummary> second = documents.findSummaries(
                null, List.of(), null, DocumentStatus.ACTIVE, 2, 2);
        assertThat(second).extracting(io.github.dkruempe.kb.domain.DocumentSummary::id)
                .containsExactly(gamma);
        assertThat(second.get(0).chunks()).isEqualTo(1L);
        assertThat(documents.findSummaries(null, List.of(), null, DocumentStatus.ACTIVE, 2, 99))
                .isEmpty();
    }

    @Test
    void filtersSummariesBySourceProductLanguageAndStatus() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        JdbcSourceRepository sources = new JdbcSourceRepository(jdbc);
        long db2 = sources.upsert(new SourceRecord(0L, SourceKind.PDF_DIR, "ibm-db2",
                "/documents/db2", "IBM_COPYRIGHT", "{}", true, null));
        long cics = sources.upsert(new SourceRecord(0L, SourceKind.PDF_DIR, "ibm-cics",
                "/documents/cics", "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");

        long luw = activeTitled(documents, db2, "luw.pdf", "Db2 LUW", "db2-luw", "en", now);
        long zos = activeTitled(documents, db2, "zos.pdf", "Db2 z/OS", "db2-zos", "de", now);
        long disabled = activeTitled(documents, db2, "disabled.pdf", "Db2 Disabled", "db2-luw", "en",
                now);
        documents.markDisabled(disabled, 9L, now.plusSeconds(60));
        activeTitled(documents, cics, "cics.pdf", "CICS", "cics", "en", now);

        assertThat(documents.findSummaries("IBM-DB2", List.of(), null, DocumentStatus.ACTIVE,
                10, 0)).extracting(io.github.dkruempe.kb.domain.DocumentSummary::id)
                .containsExactly(luw, zos);
        assertThat(documents.findSummaries(null, List.of("db2-luw"), null,
                DocumentStatus.ACTIVE, 10, 0))
                .extracting(io.github.dkruempe.kb.domain.DocumentSummary::id)
                .containsExactly(luw);
        assertThat(documents.findSummaries(null, List.of(), "DE", DocumentStatus.ACTIVE, 10, 0))
                .extracting(io.github.dkruempe.kb.domain.DocumentSummary::id)
                .containsExactly(zos);
        assertThat(documents.findSummaries(null, List.of(), null, DocumentStatus.DISABLED, 10, 0))
                .extracting(io.github.dkruempe.kb.domain.DocumentSummary::id)
                .containsExactly(disabled);
        assertThat(documents.countSummaries("ibm-db2", List.of("db2-luw", "db2-zos"), "en",
                DocumentStatus.ACTIVE)).isEqualTo(1);
        assertThat(documents.countSummaries(null, List.of(), null, null)).isEqualTo(4);
        assertThat(documents.findSummaries(null, List.of("cobol"), null, DocumentStatus.ACTIVE,
                10, 0)).isEmpty();
    }

    private static long activeTitled(JdbcDocumentRepository documents, long sourceId,
            String externalId, String title, String product, String lang, Instant now) {
        long id = documents.createPending(document(sourceId, externalId, title, product, lang,
                "IBM_COPYRIGHT", now));
        documents.markActive(id, 2L, now);
        return id;
    }

    private static void addChunks(JdbcClient jdbc, long docId, int count) {
        long sectionId = new JdbcSectionRepository(jdbc).insert(new SectionRecord(0L, docId, null,
                0, 1, "Section", null, 1, 1));
        JdbcChunkRepository chunks = new JdbcChunkRepository(jdbc);
        for (int ordinal = 1; ordinal <= count; ordinal++) {
            chunks.insert(new ChunkRecord(0L, docId, sectionId, ordinal, "text " + ordinal, 1,
                    "hash-" + docId + "-" + ordinal, ChunkKind.PROSE, ordinal, ordinal));
        }
    }

    @Test
    void findsDistinctSortedVersionsOfOneActiveProduct() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PDF_DIR, "ibm-db2", "/documents/db2", "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-10-24T00:00:00Z");

        activeVersion(documents, sourceId, "db2-115.pdf", "11.5", now);
        activeVersion(documents, sourceId, "db2-12.pdf", "12", now);
        activeVersion(documents, sourceId, "db2-12-codes.pdf", "12", now);
        activeVersion(documents, sourceId, "db2-blank.pdf", "  ", now);
        long disabled = documents.createPending(
                versionedDocument(sourceId, "db2-13.pdf", "13", now));
        documents.markActive(disabled, 2L, now);
        documents.markDisabled(disabled, 3L, now);
        long cics = documents.createPending(new DocumentRecord(0L, sourceId, "cics.pdf",
                "file:/docs/cics.pdf", "cics", "cics", "6.1", "en", "application/pdf",
                "IBM_COPYRIGHT", "hash", null, null, null, 1L, DocumentStatus.PENDING, now, now));
        documents.markActive(cics, 2L, now);

        assertThat(documents.findVersionsByProduct("db2")).containsExactly("11.5", "12");
        // Product lookup is case-insensitive, so a caller's raw filter value works.
        assertThat(documents.findVersionsByProduct("DB2")).containsExactly("11.5", "12");
        assertThat(documents.findVersionsByProduct("cics")).containsExactly("6.1");
        assertThat(documents.findVersionsByProduct("zos")).isEmpty();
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

    @Test
    void groupsActiveDocumentsByNormalisedTitleWithFirstChunkHash() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        JdbcSourceRepository sources = new JdbcSourceRepository(jdbc);
        long reference = sources.upsert(new SourceRecord(0L, SourceKind.GIT_REPO,
                "spring-boot-docs", "https://github.com/spring-projects/spring-boot.git",
                "APACHE2", "{}", true, null));
        long howto = sources.upsert(new SourceRecord(0L, SourceKind.GIT_REPO,
                "spring-boot-howto", "https://github.com/spring-projects/spring-boot.git",
                "APACHE2", "{}", true, null));
        Instant now = Instant.parse("2026-10-31T00:00:00Z");

        // Identical-content pair: same normalised title, same first chunk.
        long aotReference = activeDocument(documents, reference, "reference/aot-cache.adoc",
                "AOT Cache", "4.0", now);
        long aotHowto = activeDocument(documents, howto, "how-to/aot-cache.adoc",
                "  aot cache  ", "4.0", now);
        addChunks(jdbc, aotReference, "same-hash", "second-hash");
        addChunks(jdbc, aotHowto, "same-hash");

        // Different-content pair: same normalised title, different first chunk.
        long packagingReference = activeDocument(documents, reference, "reference/packaging.adoc",
                "Packaging", "4.0", now);
        long packagingHowto = activeDocument(documents, howto, "how-to/packaging.adoc",
                "packaging", "4.0", now);
        addChunks(jdbc, packagingReference, "pack-ref");
        addChunks(jdbc, packagingHowto, "pack-howto");

        // Unique title and a disabled duplicate must not show up.
        activeDocument(documents, reference, "reference/unique.adoc", "Unique", "4.0", now);
        long disabled = activeDocument(documents, howto, "how-to/disabled.adoc",
                "AOT Cache", "4.0", now);
        documents.markDisabled(disabled, 3L, now);

        List<DuplicateTitleGroup> groups = documents.findDuplicateTitleGroups();

        assertThat(groups).extracting(DuplicateTitleGroup::normalizedTitle)
                .containsExactly("aot cache", "packaging");
        DuplicateTitleGroup aot = groups.get(0);
        assertThat(aot.documents()).extracting(DuplicateDocument::id)
                .containsExactly(aotReference, aotHowto);
        assertThat(aot.documents().get(0).chunkCount()).isEqualTo(2);
        assertThat(aot.documents().get(0).firstChunkHash()).isEqualTo("same-hash");
        assertThat(aot.documents().get(1).chunkCount()).isEqualTo(1);
        assertThat(aot.documents().get(1).firstChunkHash()).isEqualTo("same-hash");
        assertThat(aot.documents().get(0).source()).isEqualTo("spring-boot-docs");
        assertThat(aot.documents().get(1).source()).isEqualTo("spring-boot-howto");
        assertThat(aot.documents().get(0).productVersion()).isEqualTo("4.0");

        DuplicateTitleGroup packaging = groups.get(1);
        assertThat(packaging.documents()).extracting(DuplicateDocument::firstChunkHash)
                .containsExactly("pack-ref", "pack-howto");
    }

    private static long activeDocument(JdbcDocumentRepository documents, long sourceId,
            String externalId, String title, String productVersion, Instant now) {
        long id = documents.createPending(new DocumentRecord(0L, sourceId, externalId,
                "file:/docs/" + externalId, title, "spring-boot", productVersion, "en",
                "text/asciidoc", "APACHE2", "hash", null, null, null, 1L,
                DocumentStatus.PENDING, now, now));
        documents.markActive(id, 2L, now);
        return id;
    }

    private static void addChunks(JdbcClient jdbc, long docId, String... hashes) {
        long sectionId = new JdbcSectionRepository(jdbc).insert(new SectionRecord(0L, docId, null,
                0, 1, "Section", null, 1, 1));
        JdbcChunkRepository chunks = new JdbcChunkRepository(jdbc);
        for (int ordinal = 1; ordinal <= hashes.length; ordinal++) {
            chunks.insert(new ChunkRecord(0L, docId, sectionId, ordinal, "text " + ordinal, 1,
                    hashes[ordinal - 1], ChunkKind.PROSE, ordinal, ordinal));
        }
    }

    @Test
    void corpusFingerprintTracksContentHashesNotRevisions() {
        DataSource dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        JdbcClient jdbc = JdbcClient.create(dataSource);
        JdbcDocumentRepository documents = new JdbcDocumentRepository(jdbc);
        long sourceId = new JdbcSourceRepository(jdbc).upsert(new SourceRecord(0L,
                SourceKind.PDF_DIR, "ibm-zos", "/documents/zos",
                "IBM_COPYRIGHT", "{}", true, null));
        Instant now = Instant.parse("2026-11-06T00:00:00Z");
        long id = documents.createPending(document(sourceId, "a.pdf", "Alpha", now));

        String first = documents.corpusFingerprint();
        assertThat(first).startsWith("1:1:");

        documents.replaceContent(id, "Alpha", "db2", "11.5", "en", "application/pdf",
                "new-hash", null, null, "raw/new", 2L, now.plusSeconds(60));

        assertThat(documents.corpusFingerprint()).isNotEqualTo(first).startsWith("1:2:");
    }

    private static DataSource memoryDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-document-" + System.nanoTime() + ";create=true");
        return dataSource;
    }
}
