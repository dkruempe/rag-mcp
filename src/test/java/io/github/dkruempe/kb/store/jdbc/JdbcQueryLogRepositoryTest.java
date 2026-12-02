package io.github.dkruempe.kb.store.jdbc;

import static org.assertj.core.api.Assertions.assertThat;

import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;

import javax.sql.DataSource;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.domain.SearchTimings;
import io.github.dkruempe.kb.store.QueryLogEntry;
import io.github.dkruempe.kb.store.QueryLogRepository.AnswerabilityFillRate;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

/**
 * The query log is the measurement surface for answerability decisions, so every
 * new column must survive the round trip and old-style rows must stay readable
 * with NULLs.
 */
class JdbcQueryLogRepositoryTest {

    private DataSource dataSource;
    private JdbcQueryLogRepository queryLog;

    @BeforeEach
    void setUp() {
        dataSource = memoryDatabase();
        new DatabaseBootstrap(dataSource).afterPropertiesSet();
        queryLog = new JdbcQueryLogRepository(JdbcClient.create(dataSource));
    }

    @Test
    void samplesAreReproducibleAndBounded() {
        for (int i = 0; i < 20; i++) {
            queryLog.log(new QueryLogEntry("q" + i, "hybrid", null, 1, 5, null, null, null,
                    null, null, null, null, null));
        }
        var first = queryLog.sample(5, 7L);
        var second = queryLog.sample(5, 7L);
        assertThat(first).hasSize(5);
        assertThat(first).extracting(io.github.dkruempe.kb.store.QueryLogRepository.QueryLogRow::id)
                .containsExactlyElementsOf(second.stream()
                        .map(io.github.dkruempe.kb.store.QueryLogRepository.QueryLogRow::id).toList());
        assertThat(queryLog.sample(50, 7L)).hasSize(20);
        assertThat(queryLog.sample(0, 7L)).isEmpty();
    }

    @Test
    void roundTripsStageTimingsAndLeavesOldRowsNull() throws Exception {
        queryLog.log(new QueryLogEntry("stage", "hybrid", 1L, 1, 12, "db2",
                true, 0.8, "strict", 101L, "stage", 0.5, "hybrid",
                new SearchTimings(12, 2, 3, 4, null, null, 3, false, false, 1)));

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("""
                        SELECT resolve_ms, embedding_ms, lucene_ms, passage_rerank_ms,
                               cross_encoder_ms, answerability_ms, cache_hit, coalesced, attempts
                          FROM query_log
                        """)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getInt("resolve_ms")).isEqualTo(2);
            assertThat(rs.getInt("embedding_ms")).isEqualTo(3);
            assertThat(rs.getInt("lucene_ms")).isEqualTo(4);
            assertThat(rs.getObject("passage_rerank_ms")).isNull();
            assertThat(rs.getObject("cross_encoder_ms")).isNull();
            assertThat(rs.getInt("answerability_ms")).isEqualTo(3);
            assertThat(rs.getBoolean("cache_hit")).isFalse();
            assertThat(rs.getBoolean("coalesced")).isFalse();
            assertThat(rs.getInt("attempts")).isEqualTo(1);
        }

        var stageSamples = queryLog.stageLatencySamples();
        assertThat(stageSamples).hasSize(1);
        assertThat(stageSamples.get(0).embeddingMs()).isEqualTo(3);
        assertThat(stageSamples.get(0).passageRerankMs()).isNull();
    }

    @Test
    void roundTripsAnswerabilityDecisionColumns() throws Exception {
        queryLog.log(new QueryLogEntry("lock table", "hybrid", 42L, 3, 17, "db2",
                true, 0.87, "term_coverage_v2", 101L, "lock table in exclusive mode",
                0.42, "hybrid"));

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("""
                        SELECT query_text, mode, top_doc_id, hit_count, latency_ms, product,
                               answerable, confidence, answerability_method, top_chunk_id,
                               expanded_query, top_score, result_mode
                          FROM query_log
                        """)) {
            assertThat(rs.next()).isTrue();
            assertThat(rs.getString("query_text")).isEqualTo("lock table");
            assertThat(rs.getString("mode")).isEqualTo("hybrid");
            assertThat(rs.getLong("top_doc_id")).isEqualTo(42L);
            assertThat(rs.getInt("hit_count")).isEqualTo(3);
            assertThat(rs.getInt("latency_ms")).isEqualTo(17);
            assertThat(rs.getString("product")).isEqualTo("db2");
            assertThat(rs.getBoolean("answerable")).isTrue();
            assertThat(rs.getDouble("confidence")).isEqualTo(0.87);
            assertThat(rs.getString("answerability_method")).isEqualTo("term_coverage_v2");
            assertThat(rs.getLong("top_chunk_id")).isEqualTo(101L);
            assertThat(rs.getString("expanded_query"))
                    .isEqualTo("lock table in exclusive mode");
            assertThat(rs.getDouble("top_score")).isEqualTo(0.42);
            assertThat(rs.getString("result_mode")).isEqualTo("hybrid");
            assertThat(rs.next()).isFalse();
        }
    }

    @Test
    void writesNullsForAnEmptyPageAndUnknownVerdict() throws Exception {
        queryLog.log(new QueryLogEntry("nothing matches", "keyword", null, 0, 3, null,
                null, null, null, null, "nothing matches", null, "keyword"));

        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement();
                ResultSet rs = statement.executeQuery("""
                        SELECT top_doc_id, product, answerable, confidence, answerability_method,
                               top_chunk_id, top_score
                          FROM query_log
                        """)) {
            rs.next();
            for (int column = 1; column <= 7; column++) {
                assertThat(rs.getObject(column)).isNull();
            }
        }
    }

    @Test
    void oldStyleRowsKeepNullDecisionColumnsAndDoNotCountAsFilled() throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO query_log (ts, query_text, mode, top_doc_id, hit_count, latency_ms)
                    VALUES (CURRENT_TIMESTAMP, 'legacy', 'keyword', 1, 1, 5)
                    """);
        }
        queryLog.log(new QueryLogEntry("new", "keyword", 1L, 1, 5, "cics",
                false, 0.1, "term_coverage_v1", 7L, "new", 0.2, "keyword"));

        AnswerabilityFillRate rate = queryLog.answerabilityFillRate();
        assertThat(rate.total()).isEqualTo(2);
        assertThat(rate.answerable()).isEqualTo(1);
        assertThat(rate.ratio()).isEqualTo(0.5);
    }

    @Test
    void fillRateOfAnEmptyLogIsZero() {
        assertThat(queryLog.answerabilityFillRate())
                .isEqualTo(new AnswerabilityFillRate(0, 0, 0.0));
    }

    @Test
    void onlineMetricsOfAnEmptyLogAreZero() {
        assertThat(queryLog.onlineQueryCounts())
                .isEqualTo(new io.github.dkruempe.kb.store.QueryLogRepository.OnlineQueryCounts(
                        0, 0, 0, 0));
        assertThat(queryLog.productQueryCounts()).isEmpty();
        assertThat(queryLog.latencySamples()).isEmpty();
    }

    @Test
    void onlineMetricsExcludeNullVerdictsAndKeepNullProductUnscoped() throws Exception {
        try (Connection connection = dataSource.getConnection();
                Statement statement = connection.createStatement()) {
            statement.executeUpdate("""
                    INSERT INTO query_log
                        (ts, query_text, mode, top_doc_id, hit_count, latency_ms, product, answerable)
                    VALUES (CURRENT_TIMESTAMP, 'legacy', 'keyword', NULL, 0, 11, NULL, NULL),
                           (CURRENT_TIMESTAMP, 'new', 'hybrid', 1, 5, 22, 'db2', TRUE)
                    """);
        }

        io.github.dkruempe.kb.store.QueryLogRepository.OnlineQueryCounts counts =
                queryLog.onlineQueryCounts();
        assertThat(counts).isEqualTo(
                new io.github.dkruempe.kb.store.QueryLogRepository.OnlineQueryCounts(2, 1, 1, 1));
        assertThat(queryLog.productQueryCounts()).hasSize(2);
        assertThat(queryLog.latencySamples()).hasSize(2);
    }

    @Test
    void onlineMetricsSupportOneProduct() {
        // Old row without a verdict: counts as a query, not as an answerability sample.
        queryLog.log(new QueryLogEntry("miss", "keyword", null, 0, 10, "db2",
                null, null, null, null, "miss", null, "keyword"));
        queryLog.log(new QueryLogEntry("hit", "hybrid", 1L, 2, 20, "db2",
                false, 0.2, "term_coverage_v1", 7L, "hit", 0.3, "hybrid"));
        queryLog.log(new QueryLogEntry("answered", "hybrid", 2L, 1, 5, "db2",
                true, 0.9, "term_coverage_v1", 8L, "answered", 0.4, "hybrid"));

        io.github.dkruempe.kb.store.QueryLogRepository.OnlineQueryCounts counts =
                queryLog.onlineQueryCounts();
        assertThat(counts).isEqualTo(
                new io.github.dkruempe.kb.store.QueryLogRepository.OnlineQueryCounts(3, 1, 2, 1));
        assertThat(queryLog.productQueryCounts()).containsExactly(
                new io.github.dkruempe.kb.store.QueryLogRepository.ProductQueryCounts(
                        "db2", 3, 1, 2, 1));
        assertThat(queryLog.latencySamples()).hasSize(3);
    }

    @Test
    void onlineMetricsSupportTwoProducts() {
        queryLog.log(new QueryLogEntry("db2 miss", "keyword", null, 0, 10, "db2",
                true, 0.1, "term_coverage_v1", null, "db2 miss", null, "keyword"));
        queryLog.log(new QueryLogEntry("cics hit", "hybrid", 1L, 1, 20, "cics",
                false, 0.2, "term_coverage_v1", 7L, "cics hit", 0.3, "hybrid"));

        assertThat(queryLog.productQueryCounts())
                .extracting(io.github.dkruempe.kb.store.QueryLogRepository.ProductQueryCounts::product)
                .containsExactlyInAnyOrder("db2", "cics");
        assertThat(queryLog.productQueryCounts())
                .filteredOn(row -> "db2".equals(row.product()))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.queries()).isEqualTo(1);
                    assertThat(row.zeroHits()).isEqualTo(1);
                    assertThat(row.answerable()).isEqualTo(1);
                });
    }

    @Test
    void onlineMetricsSqlAlsoRunsOnH2() {
        DataSource h2 = h2Database();
        new DatabaseBootstrap(h2).afterPropertiesSet();
        JdbcQueryLogRepository repository = new JdbcQueryLogRepository(JdbcClient.create(h2));
        repository.log(new QueryLogEntry("miss", "keyword", null, 0, 12, null,
                null, null, null, null, "miss", null, "keyword"));

        assertThat(repository.onlineQueryCounts())
                .isEqualTo(new io.github.dkruempe.kb.store.QueryLogRepository.OnlineQueryCounts(
                        1, 1, 0, 0));
        assertThat(repository.productQueryCounts()).containsExactly(
                new io.github.dkruempe.kb.store.QueryLogRepository.ProductQueryCounts(
                        null, 1, 1, 0, 0));
        assertThat(repository.latencySamples()).containsExactly(
                new io.github.dkruempe.kb.store.QueryLogRepository.LatencySample(null, 12));
    }

    private static DataSource memoryDatabase() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.apache.derby.jdbc.EmbeddedDriver");
        dataSource.setUrl("jdbc:derby:memory:kb-querylog-" + System.nanoTime() + ";create=true");
        return dataSource;
    }

    private static DataSource h2Database() {
        DriverManagerDataSource dataSource = new DriverManagerDataSource();
        dataSource.setDriverClassName("org.h2.Driver");
        dataSource.setUrl("jdbc:h2:mem:kb-querylog-h2-" + System.nanoTime()
                + ";DB_CLOSE_DELAY=-1");
        return dataSource;
    }
}
