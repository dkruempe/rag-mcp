package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LuceneSearchIndexTest {

    private static final int DIM = 3;

    @TempDir
    Path tempDir;

    @Test
    void tableBranchReturnsTheTableChunkAndItsRank() throws Exception {
        try (LuceneSearchIndex index = branchIndex()) {
            index.indexChunks(List.of(
                    new IndexedChunk(100L, "hash-100", 1L, "https://example.test/1", "Manual",
                            "Manual > Transactions", "| INTERCOM | Queue manager |",
                            "cics", "5.6", "PDF_DIR", "IBM_COPYRIGHT", "en", 0, 1, 3,
                            new float[] {1, 0, 0}, null, null, null, ChunkKind.TABLE, 0),
                    new IndexedChunk(101L, "hash-101", 1L, "https://example.test/1", "Manual",
                            "Manual > Transactions", "INTERCOM is a transaction identifier.",
                            "cics", "5.6", "PDF_DIR", "IBM_COPYRIGHT", "en", 1, 4, 6,
                            new float[] {1, 0, 0}, null, null, null, ChunkKind.PROSE, 0)));
            index.commitAndRefresh();

            SearchOutcome outcome = index.search(
                    new SearchRequest("What is INTERCOM?", 5, "hybrid", "cics", "en", null, 200),
                    new float[] {1, 0, 0}, new io.github.dkruempe.kb.search.TableIntent.Decision(
                            true, true, false, true));

            assertThat(outcome.hits()).anySatisfy(hit -> {
                if (hit.chunkId() == 100L) {
                    assertThat(hit.chunkKind()).isEqualTo("table");
                    assertThat(hit.tableRank()).isNotNull();
                }
            });
        }
    }

    @Test
    void termStatsFindsCellTokensInATableBody() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(new IndexedChunk(1L, "hash-1", 1L,
                    "https://example.test/1", "Manual", "Manual > Transactions",
                    "| Transaction | Description |\n| --- | --- |\n| INTERCOM | Queue manager |",
                    "cics", "5.6", "PDF_DIR", "IBM_COPYRIGHT", "en", 0, 1, 3, null, null,
                    null, null, ChunkKind.TABLE, 0)));
            index.commitAndRefresh();

            SearchIndex.TermStats stats = index.termStats(List.of("INTERCOM"));
            assertThat(stats.available()).isTrue();
            assertThat(stats.df("INTERCOM")).isEqualTo(1);
        }
    }

    @Test
    void productTermStatsPartitionsTheGlobalDocumentFrequencyByProduct() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(1L, 1L, "Manual", "Manual > Lock", "LOCK TABLE locks a table",
                            "db2-luw", 1, 2),
                    chunk(2L, 2L, "Manual", "Manual > Lock", "LOCK TABLE in Db2 for z/OS",
                            "db2-zos", 1, 2),
                    chunk(3L, 3L, "Guide", "Guide > Lock", "A lock protects a row",
                            "postgresql", 1, 2)));
            index.commitAndRefresh();

            SearchIndex.ProductTermStats stats =
                    index.productTermStats(List.of("LOCK", "TABLE", "z/os"));
            assertThat(stats.available()).isTrue();
            assertThat(stats.docCount()).isEqualTo(3);
            assertThat(stats.docs("db2-luw")).isEqualTo(1);
            assertThat(stats.docs("db2-zos")).isEqualTo(1);
            assertThat(stats.docs("postgresql")).isEqualTo(1);
            assertThat(stats.df("db2-luw", "lock")).isEqualTo(1);
            assertThat(stats.df("db2-zos", "lock")).isEqualTo(1);
            assertThat(stats.df("postgresql", "lock")).isEqualTo(1);
            // The product field partitions the token: the counts must add up to
            // the global body frequency.
            int global = index.termStats(List.of("lock")).df("lock");
            int perProduct = stats.productDocCount().keySet().stream()
                    .mapToInt(product -> stats.df(product, "lock")).sum();
            assertThat(perProduct).isEqualTo(global);

            // A new searcher generation invalidates the per-product cache.
            index.indexChunks(List.of(chunk(4L, 4L, "Manual", "Manual > Lock",
                    "LOCK TABLE again", "cics", 1, 2)));
            index.commitAndRefresh();
            SearchIndex.ProductTermStats refreshed =
                    index.productTermStats(List.of("lock"));
            assertThat(refreshed.docCount()).isEqualTo(4);
            assertThat(refreshed.df("cics", "lock")).isEqualTo(1);
        }
    }

    @Test
    void productTermStatsAnalyzesIdentifierTokensInsteadOfLookingUpRawPunctuation()
            throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(1L, 1L, "Codes", "Codes > Error", "SQLCODE -803 means duplicate",
                            "db2-zos", 1, 2),
                    chunk(2L, 2L, "Config", "Config > Import",
                            "Use spring.config.import to load a file", "spring-boot", 1, 2)));
            index.commitAndRefresh();

            SearchIndex.ProductTermStats stats =
                    index.productTermStats(List.of("-803", "spring.config.import"));

            assertThat(stats.df("db2-zos", "-803")).isEqualTo(1);
            assertThat(stats.df("spring-boot", "-803")).isZero();
            assertThat(stats.df("spring-boot", "spring.config.import")).isEqualTo(1);
            assertThat(stats.df("db2-zos", "spring.config.import")).isZero();
        }
    }

    @Test
    void generationAdvancesOnlyWhenANewSearcherIsPublished() throws Exception {
        try (LuceneSearchIndex index = index()) {
            long initial = index.generation();
            assertThat(initial).isPositive();

            index.indexChunks(List.of(chunk(1L, 1L, "alpha", "Manual > Alpha", "alpha body",
                    "demo", 1, 2)));
            // Uncommitted writes are not visible to a searcher, so neither is a
            // new generation.
            assertThat(index.generation()).isEqualTo(initial);

            index.commitAndRefresh();
            long committed = index.generation();
            assertThat(committed).isGreaterThan(initial);

            // Every published refresh advances the generation, so a cache key
            // captured before it can never match again.
            index.commitAndRefresh();
            assertThat(index.generation()).isGreaterThan(committed);
        }
    }

    private LuceneSearchIndex index() {
        return index(0.7, 0.5);
    }

    private LuceneSearchIndex index(double mmrLambda) {
        return index(mmrLambda, 0.5);
    }

    private LuceneSearchIndex index(double mmrLambda, double headingWeight) {
        return index(mmrLambda, headingWeight, "float32");
    }

    private LuceneSearchIndex index(double mmrLambda, double headingWeight,
            String headingVectorEncoding) {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene-" + headingVectorEncoding).toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getIndex().setHeadingVectorEncoding(headingVectorEncoding);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setRrfK(60);
        properties.getSearch().setHeadingVectorBoost(headingWeight);
        properties.getSearch().setMmrLambda(mmrLambda);
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getEmbedding().setDim(DIM);
        return new LuceneSearchIndex(properties);
    }

    private LuceneSearchIndex branchIndex() {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene-branch").toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setRrfK(60);
        properties.getSearch().setHeadingVectorBoost(0.0);
        properties.getSearch().setMmrLambda(1.0);
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getSearch().setTableBranchEnabled(true);
        properties.getSearch().setTableBranchWeight(5.0);
        properties.getEmbedding().setDim(DIM);
        return new LuceneSearchIndex(properties);
    }

    /** Index for the document-authority A/B: same corpus, different boost. */
    private LuceneSearchIndex authorityIndex(String directory, double docAuthorityBoost) {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene-" + directory).toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setRrfK(60);
        properties.getSearch().setHeadingVectorBoost(0.0);
        properties.getSearch().setMmrLambda(1.0);
        properties.getSearch().setMaxChunksPerDoc(2);
        // IBM/COBOL fusion weight from application.yml, so BM25 leads the fused
        // order and the authority prior is the only thing that can flip it.
        properties.getSearch().setRrfBm25Weight(5.0);
        properties.getSearch().setDocAuthorityBoost(docAuthorityBoost);
        properties.getEmbedding().setDim(DIM);
        return new LuceneSearchIndex(properties);
    }

    /** Index for the table-boost A/B: same corpus, different boost. */
    private LuceneSearchIndex tableBoostIndex(String directory, double tableBoost,
            List<String> products) {
        return tableBoostIndex(directory, tableBoost, products, List.of());
    }

    private LuceneSearchIndex tableBoostIndex(String directory, double tableBoost,
            List<String> products, List<String> queryTerms) {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene-" + directory).toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setRrfK(60);
        properties.getSearch().setHeadingVectorBoost(0.0);
        properties.getSearch().setMmrLambda(1.0);
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getSearch().setRrfBm25Weight(5.0);
        properties.getSearch().setTableBoost(tableBoost);
        properties.getSearch().setTableBoostProducts(products);
        properties.getSearch().setTableBoostQueryTerms(queryTerms);
        properties.getEmbedding().setDim(DIM);
        return new LuceneSearchIndex(properties);
    }

    private IndexedChunk chunk(long chunkId, long docId, String title, String heading, String body,
            String product, int lineStart, int lineEnd) {
        return chunk(chunkId, docId, title, heading, body, product, lineStart, lineEnd, null);
    }

    private IndexedChunk chunkWithLicense(long chunkId, long docId, String title, String heading,
            String body, String product, String licenseTag, int lineStart, int lineEnd) {
        return new IndexedChunk(chunkId, "hash-" + chunkId, docId,
                "https://example.test/" + docId, title, heading, body, product, "11.5",
                "PUBLIC_WEB", licenseTag, "en", 0, lineStart, lineEnd, null);
    }

    private IndexedChunk chunk(long chunkId, long docId, String title, String heading, String body,
            String product, int lineStart, int lineEnd, float[] vector) {
        return new IndexedChunk(chunkId, "hash-" + chunkId, docId,
                "https://example.test/" + docId, title, heading, body, product, "11.5",
                "PUBLIC_WEB", "APACHE2", "en", 0, lineStart, lineEnd, vector);
    }

    private IndexedChunk chunkWithHeadingVector(long chunkId, long docId, String title,
            String heading, String body, String product, float[] vector, float[] headingVector) {
        return new IndexedChunk(chunkId, "hash-" + chunkId, docId,
                "https://example.test/" + docId, title, heading, body, product, "11.5",
                "PUBLIC_WEB", "APACHE2", "en", 0, 1, 2, vector, headingVector);
    }

    @Test
    void usesOrForIbmPdfsAndAndForSpringPages() {
        assertThat(LuceneSearchIndex.bm25Operator(request("db2", "How do I lock a table?")))
                .isEqualTo(org.apache.lucene.queryparser.classic.QueryParser.Operator.OR);
        assertThat(LuceneSearchIndex.bm25Operator(request("db2-luw", "How do I lock a table?")))
                .isEqualTo(org.apache.lucene.queryparser.classic.QueryParser.Operator.OR);
        assertThat(LuceneSearchIndex.bm25Operator(request("db2-zos", "How do I lock a table?")))
                .isEqualTo(org.apache.lucene.queryparser.classic.QueryParser.Operator.OR);
        assertThat(LuceneSearchIndex.bm25Operator(request("cics", "How does EXEC CICS LINK work?")))
                .isEqualTo(org.apache.lucene.queryparser.classic.QueryParser.Operator.OR);
        assertThat(LuceneSearchIndex.bm25Operator(request("spring-boot", "How do profiles work?")))
                .isEqualTo(org.apache.lucene.queryparser.classic.QueryParser.Operator.AND);
        // Home Assistant pages are short keyword-dense files, and its gold
        // questions contain first-person function words ("How do I ...") that
        // make an AND query degenerate; the product uses OR like IBM.
        assertThat(LuceneSearchIndex.bm25Operator(
                request("home-assistant", "How do I set up an MQTT broker?")))
                .isEqualTo(org.apache.lucene.queryparser.classic.QueryParser.Operator.OR);
        assertThat(LuceneSearchIndex.bm25Operator(
                request("gradle", "How do I run unit tests?")))
                .isEqualTo(org.apache.lucene.queryparser.classic.QueryParser.Operator.AND);
    }

    private static SearchRequest request(String product, String query) {
        return new SearchRequest(query, 5, "keyword", product, "en", null, 200);
    }

    @Test
    void db2AliasMatchesBothPlatformsWhileExactProductsStayPlatformScoped() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE statement",
                            "Db2 11.5 > SQL Reference > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive lock in Db2 LUW.", "db2-luw", 1, 2),
                    chunk(11L, 2L, "LOCK TABLE statement",
                            "Db2 12 for z/OS > Codes > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive lock in Db2 for z/OS.", "db2-zos", 3, 4)));
            index.commitAndRefresh();

            var alias = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2", null, null, 200));
            assertThat(alias.hits()).extracting(hit -> hit.docId()).containsExactlyInAnyOrder(1L, 2L);

            var luw = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-luw", null, null, 200));
            assertThat(luw.hits()).extracting(hit -> hit.docId()).containsExactly(1L);

            var zos = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-zos", null, null, 200));
            assertThat(zos.hits()).extracting(hit -> hit.docId()).containsExactly(2L);
        }
    }

    @Test
    void searchesIdentifiersAndFiltersByProduct() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE statement", "Db2 11.5 > SQL Reference > LOCK TABLE",
                            "LOCK TABLE table-name IN EXCLUSIVE MODE acquires an exclusive lock.", "db2-luw", 42, 58),
                    chunk(11L, 2L, "JdbcTemplate", "Spring Boot > Data > JdbcTemplate",
                            "JdbcTemplate simplifies JDBC access and exception translation.", "spring-boot", 7, 20)));
            index.commitAndRefresh();

            var lock = index.search(new SearchRequest(
                    "explicit lock table", 5, "keyword", null, null, null, 200));
            assertThat(lock.hits()).isNotEmpty();
            assertThat(lock.hits().get(0).docId()).isEqualTo(1L);
            assertThat(lock.hits().get(0).citation()).isEqualTo("[1:L42-L58]");
            assertThat(lock.hits().get(0).snippet()).doesNotContain("<b>");
            assertThat(lock.mode()).isEqualTo("keyword");

            var filtered = index.search(new SearchRequest(
                    "table", 5, "keyword", "spring-boot", null, null, 200));
            assertThat(filtered.hits()).allMatch(hit -> hit.product().equals("spring-boot"));

            var identifier = index.search(new SearchRequest(
                    "SQLCODE -803", 5, "keyword", null, null, null, 200));
            assertThat(identifier.hits()).isEmpty();
        }
    }

    @Test
    void dedicatedDb2CodesCatalogOutranksSqlReferenceForConcreteSqlcode() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "IBM Db2 V11.5: SQL Reference",
                            "Db2 11.5 > SQL Reference > SQLCODE",
                            "SQLCODE -803 AN INSERTED OR UPDATED VALUE IS INVALID BECAUSE "
                                    + "THE INDEX. The SQLCODE field describes the error.",
                            "db2-luw", 42, 58),
                    chunk(11L, 2L, "Db2 12 for z/OS: Codes",
                            "Db2 12 for z/OS: Codes > Part 1. SQL codes > "
                                    + "Chapter 2. Error (-) SQL codes",
                            "-803 AN INSERTED OR UPDATED VALUE IS INVALID BECAUSE "
                                    + "THE INDEX. Examine the data that was being processed.",
                            "db2-luw", 8760, 8774)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "What does SQLCODE -803 mean?", 5, "keyword", "db2-luw", "en", null, 200));

            assertThat(result.hits()).isNotEmpty();
            assertThat(result.hits().get(0).title()).isEqualTo("Db2 12 for z/OS: Codes");
        }
    }

    @Test
    void bareSqlCodeQueryFindsTheCatalogRowAndShowsItInTheSnippet() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    codesChunkWithLateRow(10L),
                    chunk(11L, 1L, "Db2 12 for z/OS: Codes", CODES_HEADING,
                            "BIND PACKAGE FAILED because the package name is not valid. "
                                    + "Check the package name and the BIND options.",
                            "db2-luw", 8796, 8804)));
            index.commitAndRefresh();

            var bare = index.search(new SearchRequest(
                    "-917", 5, "keyword", "db2-luw", "en", null, 200));
            assertThat(bare.hits()).isNotEmpty();
            assertThat(bare.hits().get(0).chunkId()).isEqualTo(10L);
            assertThat(bare.hits().get(0).snippet())
                    .contains("-917", "BIND PACKAGE FAILED");

            var phrase = index.search(new SearchRequest(
                    "sql code -917", 5, "keyword", "db2-luw", "en", null, 200));
            assertThat(phrase.hits()).isNotEmpty();
            assertThat(phrase.hits().get(0).chunkId()).isEqualTo(10L);
            assertThat(phrase.hits().get(0).snippet()).contains("-917");
        }
    }

    @Test
    void hitsCarryChunkKindAndSectionOrdinal() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    new IndexedChunk(10L, "hash-10", 1L, "https://example.test/1",
                            "LOCK TABLE", "Db2 11.5 > SQL Reference > Statements > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive lock on the table.", "db2-luw",
                            "11.5", "PUBLIC_WEB", "APACHE2", "en", 0, 42, 58, null, null,
                            412, 415, ChunkKind.TABLE, 7),
                    new IndexedChunk(11L, "hash-11", 2L, "https://example.test/2",
                            "Notes", "", "LOCK TABLE notes without a section heading.",
                            "db2-luw", "11.5", "PUBLIC_WEB", "APACHE2", "en", 0, 1, 2, null,
                            null, null, null, ChunkKind.PROSE, null)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "LOCK TABLE", 5, "keyword", "db2-luw", "en", null, 200));

            SearchHit table = result.hits().stream()
                    .filter(hit -> hit.chunkId() == 10L).findFirst().orElseThrow();
            assertThat(table.chunkKind()).isEqualTo("table");
            assertThat(table.sectionOrdinal()).isEqualTo(7);

            SearchHit sectionless = result.hits().stream()
                    .filter(hit -> hit.chunkId() == 11L).findFirst().orElseThrow();
            assertThat(sectionless.chunkKind()).isEqualTo("prose");
            // No section is "unknown", not section ordinal 0.
            assertThat(sectionless.sectionOrdinal()).isNull();
        }
    }

    @Test
    void unrelatedNineSeventeenTableNoiseRanksBelowTheExactCatalogRow() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    codesChunkWithLateRow(10L),
                    chunk(20L, 2L, "SQLDA", "Db2 11.5 > SQL Reference > SQLDA",
                            "The SQLDA contains a table of fields 916 and 917 that describe "
                                    + "the host variables.",
                            "db2-luw", 1, 2),
                    chunk(21L, 3L, "Packed decimal conversion", "Db2 11.5 > Conversion",
                            "Convert values 916 and 917 between packed decimal and binary.",
                            "db2-luw", 3, 4)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "-917", 5, "keyword", "db2-luw", "en", null, 200));

            assertThat(result.hits()).isNotEmpty();
            assertThat(result.hits().get(0).chunkId()).isEqualTo(10L);
            assertThat(result.hits()).extracting(hit -> hit.chunkId())
                    .doesNotContain(20L, 21L);
        }
    }

    private static final String CODES_HEADING =
            "Db2 12 for z/OS: Codes > Part 1. SQL codes > Chapter 2. Error (-) SQL codes";

    /**
     * Mirrors the failing shape: the -917 row sits late in the long -911 chunk,
     * while the follow-up chunk explains the error without repeating its code.
     */
    private static IndexedChunk codesChunkWithLateRow(long chunkId) {
        String body = "-911 THE CURRENT UNIT OF WORK WAS ROLLED BACK BECAUSE OF A DEADLOCK.\n"
                + "Examine the application logic and the locks held by the transaction. "
                        .repeat(16)
                + "\n-917 BIND PACKAGE FAILED BECAUSE THE PACKAGE NAME IS NOT VALID.\n";
        return new IndexedChunk(chunkId, "hash-" + chunkId, 1L,
                "https://example.test/1", "Db2 12 for z/OS: Codes", CODES_HEADING, body,
                "db2-luw", "11.5", "PUBLIC_WEB", "APACHE2", "en", 0, 8760, 8795, null);
    }

    @Test
    void keywordRetriesWithoutIdentifiersWhenTheCodeHasNoPostings() throws Exception {
        try (LuceneSearchIndex index = index()) {
            // The chunk discusses SQLCODE but never emits the exact identifier
            // term "sqlcode -803" into the identifiers field.
            index.indexChunks(List.of(
                    chunk(10L, 1L, "SQLCODE messages", "Db2 11.5 > SQL Reference > SQLCODE",
                            "The SQLCODE field means the insert violates a unique index.",
                            "db2-luw", 42, 58),
                    chunk(11L, 2L, "Command Reference", "Db2 11.5 > Command Reference > CLP options",
                            "Command line processor options control connection output.",
                            "db2-luw", 60, 70)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "What does SQLCODE -803 mean?", 5, "keyword", "db2-luw", "en", null, 200));

            assertThat(result.hits()).isNotEmpty();
            assertThat(result.hits().get(0).docId()).isEqualTo(1L);
            assertThat(result.hits().get(0).snippet()).contains("SQLCODE");
        }
    }

    @Test
    void keywordKeepsCicsSectionsThatNameTheCommandWithoutExecCics() throws Exception {
        try (LuceneSearchIndex index = index()) {
            // The gold section documents the command by name; only the decoy
            // repeats the full "EXEC CICS GETMAIN" invocation.
            index.indexChunks(List.of(
                    chunk(10L, 1L, "GETMAIN", "Application Programming > Storage > "
                                    + "GETMAIN SHARED command",
                            "The GETMAIN SHARED command obtains storage shared by all tasks "
                                    + "in the transaction.",
                            "cics", 10, 20),
                    chunk(11L, 2L, "Program control", "Application Programming > "
                                    + "EXEC CICS commands",
                            "EXEC CICS GETMAIN SHARED allocates storage for a program.",
                            "cics", 30, 40)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "What is the EXEC CICS GETMAIN SHARED command for?", 5, "keyword",
                    "cics", "en", null, 200));

            assertThat(result.hits()).extracting(hit -> hit.chunkId()).contains(10L);
        }
    }

    void filtersByLicenseTagTogetherWithProductAndLang() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunkWithLicense(10L, 1L, "LOCK TABLE statement", "Db2 > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive lock.", "db2-luw", "APACHE2", 1, 2),
                    chunkWithLicense(11L, 2L, "Internal locking", "Db2 > Locking",
                            "Internal guidance about LOCK TABLE.", "db2-luw", "IBM_INTERNAL", 3, 4),
                    chunkWithLicense(12L, 3L, "Spring locking", "Spring > Locking",
                            "LOCK TABLE does not exist in Spring.", "spring-boot", "APACHE2", 5, 6)));
            index.commitAndRefresh();

            var internal = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-luw", "en", "ibm_internal", 200));
            assertThat(internal.hits()).hasSize(1);
            assertThat(internal.hits().get(0).licenseTag()).isEqualTo("IBM_INTERNAL");

            var apache = index.search(new SearchRequest(
                    "lock table", 5, "keyword", null, null, "APACHE2", 200));
            assertThat(apache.hits()).extracting(hit -> hit.docId())
                    .containsExactlyInAnyOrder(1L, 3L);
            assertThat(apache.hits()).allMatch(hit -> hit.licenseTag().equals("APACHE2"));

            var none = index.search(new SearchRequest(
                    "lock table", 5, "keyword", null, null, "COMPANY_INTERNAL", 200));
            assertThat(none.hits()).isEmpty();
        }
    }

    @Test
    void vectorSearchReturnsNearestChunk() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE", "Manual > LOCK TABLE",
                            "acquire an exclusive table lock", "db2-luw", 1, 2,
                            new float[] {1f, 0f, 0f}),
                    chunk(11L, 2L, "Email", "Manual > Email",
                            "configure the mail sender", "spring-boot", 1, 2,
                            new float[] {0f, 1f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "Wie sperre ich eine Tabelle?", 5, "vector", null, null, null, 200),
                    new float[] {0.99f, 0.01f, 0f});

            assertThat(result.mode()).isEqualTo("vector");
            assertThat(result.hits()).isNotEmpty();
            assertThat(result.hits().get(0).docId()).isEqualTo(1L);
            assertThat(result.hits().get(0).snippet()).contains("exclusive");
        }
    }

    @Test
    void hybridFusesBm25AndVectorCandidates() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE", "Manual > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive lock", "db2-luw", 1, 2,
                            new float[] {1f, 0f, 0f}),
                    chunk(11L, 2L, "Table lock", "Manual > Locking",
                            "another page about locking tables", "db2-luw", 3, 4,
                            new float[] {0f, 1f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 5, "hybrid", "db2-luw", null, null, 200),
                    new float[] {0f, 1f, 0f});

            assertThat(result.mode()).isEqualTo("hybrid");
            assertThat(result.hits()).extracting(hit -> hit.docId())
                    .containsExactlyInAnyOrder(1L, 2L);
        }
    }

    @Test
    void deepModeUsesTheHybridBranch() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE", "Manual > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive lock", "db2-luw", 1, 2,
                            new float[] {1f, 0f, 0f}),
                    chunk(11L, 2L, "Table lock", "Manual > Locking",
                            "another page about locking tables", "db2-luw", 3, 4,
                            new float[] {0f, 1f, 0f})));
            index.commitAndRefresh();

            var hybrid = index.search(new SearchRequest(
                    "lock table", 5, "hybrid", "db2-luw", null, null, 200),
                    new float[] {0f, 1f, 0f});
            var deep = index.search(new SearchRequest(
                    "lock table", 5, "deep", "db2-luw", null, null, 200),
                    new float[] {0f, 1f, 0f});

            // `deep` is hybrid retrieval plus a cascade that SearchService adds.
            assertThat(deep.mode()).isEqualTo("hybrid");
            assertThat(deep.hits()).extracting(hit -> hit.chunkId())
                    .containsExactlyElementsOf(hybrid.hits().stream()
                            .map(hit -> hit.chunkId()).toList());
        }
    }

    @Test
    void hybridDropsVectorCandidatesWithoutTheQueryIdentifier() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "SQLCODE -803", "Db2 11.5 > SQL Reference > SQLCODE",
                            "What does SQLCODE -803 mean? It means a duplicate key was supplied.",
                            "db2-luw", 1, 2, new float[] {0f, 0f, 1f}),
                    chunk(11L, 2L, "Command Reference", "Db2 11.5 > Command Reference > CLP options",
                            "Command line processor options control connection and output format.",
                            "db2-luw", 3, 4, new float[] {1f, 0f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "What does SQLCODE -803 mean?", 5, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.mode()).isEqualTo("hybrid");
            assertThat(result.hits()).extracting(hit -> hit.docId()).containsExactly(1L);
            assertThat(result.hits().get(0).snippet()).contains("SQLCODE -803");
        }
    }

    @Test
    void hybridRetriesUnfilteredKnnWhenIdentifierFilterHasNoHits() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "CLP options", "Db2 11.5 > Command Reference > CLP options",
                            "Command line processor options control connection and output format.",
                            "db2-luw", 1, 2, new float[] {1f, 0f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "What does SQLCODE -803 mean?", 5, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.mode()).isEqualTo("hybrid");
            assertThat(result.hits()).extracting(hit -> hit.docId()).containsExactly(1L);
        }
    }

    @Test
    void hybridMmrDownRanksNearDuplicateChunksBeforeTopK() throws Exception {
        try (LuceneSearchIndex index = index(0.5)) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE", "Manual > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive table lock", "db2-luw", 1, 2,
                            new float[] {1f, 0f, 0f}),
                    chunk(11L, 2L, "LOCK TABLE", "Manual > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive table lock", "db2-luw", 3, 4,
                            new float[] {0.99f, 0.01f, 0f}),
                    chunk(12L, 3L, "Email", "Manual > Email",
                            "configure the mail sender host and port", "db2-luw", 5, 6,
                            new float[] {0f, 0f, 1f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 2, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.mode()).isEqualTo("hybrid");
            assertThat(result.hits()).extracting(hit -> hit.docId()).containsExactly(1L, 3L);
        }
    }

    @Test
    void hybridMmrLambdaOneKeepsFusedOrder() throws Exception {
        try (LuceneSearchIndex index = index(1.0)) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE", "Manual > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive table lock", "db2-luw", 1, 2,
                            new float[] {1f, 0f, 0f}),
                    chunk(11L, 2L, "LOCK TABLE", "Manual > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive table lock", "db2-luw", 3, 4,
                            new float[] {0.99f, 0.01f, 0f}),
                    chunk(12L, 3L, "Email", "Manual > Email",
                            "configure the mail sender host and port", "db2-luw", 5, 6,
                            new float[] {0f, 0f, 1f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 2, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.hits()).extracting(hit -> hit.docId()).containsExactly(1L, 2L);
        }
    }

    @Test
    void hybridFallsBackToKeywordWithoutQueryVector() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(chunk(10L, 1L, "A", "A", "alpha beta", "demo", 1, 2)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "alpha", 5, "hybrid", null, null, null, 200), null);

            assertThat(result.mode()).isEqualTo("keyword");
            assertThat(result.hits()).hasSize(1);
        }
    }

    @Test
    void hybridReranksCandidatesBySemanticHeadingSimilarity() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunkWithHeadingVector(10L, 1L, "LOCK TABLE statement",
                            "Db2 > SQL Reference > LOCK TABLE",
                            "lock table lock table acquires an exclusive lock", "db2-luw",
                            new float[] {0f, 0f, 1f}, new float[] {0f, 1f, 0f}),
                    chunkWithHeadingVector(11L, 1L, "Table lock overview",
                            "Db2 > Locking > Table lock",
                            "table lock overview for readers", "db2-luw",
                            new float[] {0f, 0f, 1f}, new float[] {1f, 0f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 5, "hybrid", "db2-luw", null, null, 200),
                    new float[] {1f, 0f, 0f});

            // Chunk 10 wins BM25, but chunk 11 is the semantic heading match.
            assertThat(result.mode()).isEqualTo("hybrid");
            assertThat(result.hits()).extracting(hit -> hit.chunkId())
                    .startsWith(11L);
        }
    }

    @Test
    void hybridRerankReadsFloat16HeadingVectors() throws Exception {
        try (LuceneSearchIndex index = index(0.7, 0.5, "float16")) {
            index.indexChunks(List.of(
                    chunkWithHeadingVector(10L, 1L, "LOCK TABLE statement",
                            "Db2 > SQL Reference > LOCK TABLE",
                            "lock table lock table acquires an exclusive lock", "db2-luw",
                            new float[] {0f, 0f, 1f}, new float[] {0f, 1f, 0f}),
                    chunkWithHeadingVector(11L, 1L, "Table lock overview",
                            "Db2 > Locking > Table lock",
                            "table lock overview for readers", "db2-luw",
                            new float[] {0f, 0f, 1f}, new float[] {1f, 0f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 5, "hybrid", "db2-luw", null, null, 200),
                    new float[] {1f, 0f, 0f});

            // The fp16 encoding is detected from the stored width (6 bytes for
            // dim 3); a float32 read would fail the length check instead.
            assertThat(result.hits()).extracting(hit -> hit.chunkId()).startsWith(11L);
            assertThat(result.hits().get(0).scoreBoost()).isGreaterThan(1.0);
        }
    }

    @Test
    void float16EncodingDoesNotChangeTheHeadingRankOrder() throws Exception {
        List<IndexedChunk> chunks = List.of(
                chunkWithHeadingVector(10L, 1L, "LOCK TABLE statement",
                        "Db2 > SQL Reference > LOCK TABLE",
                        "lock table lock table acquires an exclusive lock", "db2-luw",
                        new float[] {0f, 0f, 1f}, new float[] {0.6f, 0.8f, 0f}),
                chunkWithHeadingVector(11L, 1L, "Table lock overview",
                        "Db2 > Locking > Table lock",
                        "table lock overview for readers", "db2-luw",
                        new float[] {0f, 0f, 1f}, new float[] {0.8f, -0.6f, 0f}));
        SearchRequest request = new SearchRequest(
                "lock table", 5, "hybrid", "db2-luw", null, null, 200);
        try (LuceneSearchIndex a = index(0.7, 0.5, "float32");
                LuceneSearchIndex b = index(0.7, 0.5, "float16")) {
            a.indexChunks(chunks);
            b.indexChunks(chunks);
            a.commitAndRefresh();
            b.commitAndRefresh();

            assertThat(b.search(request, new float[] {1f, 0f, 0f}).hits())
                    .extracting(hit -> hit.chunkId())
                    .isEqualTo(a.search(request, new float[] {1f, 0f, 0f}).hits().stream()
                            .map(hit -> hit.chunkId()).toList());
        }
    }

    @Test
    void hybridExposesUnboostedRawScoreAndHeadingBoost() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunkWithHeadingVector(10L, 1L, "LOCK TABLE statement",
                            "Db2 > SQL Reference > LOCK TABLE",
                            "lock table lock table acquires an exclusive lock", "db2-luw",
                            new float[] {0f, 0f, 1f}, new float[] {0f, 1f, 0f}),
                    chunkWithHeadingVector(11L, 1L, "Table lock overview",
                            "Db2 > Locking > Table lock",
                            "table lock overview for readers", "db2-luw",
                            new float[] {0f, 0f, 1f}, new float[] {1f, 0f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 5, "hybrid", "db2-luw", null, null, 200),
                    new float[] {1f, 0f, 0f});

            SearchHit top = result.hits().get(0);
            // The heading match (token overlap + heading vector) multiplies the
            // fused RRF value, so the final score is larger than its raw value.
            assertThat(top.chunkId()).isEqualTo(11L);
            assertThat(top.rawScore()).isNotNull().isLessThan(top.score());
            assertThat(top.scoreBoost()).isGreaterThan(1.0);
            assertThat(top.score())
                    .isCloseTo(top.rawScore() * top.scoreBoost(), within(1e-9));
        }
    }

    @Test
    void docAuthorityBoostIsOffByDefaultAndReordersOnlyWhenEnabled() throws Exception {
        List<IndexedChunk> chunks = List.of(
                // BM25 winner, but the Programming Guide is not the normative
                // place for the statement.
                chunk(10L, 1L, "Enterprise COBOL Programming Guide", "COBOL > LOCK TABLE",
                        "lock table lock table lock table", "cobol", 1, 2,
                        new float[] {0f, 0f, 1f}),
                chunk(11L, 2L, "Enterprise COBOL Language Reference", "COBOL > LOCK TABLE",
                        "lock table", "cobol", 3, 4,
                        new float[] {1f, 0f, 0f}));
        SearchRequest request = new SearchRequest(
                "lock table", 5, "hybrid", "cobol", "en", null, 200);
        float[] queryVector = new float[] {1f, 0f, 0f};

        try (LuceneSearchIndex off = authorityIndex("off", 0.0)) {
            off.indexChunks(chunks);
            off.commitAndRefresh();

            var result = off.search(request, queryVector);
            // Default 0.0 is exactly neutral: the fused BM25-first order stays.
            assertThat(result.mode()).isEqualTo("hybrid");
            assertThat(result.hits()).extracting(SearchHit::title).containsExactly(
                    "Enterprise COBOL Programming Guide",
                    "Enterprise COBOL Language Reference");
        }

        try (LuceneSearchIndex on = authorityIndex("on", 1.0)) {
            on.indexChunks(chunks);
            on.commitAndRefresh();

            var result = on.search(request, queryVector);
            assertThat(result.hits()).extracting(SearchHit::title).containsExactly(
                    "Enterprise COBOL Language Reference",
                    "Enterprise COBOL Programming Guide");
        }
    }

    @Test
    void tableBoostIsOffByDefaultAndReordersOnlyWhenEnabled() throws Exception {
        List<IndexedChunk> chunks = List.of(
                new IndexedChunk(10L, "hash-10", 1L, "https://example.test/1",
                        "Db2 SQL Reference", "Db2 > LOCK TABLE",
                        "LOCK TABLE lock table lock table acquires an exclusive lock.",
                        "db2-luw", "11.5", "PUBLIC_WEB", "APACHE2", "en", 0, 1, 2,
                        new float[] {1f, 0f, 0f}, null, 100, 101, ChunkKind.PROSE, 1),
                new IndexedChunk(11L, "hash-11", 2L, "https://example.test/2",
                        "Db2 SQL Reference", "Db2 > LOCK TABLE",
                        "LOCK TABLE syntax table with EXCLUSIVE mode.", "db2-luw",
                        "11.5", "PUBLIC_WEB", "APACHE2", "en", 0, 3, 4,
                        new float[] {0.8f, 0f, 0.2f}, null, 102, 103, ChunkKind.TABLE, 2));
        SearchRequest request = new SearchRequest(
                "lock table", 5, "hybrid", "db2-luw", "en", null, 200);
        float[] queryVector = new float[] {1f, 0f, 0f};

        double offTableScore;
        try (LuceneSearchIndex off = tableBoostIndex("table-off", 0.0, List.of())) {
            off.indexChunks(chunks);
            off.commitAndRefresh();
            var result = off.search(request, queryVector);
            assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(10L, 11L);
            offTableScore = result.hits().get(1).score();
        }

        try (LuceneSearchIndex on = tableBoostIndex("table-on", 1.0, List.of("db2-luw"))) {
            on.indexChunks(chunks);
            on.commitAndRefresh();
            var result = on.search(request, queryVector);
            assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(11L, 10L);
            SearchHit table = result.hits().get(0);
            assertThat(table.chunkKind()).isEqualTo("table");
            assertThat(table.scoreBoost()).isGreaterThan(1.0);
            assertThat(table.score()).isGreaterThan(offTableScore);
            assertThat(table.score())
                    .isCloseTo(table.rawScore() * table.scoreBoost(), within(1e-9));
        }

        try (LuceneSearchIndex filtered = tableBoostIndex(
                "table-filtered", 1.0, List.of("cics"))) {
            filtered.indexChunks(chunks);
            filtered.commitAndRefresh();
            var result = filtered.search(request, queryVector);
            assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(10L, 11L);
        }

        try (LuceneSearchIndex gated = tableBoostIndex(
                "table-gated", 1.0, List.of(), List.of("table entry"))) {
            gated.indexChunks(chunks);
            gated.commitAndRefresh();
            var withoutIntent = gated.search(request, queryVector);
            assertThat(withoutIntent.hits()).extracting(SearchHit::chunkId)
                    .containsExactly(10L, 11L);
            var withIntent = gated.search(new SearchRequest(
                    "which table entry lists lock table", 5, "hybrid", "db2-luw", "en",
                    null, 200), queryVector);
            assertThat(withIntent.hits()).extracting(SearchHit::chunkId)
                    .containsExactly(11L, 10L);
        }
    }

    @Test
    void keywordScoresCarryNoBoost() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE statement",
                            "Db2 > SQL Reference > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive lock.", "db2-luw", 1, 2)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-luw", null, null, 200));

            assertThat(result.mode()).isEqualTo("keyword");
            assertThat(result.hits()).isNotEmpty().allSatisfy(hit -> {
                assertThat(hit.rawScore()).isEqualTo(hit.score());
                assertThat(hit.scoreBoost()).isEqualTo(1.0);
            });
        }
    }

    @Test
    void mixedProductQueryDoesNotApplyIbmHeadingRerank() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunkWithHeadingVector(10L, 1L, "Spring Batch",
                            "Spring Boot > Spring Batch",
                            "spring batch jobs", "spring-boot",
                            new float[] {0f, 0f, 1f}, new float[] {0f, 1f, 0f}),
                    chunkWithHeadingVector(11L, 2L, "QMF batch",
                            "z/OS > QMF batch execution",
                            "batch execution", "zos",
                            new float[] {1f, 0f, 0f}, new float[] {1f, 0f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "Spring Batch", 5, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});

            // BM25 rank 1 (Spring) and vector rank 1 (z/OS) tie in RRF. Without
            // an explicit IBM product, the z/OS heading overlap must not lift it.
            assertThat(result.hits()).extracting(hit -> hit.chunkId()).startsWith(10L);
        }
    }

    @Test
    void headingWeightZeroKeepsTheBm25Order() throws Exception {
        try (LuceneSearchIndex index = index(0.7, 0.0)) {
            index.indexChunks(List.of(
                    chunkWithHeadingVector(10L, 1L, "LOCK TABLE statement",
                            "Db2 > SQL Reference > LOCK TABLE",
                            "lock table lock table acquires an exclusive lock", "db2-luw",
                            new float[] {0f, 0f, 1f}, new float[] {0f, 1f, 0f}),
                    chunkWithHeadingVector(11L, 1L, "Table lock overview",
                            "Db2 > Locking > Table lock",
                            "table lock overview for readers", "db2-luw",
                            new float[] {0f, 0f, 1f}, new float[] {1f, 0f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 5, "hybrid", "db2-luw", null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.hits()).extracting(hit -> hit.chunkId())
                    .startsWith(10L);
        }
    }

    @Test
    void hybridFallsBackWhenIndexHasNoVectorsYet() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(chunk(10L, 1L, "A", "A", "alpha beta", "demo", 1, 2)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "alpha", 5, "hybrid", null, null, null, 200), new float[] {1f, 0f, 0f});

            assertThat(result.mode()).isEqualTo("keyword");
            assertThat(result.hits()).hasSize(1);
        }
    }

    @Test
    void rejectsVectorDimensionMismatch() throws Exception {
        try (LuceneSearchIndex index = index()) {
            IndexedChunk wrong = chunk(10L, 1L, "A", "A", "alpha", "demo", 1, 2,
                    new float[] {1f, 0f});

            org.assertj.core.api.Assertions.assertThatThrownBy(() -> index.indexChunks(List.of(wrong)))
                    .isInstanceOf(IllegalArgumentException.class)
                    .hasMessageContaining("kb.embedding.dim");
        }
    }

    @Test
    void exposesPageRangesAndOmitsThemWhenUnknown() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    new IndexedChunk(10L, "hash-10", 1L, "https://example.test/1", "LOCK TABLE",
                            "Db2 > SQL > LOCK TABLE",
                            "LOCK TABLE table-name IN EXCLUSIVE MODE acquires a table lock.",
                            "db2-luw", "11.5", "IBM_DOCS", "IBM_INTERNAL", "en", 0, 42, 58, null,
                            null, 412, 415),
                    new IndexedChunk(11L, "hash-11", 2L, "https://example.test/2", "JdbcTemplate",
                            "Spring Boot > Data > JdbcTemplate",
                            "JdbcTemplate simplifies JDBC access and exception translation.",
                            "spring-boot", "3.5", "PUBLIC_WEB", "APACHE2", "en", 0, 7, 20, null,
                            null, null, null)));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-luw", null, null, 200));

            assertThat(result.hits()).hasSize(1);
            assertThat(result.hits().get(0).pageFrom()).isEqualTo(412);
            assertThat(result.hits().get(0).pageTo()).isEqualTo(415);
            assertThat(result.hits().get(0).pageRange()).isEqualTo("412-415");

            var spring = index.search(new SearchRequest(
                    "jdbc", 5, "keyword", "spring-boot", null, null, 200));
            assertThat(spring.hits()).hasSize(1);
            assertThat(spring.hits().get(0).hasPages()).isFalse();
            assertThat(spring.hits().get(0).pageRange()).isNull();
        }
    }

    @Test
    void deletesByDocument() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(1L, 7L, "A", "A", "alpha beta gamma", "demo", 1, 3),
                    chunk(2L, 7L, "B", "B", "delta epsilon", "demo", 4, 6),
                    chunk(3L, 8L, "C", "C", "alpha omega", "demo", 1, 2)));
            index.commitAndRefresh();
            assertThat(index.stats().chunkCount()).isEqualTo(3);

            index.deleteDocument(7L);
            index.commitAndRefresh();
            assertThat(index.stats().chunkCount()).isEqualTo(1);

            var result = index.search(new SearchRequest("alpha", 5, "keyword", null, null, null, 200));
            assertThat(result.hits()).extracting(hit -> hit.docId()).containsExactly(8L);
        }
    }

    @Test
    void returnsTheWholeRetrievalWindowForPaging() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "Alpha one", "m > one", "alpha beta gamma", "demo", 1, 2),
                    chunk(11L, 2L, "Alpha two", "m > two", "alpha beta gamma", "demo", 3, 4),
                    chunk(12L, 3L, "Alpha three", "m > three", "alpha beta gamma", "demo", 5, 6),
                    chunk(13L, 4L, "Alpha four", "m > four", "alpha beta gamma", "demo", 7, 8),
                    chunk(14L, 5L, "Alpha five", "m > five", "alpha beta gamma", "demo", 9, 10)));
            index.commitAndRefresh();

            var firstWindow = index.search(new SearchRequest(
                    "alpha", 2, "keyword", null, null, null, 200, 0, null));
            var deepWindow = index.search(new SearchRequest(
                    "alpha", 2, "keyword", null, null, null, 200, 2, null));

            // retrievalSize() = offset + topK; the index returns that window and
            // never slices pages itself.
            assertThat(firstWindow.hits()).hasSize(2);
            assertThat(deepWindow.hits()).hasSize(4);
            assertThat(deepWindow.hits().stream().map(hit -> hit.chunkId()).limit(2).toList())
                    .containsExactlyElementsOf(firstWindow.hits().stream()
                            .map(hit -> hit.chunkId()).toList());
            assertThat(firstWindow.totalMatches()).isEqualTo(5);
        }
    }

    @Test
    void bm25TopHitSurvivesHybridFusion() throws Exception {
        // Lambda 1.0 keeps the fused order visible: the only mechanism that
        // could hide chunk 10 is the per-document cap, because two chunks of
        // the same document fuse higher (BM25 siblings + KNN).
        try (LuceneSearchIndex index = index(1.0, 0.0)) {
            index.indexChunks(List.of(
                    // BM25 top-1 and deliberately absent from the vector branch.
                    chunk(10L, 1L, "LINK", "CICS > LINK",
                            "alpha beta gamma delta epsilon", "demo", 1, 2),
                    chunk(11L, 1L, "LINK", "CICS > LINK",
                            "alpha beta gamma delta epsilon padding words making it longer",
                            "demo", 3, 4, new float[] {1f, 0f, 0f}),
                    chunk(12L, 1L, "LINK", "CICS > LINK",
                            "alpha beta gamma delta epsilon other padding words, more of them",
                            "demo", 5, 6, new float[] {0.99f, 0.01f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "alpha beta gamma delta epsilon", 5, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.mode()).isEqualTo("hybrid");
            // The lexical anchor survives even though its document is capped;
            // without the anchor, chunk 10 would be dropped by the cap of 2.
            assertThat(result.hits()).extracting(hit -> hit.chunkId())
                    .containsExactly(11L, 12L, 10L);
            assertThat(result.totalMatches()).isEqualTo(3);
        }
    }

    @Test
    void hybridTotalMatchesStaysExactForAnchoredDocuments() throws Exception {
        try (LuceneSearchIndex index = index(1.0, 0.0)) {
            index.indexChunks(List.of(
                    // Doc 1: anchor 10 is BM25-only; 11 and 12 are vector-backed
                    // siblings that fill the cap of 2 before the anchor is taken.
                    chunk(10L, 1L, "LINK", "CICS > LINK",
                            "alpha beta gamma delta epsilon", "demo", 1, 2),
                    chunk(11L, 1L, "LINK", "CICS > LINK",
                            "alpha beta gamma delta epsilon padding words making it longer",
                            "demo", 3, 4, new float[] {1f, 0f, 0f}),
                    chunk(12L, 1L, "LINK", "CICS > LINK",
                            "alpha beta gamma delta epsilon other padding words, more of them",
                            "demo", 5, 6, new float[] {0.99f, 0.01f, 0f}),
                    chunk(20L, 2L, "Alpha", "Manual > Alpha", "alpha beta gamma",
                            "demo", 7, 8, new float[] {0.9f, 0.1f, 0f}),
                    chunk(30L, 3L, "Alpha", "Manual > Alpha", "alpha beta gamma",
                            "demo", 9, 10, new float[] {0.8f, 0.2f, 0f})));
            index.commitAndRefresh();

            var narrow = index.search(new SearchRequest(
                    "alpha beta gamma delta epsilon", 1, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});
            var wide = index.search(new SearchRequest(
                    "alpha beta gamma delta epsilon", 20, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});

            // 5 fused candidates: doc 1 contributes cap 2 + anchor = 3, docs 2
            // and 3 one each. The truncated selection must report the same
            // total as the old full select(..., MAX_RESULTS) did.
            assertThat(narrow.hits()).hasSize(1);
            assertThat(narrow.totalMatches()).isEqualTo(5);
            assertThat(wide.hits()).hasSize(5);
            assertThat(wide.totalMatches()).isEqualTo(5);
            assertThat(wide.hits()).extracting(hit -> hit.chunkId())
                    .containsExactly(11L, 12L, 10L, 20L, 30L);
        }
    }

    @Test
    void hybridTotalMatchesMatchesReachableHits() throws Exception {
        try (LuceneSearchIndex index = index(1.0, 0.0)) {
            List<IndexedChunk> chunks = new ArrayList<>();
            long chunkId = 100L;
            for (long docId = 1; docId <= 6; docId++) {
                for (int part = 0; part < 3; part++) {
                    chunks.add(chunk(chunkId++, docId, "Alpha", "Manual > Alpha",
                            "alpha beta gamma", "demo", 1, 2, new float[] {1f, 0f, 0f}));
                }
            }
            index.indexChunks(chunks);
            index.commitAndRefresh();

            var narrow = index.search(new SearchRequest("alpha", 3, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});
            var wide = index.search(new SearchRequest("alpha", 10, "hybrid", null, null, null, 200),
                    new float[] {1f, 0f, 0f});
            var deep = index.search(new SearchRequest(
                    "alpha", 5, "hybrid", null, null, null, 200, 10, null),
                    new float[] {1f, 0f, 0f});

            assertThat(narrow.hits()).hasSize(3);
            // 18 fused candidates, cap 2 over 6 documents => 12 reachable.
            assertThat(narrow.totalMatches()).isEqualTo(12);
            assertThat(narrow.candidateMatches()).isEqualTo(18);
            // The total is independent of the requested window.
            assertThat(wide.hits()).hasSize(10);
            assertThat(wide.totalMatches()).isEqualTo(12);
            assertThat(wide.candidateMatches()).isEqualTo(18);
            assertThat(deep.totalMatches()).isEqualTo(12);
            assertThat(deep.hits()).hasSize(12);
        }
    }

    @Test
    void totalMatchesIsIndependentOfTopKAndOffset() throws Exception {
        try (LuceneSearchIndex index = index(1.0, 0.0)) {
            List<IndexedChunk> chunks = new ArrayList<>();
            long chunkId = 300L;
            for (long docId = 1; docId <= 8; docId++) {
                for (int part = 0; part < 3; part++) {
                    chunks.add(chunk(chunkId++, docId, "Alpha", "Manual > Alpha",
                            "alpha beta gamma", "demo", 1, 2, new float[] {1f, 0f, 0f}));
                }
            }
            index.indexChunks(chunks);
            index.commitAndRefresh();

            // 24 candidates, cap 2 over 8 documents => 16 reachable. The fixed
            // candidate pool is larger than every requested window here.
            long keywordTotal = -1;
            long keywordCandidates = -1;
            long hybridTotal = -1;
            long hybridCandidates = -1;
            for (int topK : new int[] {1, 5, 20}) {
                for (int offset : new int[] {0, 5}) {
                    String where = "topK=" + topK + ", offset=" + offset;
                    var keyword = index.search(new SearchRequest(
                            "alpha", topK, "keyword", null, null, null, 200, offset, null));
                    var hybrid = index.search(new SearchRequest(
                            "alpha", topK, "hybrid", null, null, null, 200, offset, null),
                            new float[] {1f, 0f, 0f});

                    if (keywordTotal < 0) {
                        keywordTotal = keyword.totalMatches();
                        keywordCandidates = keyword.candidateMatches();
                        hybridTotal = hybrid.totalMatches();
                        hybridCandidates = hybrid.candidateMatches();
                        assertThat(keywordTotal).isEqualTo(16);
                        assertThat(keywordCandidates).isEqualTo(24);
                        assertThat(hybridTotal).isEqualTo(16);
                        assertThat(hybridCandidates).isEqualTo(24);
                    }
                    assertThat(keyword.totalMatches()).as("keyword total at %s", where)
                            .isEqualTo(keywordTotal);
                    assertThat(keyword.candidateMatches()).as("keyword candidates at %s", where)
                            .isEqualTo(keywordCandidates);
                    assertThat(hybrid.totalMatches()).as("hybrid total at %s", where)
                            .isEqualTo(hybridTotal);
                    assertThat(hybrid.candidateMatches()).as("hybrid candidates at %s", where)
                            .isEqualTo(hybridCandidates);
                }
            }
        }
    }

    @Test
    void evidenceWindowIsIndependentOfTopK() throws Exception {
        try (LuceneSearchIndex index = index(1.0, 0.0)) {
            List<IndexedChunk> chunks = new ArrayList<>();
            long chunkId = 400L;
            for (long docId = 1; docId <= 3; docId++) {
                for (int part = 0; part < 3; part++) {
                    chunks.add(chunk(chunkId, docId, "Alpha", "Manual > Alpha",
                            "alpha beta gamma chunk " + chunkId, "demo", 1, 2,
                            new float[] {1f, 0f, 0f}));
                    chunkId++;
                }
            }
            index.indexChunks(chunks);
            index.commitAndRefresh();

            // 9 candidates, cap 2 over 3 documents => 6 reachable, so the first
            // five hits are always available to the answerability gate.
            for (String mode : new String[] {"keyword", "vector", "hybrid"}) {
                var narrow = index.search(new SearchRequest(
                        "alpha", 1, mode, null, null, null, 200), new float[] {1f, 0f, 0f});
                var wide = index.search(new SearchRequest(
                        "alpha", 10, mode, null, null, null, 200), new float[] {1f, 0f, 0f});

                assertThat(narrow.totalMatches()).as("%s total", mode).isEqualTo(6);
                assertThat(wide.totalMatches()).as("%s total", mode).isEqualTo(6);
                assertThat(narrow.evidence()).as("%s evidence", mode).isNotNull();
                assertThat(wide.evidence()).as("%s evidence", mode).isNotNull();
                assertThat(narrow.evidence().window()).as("%s window", mode)
                        .isEqualTo(wide.evidence().window());
                assertThat(narrow.evidence().topHit()).as("%s focus", mode)
                        .isEqualTo(wide.evidence().topHit());
                // top_k=1 only materialises one hit, but the gate still sees five.
                assertThat(narrow.hits()).as("%s page", mode).hasSize(1);
                assertThat(narrow.evidence().window().split("\n", -1))
                        .as("%s evidence lines", mode).hasSize(15);
                // The focus is the rank-1 chunk, not a body from the page tail.
                assertThat(narrow.evidence().topHit())
                        .as("%s rank-1 focus", mode)
                        .isEqualTo("Alpha\nManual > Alpha\nalpha beta gamma chunk "
                                + narrow.hits().get(0).chunkId());
            }
        }
    }

    @Test
    void pagingIsStableAndNonOverlapping() throws Exception {
        try (LuceneSearchIndex index = index(1.0, 0.0)) {
            List<IndexedChunk> chunks = new ArrayList<>();
            long chunkId = 200L;
            for (long docId = 1; docId <= 8; docId++) {
                for (int part = 0; part < 2; part++) {
                    chunks.add(chunk(chunkId++, docId, "Alpha", "Manual > Alpha",
                            "alpha beta", "demo", 1, 2, new float[] {1f, 0f, 0f}));
                }
            }
            index.indexChunks(chunks);
            index.commitAndRefresh();

            List<Long> paged = new ArrayList<>();
            for (int offset : new int[] {0, 5, 10, 15}) {
                var outcome = index.search(new SearchRequest(
                        "alpha", 5, "hybrid", null, null, null, 200, offset, null),
                        new float[] {1f, 0f, 0f});
                int from = Math.min(offset, outcome.hits().size());
                List<Long> page = outcome.hits()
                        .subList(from, Math.min(from + 5, outcome.hits().size())).stream()
                        .map(hit -> hit.chunkId())
                        .toList();
                assertThat(page).as("page at offset %d", offset).isNotEmpty();
                assertThat(outcome.totalMatches()).as("total at offset %d", offset).isEqualTo(16);
                paged.addAll(page);
            }
            assertThat(paged).hasSize(16).doesNotHaveDuplicates();

            // The reported defect: total_matches claimed hits that no offset
            // could deliver. Every offset below the total must yield a page.
            for (int offset = 0; offset <= 15; offset++) {
                var single = index.search(new SearchRequest(
                        "alpha", 1, "hybrid", null, null, null, 200, offset, null),
                        new float[] {1f, 0f, 0f});
                int from = Math.min(offset, single.hits().size());
                assertThat(single.hits())
                        .as("offset %d of %d", offset, single.totalMatches())
                        .hasSizeGreaterThan(from);
                assertThat(single.totalMatches()).isEqualTo(16);
            }
        }
    }

    @Test
    void hybridExposesKeywordAndVectorBranchRanks() throws Exception {
        try (LuceneSearchIndex index = index(1.0, 0.0)) {
            index.indexChunks(List.of(
                    // BM25 only: no vector stored, so KNN cannot return it.
                    chunk(10L, 1L, "Alpha", "Manual > Alpha",
                            "alpha beta gamma", "db2-luw", 1, 2),
                    // Vector only: no query term in the body.
                    chunk(11L, 2L, "Metadata", "Manual > Metadata",
                            "delta epsilon zeta", "db2-luw", 3, 4,
                            new float[] {1f, 0f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "alpha beta", 5, "hybrid", "db2-luw", null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.mode()).isEqualTo("hybrid");
            assertThat(result.hits()).extracting(hit -> hit.chunkId())
                    .containsExactlyInAnyOrder(10L, 11L);
            var bm25Only = result.hits().stream()
                    .filter(hit -> hit.chunkId() == 10L).findFirst().orElseThrow();
            var vectorOnly = result.hits().stream()
                    .filter(hit -> hit.chunkId() == 11L).findFirst().orElseThrow();
            assertThat(bm25Only.keywordRank()).isEqualTo(1);
            assertThat(bm25Only.vectorRank()).isNull();
            assertThat(vectorOnly.keywordRank()).isNull();
            assertThat(vectorOnly.vectorRank()).isEqualTo(1);
        }
    }

    @Test
    void minLexicalOverlapDropsVectorOnlyHitsWithoutQueryTerms() throws Exception {
        try (LuceneSearchIndex index = indexWithOverlap(1)) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "Restart", "Spring Batch > Restart",
                            "restart the job from the last checkpoint", "spring-batch", 1, 2,
                            new float[] {0f, 0f, 1f}),
                    chunk(11L, 2L, "Archiving", "Spring Batch > Archiving",
                            "metadata schema archiving", "spring-batch", 3, 4,
                            new float[] {1f, 0f, 0f}),
                    chunk(12L, 3L, "Restart step", "Spring Batch > Step",
                            "restart a failed step", "spring-batch", 5, 6,
                            new float[] {0.9f, 0.1f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "restart", 5, "hybrid", "spring-batch", null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.mode()).isEqualTo("hybrid");
            assertThat(result.hits()).extracting(hit -> hit.chunkId())
                    .contains(10L, 12L)
                    .doesNotContain(11L);
        }
    }

    @Test
    void minLexicalOverlapIsOffByDefault() throws Exception {
        try (LuceneSearchIndex index = indexWithOverlap(0)) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "Restart", "Spring Batch > Restart",
                            "restart the job from the last checkpoint", "spring-batch", 1, 2,
                            new float[] {0f, 0f, 1f}),
                    chunk(11L, 2L, "Archiving", "Spring Batch > Archiving",
                            "metadata schema archiving", "spring-batch", 3, 4,
                            new float[] {1f, 0f, 0f}),
                    chunk(12L, 3L, "Restart step", "Spring Batch > Step",
                            "restart a failed step", "spring-batch", 5, 6,
                            new float[] {0.9f, 0.1f, 0f})));
            index.commitAndRefresh();

            var result = index.search(new SearchRequest(
                    "restart", 5, "hybrid", "spring-batch", null, null, 200),
                    new float[] {1f, 0f, 0f});

            assertThat(result.hits()).extracting(hit -> hit.chunkId()).contains(11L);
        }
    }

    private LuceneSearchIndex indexWithOverlap(int minLexicalOverlap) {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene-overlap-" + minLexicalOverlap).toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setRrfK(60);
        properties.getSearch().setHeadingVectorBoost(0.0);
        properties.getSearch().setMmrLambda(1.0);
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getSearch().setMinLexicalOverlap(minLexicalOverlap);
        properties.getEmbedding().setDim(DIM);
        return new LuceneSearchIndex(properties);
    }

    @Test
    void filtersByProductVersion() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunkWithVersion(10L, 1L, "LOCK TABLE", "db2-luw", "11.5", 1, 2),
                    chunkWithVersion(11L, 2L, "LOCK TABLE", "db2-luw", "12", 3, 4)));
            index.commitAndRefresh();

            var v115 = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-luw", null, null, 200, 0, "11.5"));

            assertThat(v115.hits()).extracting(hit -> hit.docId()).containsExactly(1L);

            var unfiltered = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-luw", null, null, 200));
            assertThat(unfiltered.hits()).hasSize(2);
        }
    }

    @Test
    void versionFilterIsCaseInsensitiveForMixedCaseVersions() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(
                    chunkWithVersion(10L, 1L, "LOCK TABLE", "db2-luw", "RC1", 1, 2),
                    chunkWithVersion(11L, 2L, "LOCK TABLE", "db2-luw", "11.5", 3, 4)));
            index.commitAndRefresh();

            var lower = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-luw", null, null, 200, 0, "rc1"));
            var exact = index.search(new SearchRequest(
                    "lock table", 5, "keyword", "db2-luw", null, null, 200, 0, "RC1"));

            assertThat(lower.hits()).extracting(hit -> hit.docId()).containsExactly(1L);
            assertThat(exact.hits()).extracting(hit -> hit.docId()).containsExactly(1L);
        }
    }

    @Test
    void concurrentSearchAndStatsWaitForTheRebuildSwapWithoutFailing() throws Exception {
        AtomicInteger opens = new AtomicInteger();
        CountDownLatch enteredSwap = new CountDownLatch(1);
        CountDownLatch releaseSwap = new CountDownLatch(1);
        LuceneSearchIndex.IndexOpenCheck hook = directory -> {
            if (opens.incrementAndGet() >= 2) {
                enteredSwap.countDown();
                try {
                    if (!releaseSwap.await(5, TimeUnit.SECONDS)) {
                        throw new IOException("swap release timed out");
                    }
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IOException("interrupted while holding the swap", e);
                }
            }
        };
        try (LuceneSearchIndex index = new LuceneSearchIndex(
                lifecycleProperties("lucene-lifecycle-race"), hook)) {
            index.indexChunks(List.of(chunk(1L, 1L, "Old manual", "Old manual > A",
                    "alpha old text", "demo", 1, 2)));
            index.commitAndRefresh();

            ExecutorService pool = Executors.newFixedThreadPool(3);
            try {
                Future<?> rebuild = pool.submit(() -> {
                    try {
                        index.rebuild(consumer -> consumer.accept(List.of(chunk(2L, 2L,
                                "New manual", "New manual > A", "alpha new text", "demo", 3, 4))));
                    } catch (IOException e) {
                        throw new RuntimeException(e);
                    }
                });
                assertThat(enteredSwap.await(5, TimeUnit.SECONDS)).isTrue();

                Future<SearchOutcome> search = pool.submit(() -> index.search(
                        new SearchRequest("alpha", 5, "keyword", null, null, null, 200)));
                Future<SearchIndex.IndexStats> stats = pool.submit(index::stats);
                releaseSwap.countDown();

                rebuild.get(5, TimeUnit.SECONDS);
                SearchOutcome outcome = search.get(5, TimeUnit.SECONDS);
                assertThat(outcome.hits()).extracting(SearchHit::chunkId).contains(2L);
                assertThat(stats.get(5, TimeUnit.SECONDS).chunkCount()).isEqualTo(1L);
            } finally {
                releaseSwap.countDown();
                pool.shutdownNow();
            }
        }
    }

    @Test
    void failedRebuildOpenRestoresThePreviousSearchableIndex() throws Exception {
        AtomicBoolean failNextOpen = new AtomicBoolean(false);
        LuceneSearchIndex.IndexOpenCheck hook = directory -> {
            if (failNextOpen.compareAndSet(true, false)) {
                throw new IOException("forced open failure");
            }
        };
        try (LuceneSearchIndex index = new LuceneSearchIndex(
                lifecycleProperties("lucene-failed-open"), hook)) {
            index.indexChunks(List.of(chunk(1L, 1L, "Old manual", "Old manual > A",
                    "alpha old text", "demo", 1, 2)));
            index.commitAndRefresh();
            failNextOpen.set(true);

            assertThatThrownBy(() -> index.rebuild(consumer -> consumer.accept(List.of(
                    chunk(2L, 2L, "New manual", "New manual > A", "beta new text",
                            "demo", 3, 4)))))
                    .isInstanceOf(IOException.class)
                    .hasMessageContaining("forced open failure");

            assertThat(index.stats().chunkCount()).isEqualTo(1L);
            SearchOutcome oldSearch = index.search(
                    new SearchRequest("alpha", 5, "keyword", null, null, null, 200));
            assertThat(oldSearch.hits()).extracting(SearchHit::chunkId).containsExactly(1L);
            SearchOutcome newSearch = index.search(
                    new SearchRequest("beta", 5, "keyword", null, null, null, 200));
            assertThat(newSearch.hits()).isEmpty();
        }
    }

    @Test
    void multiProductHeadPromotionIsStableAcrossPagesAndKeepsTotalMatchesExact()
            throws Exception {
        List<IndexedChunk> chunks = multiProductChunks();
        try (LuceneSearchIndex natural = new LuceneSearchIndex(
                pagingProperties("lucene-mp-natural", false))) {
            natural.indexChunks(chunks);
            natural.commitAndRefresh();
            var outcome = natural.search(new SearchRequest("CICS Db2 lock table", 20, "hybrid",
                    null, null, null, 200, 0, null), new float[] {1f, 0f, 0f});
            List<Long> naturalIds = outcome.hits().stream().map(SearchHit::chunkId).toList();
            assertThat(naturalIds.indexOf(200L)).isGreaterThanOrEqualTo(10);
        }

        try (LuceneSearchIndex index = new LuceneSearchIndex(
                pagingProperties("lucene-mp-promoted", true))) {
            index.indexChunks(chunks);
            index.commitAndRefresh();
            float[] queryVector = {1f, 0f, 0f};
            var wide = index.search(new SearchRequest("CICS Db2 lock table", 20, "hybrid",
                    null, null, null, 200, 0, null), queryVector);
            List<Long> wideIds = wide.hits().stream().map(SearchHit::chunkId).toList();
            assertThat(wideIds).hasSize(16).doesNotHaveDuplicates();
            assertThat(wideIds.subList(0, 10)).contains(200L);

            var page1 = index.search(new SearchRequest("CICS Db2 lock table", 10, "hybrid",
                    null, null, null, 200, 0, null), queryVector);
            var page2 = index.search(new SearchRequest("CICS Db2 lock table", 10, "hybrid",
                    null, null, null, 200, 10, null), queryVector);
            List<Long> page1Ids = page1.hits().stream().map(SearchHit::chunkId).toList();
            List<Long> page2Full = page2.hits().stream().map(SearchHit::chunkId).toList();
            List<Long> page2Ids = page2Full.subList(Math.min(10, page2Full.size()),
                    page2Full.size());
            List<Long> combined = new ArrayList<>(page1Ids);
            combined.addAll(page2Ids);

            assertThat(combined).containsExactlyElementsOf(wideIds);
            assertThat(combined).doesNotHaveDuplicates();
            var narrow = index.search(new SearchRequest("CICS Db2 lock table", 5, "hybrid",
                    null, null, null, 200, 0, null), queryVector);
            var offset = index.search(new SearchRequest("CICS Db2 lock table", 5, "hybrid",
                    null, null, null, 200, 5, null), queryVector);
            assertThat(page1.totalMatches()).isEqualTo(wide.totalMatches());
            assertThat(page2.totalMatches()).isEqualTo(wide.totalMatches());
            assertThat(narrow.totalMatches()).isEqualTo(wide.totalMatches());
            assertThat(offset.totalMatches()).isEqualTo(wide.totalMatches());
        }
    }

    private KbProperties lifecycleProperties(String directory) {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve(directory).toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setRrfK(60);
        properties.getSearch().setHeadingVectorBoost(0.0);
        properties.getSearch().setMmrLambda(1.0);
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getEmbedding().setDim(DIM);
        return properties;
    }

    private KbProperties pagingProperties(String directory, boolean multiProductEnabled) {
        KbProperties properties = lifecycleProperties(directory);
        properties.getSearch().setMultiProductScopeEnabled(multiProductEnabled);
        properties.getSearch().setEvidenceSoftBoostWeight(0.0);
        properties.getSearch().setUnscopedHeadingTokenRerankEnabled(false);
        properties.getSearch().setPostgresHeadingTokenRerankEnabled(false);
        return properties;
    }

    private List<IndexedChunk> multiProductChunks() {
        List<IndexedChunk> chunks = new ArrayList<>();
        for (int i = 0; i < 15; i++) {
            chunks.add(chunk(100L + i, i + 1L, "CICS manual", "CICS manual > Locking",
                    "CICS Db2 lock table lock table CICS Db2", "cics", 1, 2,
                    new float[] {1f, 0f, 0f}));
        }
        chunks.add(chunk(200L, 99L, "Db2 manual", "Db2 manual > Locking",
                "lock table", "db2-luw", 1, 2, new float[] {1f, 0f, 0f}));
        return chunks;
    }

    private IndexedChunk chunkWithVersion(long chunkId, long docId, String title, String product,
            String productVersion, int lineStart, int lineEnd) {
        return new IndexedChunk(chunkId, "hash-" + chunkId, docId,
                "https://example.test/" + docId, title, "Manual > " + title,
                "LOCK TABLE table-name IN EXCLUSIVE MODE acquires an exclusive table lock.",
                product, productVersion, "PUBLIC_WEB", "APACHE2", "en", 0, lineStart, lineEnd,
                null);
    }
}
