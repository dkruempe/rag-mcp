package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.withSettings;

import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.index.LuceneSearchIndex;
import io.github.dkruempe.kb.index.SearchIndex;
import io.github.dkruempe.kb.index.SearchOutcome;
import io.github.dkruempe.kb.index.TermVocabulary;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.rerank.CrossEncoderReranker;
import io.github.dkruempe.kb.rerank.PassageReranker;
import io.github.dkruempe.kb.store.QueryLogEntry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class SearchServiceTest {

    private static final int DIM = 3;

    @TempDir
    Path tempDir;

    @Test
    void exposesSearchTimingsAndPersistsTheSameBreakdown() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(properties());
        try (index) {
            index.indexChunks(List.of(chunk(10L, 1L, "alpha one", 1, 2)));
            index.commitAndRefresh();
            QueryLogRepository queryLog = mock(QueryLogRepository.class);
            SearchService service = new SearchService(index, mock(EmbeddingService.class),
                    expander(), mock(CrossEncoderReranker.class), mock(PassageReranker.class),
                    queryLog, new KbMetrics(new SimpleMeterRegistry()), properties());

            SearchResult result = service.search(request("alpha", 2, 0, null));

            assertThat(result.timings().totalMs()).isGreaterThanOrEqualTo(0);
            assertThat(result.timings().attempts()).isEqualTo(1);
            assertThat(result.timings().luceneMs()).isNotNull();
            assertThat(result.timings().answerabilityMs()).isNotNull();

            ArgumentCaptor<QueryLogEntry> entry = ArgumentCaptor.forClass(QueryLogEntry.class);
            verify(queryLog).log(entry.capture());
            assertThat(entry.getValue().timings().totalMs())
                    .isEqualTo(result.timings().totalMs());
            assertThat(entry.getValue().timings().luceneMs())
                    .isEqualTo(result.timings().luceneMs());
        }
    }

    @Test
    void paginatesRankedHitsAndReportsTruncation() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(properties());
        try (index) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "alpha one", 1, 2),
                    chunk(11L, 2L, "alpha two", 3, 4),
                    chunk(12L, 3L, "alpha three", 5, 6),
                    chunk(13L, 4L, "alpha four", 7, 8),
                    chunk(14L, 5L, "alpha five", 9, 10)));
            index.commitAndRefresh();
            SearchService service = service(index);

            SearchResult first = service.search(request("alpha", 2, 0, null));
            SearchResult second = service.search(request("alpha", 2, 2, null));

            assertThat(first.hits()).extracting(SearchHit::chunkId).hasSize(2);
            assertThat(first.returned()).isEqualTo(2);
            assertThat(first.offset()).isZero();
            assertThat(first.truncated()).isTrue();

            assertThat(second.hits()).extracting(SearchHit::chunkId).hasSize(2);
            assertThat(second.returned()).isEqualTo(2);
            assertThat(second.offset()).isEqualTo(2);
            assertThat(second.truncated()).isTrue();

            List<Long> firstPage = first.hits().stream().map(SearchHit::chunkId).toList();
            List<Long> secondPage = second.hits().stream().map(SearchHit::chunkId).toList();
            assertThat(firstPage).doesNotContainAnyElementsOf(secondPage);

            SearchResult last = service.search(request("alpha", 2, 4, null));
            assertThat(last.hits()).extracting(SearchHit::chunkId).hasSize(1);
            assertThat(last.truncated()).isFalse();
        }
    }

    @Test
    void keepsOffsetAndVersionWhenBuildingTheExpandedRequest() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = mock(QueryExpander.class);
        when(expander.expand(anyString(), any())).thenReturn("lock table");
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(101L, 42L, 1, 2)), 1, "keyword"));
        SearchService service = service(index, expander);

        SearchResult result = service.search(request("lock", 5, 3, "11.5"));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index).search(captured.capture(), any());
        SearchRequest effective = captured.getValue();
        assertThat(effective.query()).isEqualTo("lock table");
        assertThat(effective.offset()).isEqualTo(3);
        assertThat(effective.version()).isEqualTo("11.5");
        // Retrieval widens the window to the fixed ten-hit answerability head
        // while preserving the requested offset.
        assertThat(effective.retrievalSize()).isEqualTo(10);

        assertThat(result.hits()).isEmpty();
        assertThat(result.offset()).isEqualTo(3);
        assertThat(result.totalMatches()).isEqualTo(1);
        // Offset past the only hit: no page left, so nothing is truncated.
        assertThat(result.truncated()).isFalse();
    }

    @Test
    void propagatesTheAnswerabilityVerdictWithoutChangingRetrieval() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(properties());
        try (index) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "alpha one", 1, 2),
                    chunk(11L, 2L, "alpha two", 3, 4),
                    chunk(12L, 3L, "alpha three", 5, 6),
                    chunk(13L, 4L, "alpha four", 7, 8),
                    chunk(14L, 5L, "alpha five", 9, 10)));
            index.commitAndRefresh();
            SearchService service = service(index);

            SearchResult result = service.search(request("alpha", 2, 0, null));

            // Retrieval itself is untouched: same page, same counters.
            assertThat(result.hits()).extracting(SearchHit::chunkId).hasSize(2);
            assertThat(result.returned()).isEqualTo(2);
            assertThat(result.totalMatches()).isEqualTo(5);
            // Every content token of the query is in the returned page.
            assertThat(result.confidence())
                    .isGreaterThanOrEqualTo(Answerability.DEFAULT_THRESHOLD);
            assertThat(result.answerable()).isTrue();
            assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
        }
    }

    @Test
    void titleAndHeadingEvidenceMakesAParaphraseAnswerable() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(properties());
        try (index) {
            index.indexChunks(List.of(new IndexedChunk(900L, "hash-900", 90L,
                    "https://example.test/90", "Spring Boot Reference",
                    "Externalized Configuration",
                    "These settings are imported automatically.", "spring-boot", "3.5",
                    "SPRING_DOCS", "APACHE2", "en", 0, 1, 2, null)));
            index.commitAndRefresh();
            SearchService service = service(index);

            SearchResult result = service.search(new SearchRequest(
                    "Externalized configuration", 5, "keyword", "spring-boot", null, null, 40));

            // The body alone shares no query token; only title and heading do.
            assertThat(result.answerable()).isTrue();
            assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
        }
    }

    @Test
    void strictRuleReportsTheScoreTheDecisionWasBasedOn() throws Exception {
        // Regression for the audit contradiction: the displayed scalar must be
        // the one compared to the threshold. Replacing it with an IDF view made
        // refusals show 100 % and positive German verdicts show 22 %.
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(920L, 42L, 1.0, "The capital city of the country.")),
                1, "keyword"));
        when(index.termStats(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(new SearchIndex.TermStats(1000,
                        java.util.Map.of("capital", 500)));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("What is the capital of France?", 5, 0, null));

        assertThat(result.answerable()).isFalse();
        assertThat(result.confidence()).isEqualTo(result.coverageV1());
        assertThat(result.confidenceBasis())
                .isEqualTo(SearchResult.CONFIDENCE_BASIS_TERM_COVERAGE);

        when(index.termStats(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(SearchIndex.TermStats.UNAVAILABLE);
        SearchResult fallback = service.search(
                request("What is the capital of France?", 5, 0, null));

        assertThat(fallback.confidence()).isEqualTo(fallback.coverageV1());
        assertThat(fallback.confidenceBasis())
                .isEqualTo(SearchResult.CONFIDENCE_BASIS_TERM_COVERAGE);
    }

    @Test
    void answerableResultsMeetTheThresholdTheyWereJudgedAgainst() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(921L, 42L, 1.0, "alpha beta passage")), 1, "keyword"));
        when(index.termStats(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(new SearchIndex.TermStats(1000,
                        java.util.Map.of("alpha", 500, "beta", 500)));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("alpha beta", 5, 0, null));

        assertThat(result.answerable()).isTrue();
        assertThat(result.confidence()).isGreaterThanOrEqualTo(Answerability.DEFAULT_THRESHOLD);
        assertThat(result.confidence()).isEqualTo(result.coverageV1());
        assertThat(result.confidenceBasis())
                .isEqualTo(SearchResult.CONFIDENCE_BASIS_TERM_COVERAGE);
    }

    @Test
    void cobolProductScopeCountsTheUppercaseWhenKeyword() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(productHit(950L, "cobol",
                        "EVALUATE statement WHEN OTHER performs the default action.")),
                1, "keyword"));
        SearchService service = service(index, expander());
        String query = "syntax statement WHEN clause default";

        SearchResult scoped = service.search(new SearchRequest(
                query, 5, "keyword", "cobol", null, null, 200));
        SearchResult unscoped = service.search(request(query, 5, 0, null));

        assertThat(scoped.answerable()).isTrue();
        assertThat(scoped.confidence()).isGreaterThanOrEqualTo(Answerability.DEFAULT_THRESHOLD);
        assertThat(unscoped.answerable()).isFalse();
        assertThat(unscoped.confidence()).isLessThan(Answerability.DEFAULT_THRESHOLD);
    }

    @Test
    void snippetBudgetDoesNotChangeTheAnswerabilityVerdict() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(properties());
        try (index) {
            index.indexChunks(List.of(new IndexedChunk(901L, "hash-901", 91L,
                    "https://example.test/91", "Db2 for z/OS Administration Guide",
                    "Db2 > Utilities > COPY",
                    "The utility copies data into a data set.", "db2-luw", "12",
                    "IBM_DOCS", "IBM_INTERNAL", "en", 0, 1, 2, null)));
            index.commitAndRefresh();
            SearchService service = service(index);

            SearchResult small = service.search(new SearchRequest(
                    "Db2 COPY utility", 5, "keyword", "db2-luw", null, null, 40));
            SearchResult large = service.search(new SearchRequest(
                    "Db2 COPY utility", 5, "keyword", "db2-luw", null, null, 300));

            assertThat(small.answerable()).isEqualTo(large.answerable());
            assertThat(small.confidence()).isEqualTo(large.confidence());
            assertThat(small.answerabilityReason()).isEqualTo(large.answerabilityReason());
        }
    }

    @Test
    void nounOnlyGermanQuestionFlipsToAnswerableAtTheGermanThreshold() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = mock(QueryExpander.class);
        // The glossary expands the noun-only question before retrieval.
        when(expander.expand(anyString(), any())).thenReturn(
                "Datenbank Sperre Zeitüberschreitung timeout database lock");
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(501L, 42L, 1.0,
                        "The database manager holds a lock on the table until the lock timeout "
                                + "expires; a longer wait raises SQLCODE -911.")),
                1, "keyword"));
        SearchService service = service(index, expander);

        SearchResult result = service.search(
                request("Datenbank Sperre Zeitüberschreitung", 5, 0, null));

        // Three of six expanded query tokens in the English evidence: 0.5 is
        // below the English threshold but above the German one.
        assertThat(result.confidence())
                .isGreaterThanOrEqualTo(Answerability.DEFAULT_THRESHOLD_GERMAN)
                .isLessThan(Answerability.DEFAULT_THRESHOLD);
        assertThat(result.answerable()).isTrue();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
    }

    @Test
    void rejectsAnOffCorpusQueryEvenWhenTheScoresLookFine() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(201L, 42L, 1.0, "The COPY utility copies data into a data set."),
                        hit(202L, 43L, 0.9, "REORG rebuilds the index and removes free space.")),
                2, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request(
                "How do I configure TLS termination for a reverse proxy?", 5, 0, null));

        // The hits and their scores are returned unchanged; only the verdict differs.
        assertThat(result.hits()).hasSize(2);
        assertThat(result.hits().get(0).score()).isEqualTo(1.0);
        assertThat(result.answerable()).isFalse();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_LOW_COVERAGE);
        // Zero coverage is still low_coverage, not no_match: the status and
        // reason must describe the same decision.
        assertThat(result.answerabilityStatus())
                .isEqualTo(SearchResult.STATUS_INSUFFICIENT_EVIDENCE);
        assertThat(result.confidence()).isZero();
    }

    @Test
    void answerabilityVerdictDoesNotDependOnTheOffset() throws Exception {
        try (LuceneSearchIndex index = new LuceneSearchIndex(properties())) {
            index.indexChunks(answerabilityFixture());
            index.commitAndRefresh();
            SearchService service = service(index);

            List<SearchResult> pages = new ArrayList<>();
            for (int offset : List.of(0, 5, 10, 20)) {
                pages.add(service.search(db2Request("alpha bravo charlie delta", 5, offset)));
            }

            SearchResult first = pages.get(0);
            assertThat(first.totalMatches()).isEqualTo(25);
            assertThat(first.answerable()).isTrue();
            assertThat(first.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);

            // The verdict belongs to the query, not to the page: every offset
            // must reproduce the same answerable/confidence/reason triple even
            // though the snippets of the deeper pages cover only one token.
            for (SearchResult page : pages) {
                assertThat(page.returned()).isEqualTo(5);
                assertThat(page.answerable()).isEqualTo(first.answerable());
                assertThat(page.confidence()).isEqualTo(first.confidence());
                assertThat(page.answerabilityReason()).isEqualTo(first.answerabilityReason());
            }

            // The pages themselves still differ.
            List<List<Long>> pageChunks = pages.stream()
                    .map(page -> page.hits().stream().map(SearchHit::chunkId).toList())
                    .toList();
            assertThat(pageChunks.stream().flatMap(List::stream).distinct()).hasSize(20);

            // explain() must route the same evidence into the gate.
            SearchService.SearchExplanation explained =
                    service.explain(db2Request("alpha bravo charlie delta", 5, 10));
            assertThat(explained.v1().answerable()).isEqualTo(first.answerable());
            assertThat(explained.v1().confidence()).isEqualTo(first.confidence());
            assertThat(explained.v1().reason()).isEqualTo(first.answerabilityReason());
        }
    }

    @Test
    void answerabilityFeaturesDoNotDependOnTheOffset() throws Exception {
        try (LuceneSearchIndex index = new LuceneSearchIndex(properties())) {
            index.indexChunks(answerabilityFixture());
            index.commitAndRefresh();
            SearchService service = service(index);

            io.github.dkruempe.kb.search.AnswerabilityFeatures first = null;
            for (int offset : List.of(0, 5, 10, 20)) {
                io.github.dkruempe.kb.search.AnswerabilityFeatures features =
                        service.explain(db2Request("alpha bravo charlie delta", 5, offset))
                                .features();
                assertThat(features).isNotNull();
                if (first == null) {
                    first = features;
                } else {
                    // The calibrated gate scores this row; it must not change with paging.
                    assertThat(features).isEqualTo(first);
                }
            }
        }
    }

    @Test
    void answerabilityVerdictDoesNotDependOnTopK() throws Exception {
        try (LuceneSearchIndex index = new LuceneSearchIndex(properties())) {
            index.indexChunks(answerabilityFixture());
            index.commitAndRefresh();
            SearchService service = service(index);

            for (int offset : List.of(0, 10)) {
                SearchResult narrow = service.search(
                        db2Request("alpha bravo charlie delta", 1, offset));
                SearchResult wide = service.search(
                        db2Request("alpha bravo charlie delta", 10, offset));

                assertThat(narrow.hits()).hasSize(1);
                assertThat(wide.hits()).hasSize(10);
                assertThat(narrow.answerable()).isEqualTo(wide.answerable());
                assertThat(narrow.confidence()).isEqualTo(wide.confidence());
                assertThat(narrow.answerabilityReason()).isEqualTo(wide.answerabilityReason());
            }
        }
    }

    @Test
    void strictVerdictSeesTheFixedTenHitHeadIndependentOfTopKAndOffset() throws Exception {
        List<SearchHit> allHits = entityAtRankSevenFixture();
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            int size = Math.min(allHits.size(), request.retrievalSize());
            return new SearchOutcome(allHits.subList(0, size), allHits.size(), "keyword");
        });
        SearchService service = serviceWith(index, expander(), new KbProperties());

        SearchResult narrow = service.search(
                new SearchRequest("What does spring.jpa.ddl-auto do?", 5, "keyword", null,
                        null, null, 200, 0, null));
        SearchResult wide = service.search(
                new SearchRequest("What does spring.jpa.ddl-auto do?", 10, "keyword", null,
                        null, null, 200, 0, null));
        SearchResult offset = service.search(
                new SearchRequest("What does spring.jpa.ddl-auto do?", 5, "keyword", null,
                        null, null, 200, 3, null));

        assertThat(narrow.hits()).hasSize(5);
        assertThat(wide.hits()).hasSize(10);
        assertThat(offset.hits()).hasSize(5);
        assertThat(narrow.totalMatches()).isEqualTo(12);
        assertThat(narrow.returned()).isEqualTo(5);
        assertThat(narrow.truncated()).isTrue();
        for (SearchResult result : List.of(narrow, wide, offset)) {
            assertThat(result.answerable()).isTrue();
            assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
            assertThat(result.answerabilityMethod()).isEqualTo(Answerability.METHOD_STRICT);
        }

        ArgumentCaptor<SearchRequest> fetched = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, times(3)).search(fetched.capture(), any());
        assertThat(fetched.getAllValues())
                .allSatisfy(request -> assertThat(request.retrievalSize()).isEqualTo(10));
    }

    @Test
    void strictChecksProperNounsAgainstTheTopFiveCoverageWindow() throws Exception {
        String query = "How does a Bazel remote cache share action outputs?";
        List<SearchHit> hits = new ArrayList<>();
        for (int index = 0; index < 10; index++) {
            boolean bazelHit = index == 7;
            hits.add(new SearchHit(100L + index, 10L + index,
                    bazelHit ? "Build Support" : "Gradle Build Cache", "uri", "gradle", "1.0",
                    "PUBLIC_WEB", "Apache-2.0", "en",
                    bazelHit ? "Build Support > Bazel" : "Build Cache > Remote Cache", 1.0,
                    bazelHit ? "Run bazel test to execute the tests."
                            : "A remote cache shares action outputs between builds.",
                    1, 20));
        }
        String coverage = "gradle build cache remote cache shares action outputs between builds";
        SearchOutcome outcome = new SearchOutcome(hits, hits.size(), hits.size(), "keyword",
                new SearchOutcome.Evidence(coverage, coverage), java.util.Map.of());
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(outcome);
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoScope(false);
        properties.getSearch().setProductEvidenceEnabled(false);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(new SearchRequest(query, 10, "keyword", null,
                null, null, 1000));

        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_ENTITY_ABSENT);
        assertThat(result.answerable()).isFalse();
    }

    @Test
    void calibratedFeaturesAndVerdictUseTheFixedTenHitHead() throws Exception {
        List<SearchHit> allHits = entityAtRankSevenFixture();
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            int size = Math.min(allHits.size(), request.retrievalSize());
            return new SearchOutcome(allHits.subList(0, size), allHits.size(), "keyword");
        });
        java.util.Map<String, Integer> df = new java.util.LinkedHashMap<>();
        for (String token : List.of("spring.jpa.ddl-auto", "spring.jpa", "spring", "jpa",
                "ddl", "auto")) {
            df.put(token, 50);
        }
        when(index.termStats(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(new SearchIndex.TermStats(1000, df));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule("calibrated");
        SearchService service = serviceWith(index, expander(), properties);
        service.useCalibratedModel(new AnswerabilityModel(
                new double[8], new double[] {1, 1, 1, 1, 1, 1, 1, 1},
                new double[] {2.0, 2.0, 0, 0, 0, 0, 0, 0},
                0.0, 1.0, 0.0, 0.5, null));

        SearchService.SearchExplanation narrow = service.explain(
                new SearchRequest("What does spring.jpa.ddl-auto do?", 5, "keyword", null,
                        null, null, 200, 0, null));
        SearchService.SearchExplanation wide = service.explain(
                new SearchRequest("What does spring.jpa.ddl-auto do?", 10, "keyword", null,
                        null, null, 200, 0, null));
        SearchService.SearchExplanation offset = service.explain(
                new SearchRequest("What does spring.jpa.ddl-auto do?", 5, "keyword", null,
                        null, null, 200, 3, null));

        assertThat(narrow.features()).isNotNull();
        assertThat(narrow.features()).isEqualTo(wide.features());
        assertThat(narrow.features()).isEqualTo(offset.features());
        assertThat(narrow.result().answerable()).isEqualTo(wide.result().answerable());
        assertThat(narrow.result().answerable()).isEqualTo(offset.result().answerable());
        assertThat(narrow.result().answerabilityReason())
                .isEqualTo(wide.result().answerabilityReason());
        assertThat(narrow.result().answerabilityMethod())
                .isEqualTo(AnswerabilityModel.METHOD);
        assertThat(narrow.result().calibrationDegraded()).isFalse();
    }

    @Test
    void sameScopeConflictingValuesDowngradeAnOtherwiseAnswerableResult() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(conflictHit(1L, 1L, "db2-luw", "11.5",
                                "The maximum length is 255 bytes for a key."),
                        conflictHit(2L, 2L, "db2-luw", "11.5",
                                "The maximum length is 32767 bytes for a key.")),
                2, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(new SearchRequest(
                "maximum length", 5, "keyword", "db2-luw", null, null, 200));

        assertThat(result.answerable()).isFalse();
        assertThat(result.answerabilityReason())
                .isEqualTo(Answerability.REASON_CONFLICTING_EVIDENCE);
        assertThat(result.answerabilityStatus())
                .isEqualTo(SearchResult.STATUS_CONFLICTING_EVIDENCE);
        assertThat(result.confidence()).isZero();
    }

    @Test
    void crossProductConflictingValuesStayAnswerable() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(conflictHit(1L, 1L, "db2-luw", "11.5",
                                "The maximum length is 255 bytes for a key."),
                        conflictHit(2L, 2L, "db2-zos", "11.5",
                                "The maximum length is 32767 bytes for a key.")),
                2, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(new SearchRequest(
                "maximum length", 5, "keyword", null, null, null, 200));

        assertThat(result.answerable()).isTrue();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
    }

    @Test
    void crossProductValueConflictIsDetectedCrossScopeAndNotAsSameScopeValue() {
        List<SearchHit> hits = List.of(
                conflictHit(1L, 1L, "db2-luw", "11.5",
                        "The maximum length is 255 bytes for a key."),
                conflictHit(2L, 2L, "db2-zos", "11.5",
                        "The maximum length is 32767 bytes for a key."));

        assertThat(EvidenceClusters.hasUnresolvedSameScopeValueConflict(hits, "maximum length"))
                .isFalse();
    }


    @Test
    void sqlStatementIsTooGeneralAndNeverReportsHighConfidence() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(901L, 42L, 1.0,
                        "SELECT retrieves rows from a table; FROM names the table.")),
                1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("SELECT * FROM table", 5, 0, null));

        assertThat(result.answerable()).isFalse();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_TOO_GENERIC);
        assertThat(result.answerabilityStatus()).isEqualTo(SearchResult.STATUS_TOO_GENERIC);
        // The contradiction from the audit: a refusal must not advertise 100 %.
        assertThat(result.confidence()).isZero();
        assertThat(result.coverageV1()).isZero();
    }

    @Test
    void germanQuestionWithCorrectTopHitIsAnswerable() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = mock(QueryExpander.class);
        when(expander.expand(anyString(), any())).thenReturn("start DB2 subsystem");
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(productHit(902L, "db2-luw",
                        "The db2start command starts the DB2 subsystem.")),
                1, "keyword"));
        SearchService service = service(index, expander);
        SearchRequest request = new SearchRequest(
                "Wie starte ich ein DB2-Subsystem?", 5, "keyword", "db2-luw", null, null, 200);

        SearchResult result = service.search(request);

        assertThat(result.answerable()).isTrue();
        assertThat(result.answerabilityStatus()).isEqualTo(SearchResult.STATUS_ANSWERABLE);
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
        assertThat(result.confidence()).isGreaterThanOrEqualTo(
                Answerability.DEFAULT_THRESHOLD_GERMAN);
    }

    @Test
    void emptyPagePastTheLastHitIsOffsetExhaustedNotUnanswerable() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(301L, 42L, 1.0, "LOCK TABLE acquires an exclusive lock.")),
                1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("lock table", 5, 1, null));

        assertThat(result.hits()).isEmpty();
        assertThat(result.returned()).isZero();
        // The query has hits, the caller simply paged past them. Only the
        // structural emptiness is page-bound; a non-empty page always gets the
        // query's evidence-based verdict.
        assertThat(result.answerable()).isFalse();
        assertThat(result.confidence()).isZero();
        assertThat(result.answerabilityReason())
                .isEqualTo(Answerability.REASON_OFFSET_EXHAUSTED);
    }

    @Test
    void db2QuestionWithCicsTopHitIsNotAnswerable() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(productHit(801L, "cics",
                        "LOCK TABLE acquires an exclusive lock for the transaction.")),
                1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("How do I lock a table in Db2?", 5, 0, null));

        assertThat(result.answerable()).isFalse();
        assertThat(result.confidence()).isZero();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_PRODUCT_MISMATCH);
        // The mismatch is an override of the active gate (strict by default), not
        // a new method.
        assertThat(result.answerabilityMethod()).isEqualTo(Answerability.METHOD_STRICT);
    }

    @Test
    void db2QuestionWithDb2TopHitKeepsTheGateVerdict() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(productHit(802L, "db2-luw",
                        "LOCK TABLE acquires an exclusive lock on the named Db2 table.")),
                1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("How do I lock a table in Db2?", 5, 0, null));

        assertThat(result.answerable()).isTrue();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
        assertThat(result.confidence()).isGreaterThanOrEqualTo(Answerability.DEFAULT_THRESHOLD);
    }

    @Test
    void queryWithoutAProductNameKeepsTheGateVerdict() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(productHit(803L, "cics",
                        "LOCK TABLE acquires an exclusive lock for the transaction.")),
                1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("How do I lock a table?", 5, 0, null));

        assertThat(result.answerable()).isTrue();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
    }

    @Test
    void ambiguousProductQuestionSkipsTheMismatchRule() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(productHit(804L, "cics",
                        "LOCK TABLE acquires an exclusive lock in CICS and Db2.")),
                1, "keyword"));
        // The test exercises product detection, not the exact-entity gate; the
        // CICS hit intentionally does not mention Db2 specifics.
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule("mixed");
        SearchService service = serviceWith(index, expander(), properties);
        String query = "How do I lock a table in CICS and Db2?";

        SearchResult result = service.search(request(query, 5, 0, null));

        // Two products named: no silent pick, so no mismatch override.
        assertThat(ProductScope.detectProducts(query))
                .containsExactlyInAnyOrder("cics", "db2");
        assertThat(result.answerable()).isTrue();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_CONFIDENT);
    }

    @Test
    void concreteDb2PlatformQuestionRejectsAForeignProductHit() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(productHit(806L, "cics",
                        "LOCK TABLE acquires an exclusive lock for the transaction.")),
                1, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule("mixed");
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result =
                service.search(request("How do I lock a table in Db2 for z/OS?", 5, 0, null));

        assertThat(ProductScope.detectProducts("How do I lock a table in Db2 for z/OS?"))
                .containsExactly("db2-zos");
        assertThat(result.effectiveProduct()).isEqualTo("db2-zos");
        assertThat(result.scopeStrategy()).isEqualTo(SearchResult.SCOPE_NAMED_PRODUCT);
        assertThat(result.answerable()).isFalse();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_PRODUCT_MISMATCH);
    }

    @Test
    void productMismatchVerdictIsIndependentOfTheRequestedOffset() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        List<SearchHit> hits = List.of(
                productHit(807L, "cics",
                        "LOCK TABLE acquires an exclusive lock for the transaction."),
                productHit(808L, "db2-luw",
                        "LOCK TABLE acquires an exclusive lock in Db2 for the transaction."));
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                hits, hits.size(), "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule("mixed");
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult first = service.search(request("How do I lock a table in Db2?", 1, 0, null));
        SearchResult second = service.search(request("How do I lock a table in Db2?", 1, 1, null));

        assertThat(first.hits().get(0).product()).isEqualTo("cics");
        assertThat(second.hits().get(0).product()).isEqualTo("db2-luw");
        assertThat(first.answerabilityReason()).isEqualTo(Answerability.REASON_PRODUCT_MISMATCH);
        assertThat(second.answerabilityReason()).isEqualTo(Answerability.REASON_PRODUCT_MISMATCH);
        assertThat(second.answerable()).isEqualTo(first.answerable()).isFalse();
    }

    @Test
    void exposesTheScopeDecisionOnTheResult() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(), 0, "keyword"));
        SearchService service = service(index, expander());

        SearchResult named = service.search(request("How do I lock a table in Db2?", 5, 0, null));
        SearchResult explicit = service.search(new SearchRequest(
                "How do I lock a table in Db2?", 5, "keyword", "cics", null, null, 200));
        SearchResult multi = service.search(request("Spring Batch with Db2", 5, 0, null));
        SearchResult generic = service.search(request("How do I lock a table?", 5, 0, null));

        assertThat(named.effectiveProduct()).isEqualTo("db2");
        assertThat(named.scopeStrategy()).isEqualTo(SearchResult.SCOPE_NAMED_PRODUCT);
        assertThat(named.scopeReason()).isEqualTo("single_product_named");
        assertThat(explicit.scopeStrategy()).isEqualTo(SearchResult.SCOPE_EXPLICIT);
        assertThat(multi.scopeStrategy()).isEqualTo(SearchResult.SCOPE_MULTI_SCOPE);
        assertThat(generic.scopeStrategy()).isEqualTo(SearchResult.SCOPE_UNSCOPED);
    }

    @Test
    void db2AliasAcceptsBothPlatforms() throws Exception {
        for (String product : List.of("db2-luw", "db2-zos")) {
            SearchIndex index = mock(SearchIndex.class);
            when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                    List.of(productHit(805L, product,
                            "LOCK TABLE acquires an exclusive lock on the named Db2 table.")),
                    1, "keyword"));
            SearchService service = service(index, expander());
            // The compatibility alias db2 covers both concrete platforms.
            SearchRequest request = new SearchRequest("How do I lock a table in Db2?", 5,
                    "keyword", "db2", null, null, 200, 0, null);

            SearchResult result = service.search(request);

            assertThat(result.answerable()).as(product).isTrue();
            assertThat(result.answerabilityReason()).as(product)
                    .isEqualTo(Answerability.REASON_CONFIDENT);
        }
    }

    @Test
    void productMismatchDoesNotOverrideOffsetExhausted() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(productHit(806L, "cics", "LOCK TABLE acquires an exclusive lock.")),
                1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("How do I lock a table in Db2?", 5, 1, null));

        assertThat(result.hits()).isEmpty();
        assertThat(result.answerable()).isFalse();
        assertThat(result.confidence()).isZero();
        assertThat(result.answerabilityReason())
                .isEqualTo(Answerability.REASON_OFFSET_EXHAUSTED);
    }

    @Test
    void truncatesLongQueriesBeforeRetrievalAndEcho() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(), 0, "keyword"));
        SearchService service = service(index, expander());
        String longQuery = "x".repeat(2400);

        SearchResult result = service.search(new SearchRequest(
                longQuery, 5, "keyword", null, null, null, 200));

        assertThat(result.query()).hasSize(SearchRequest.MAX_QUERY_LENGTH);
        assertThat(result.expandedQuery()).hasSize(SearchRequest.MAX_QUERY_LENGTH);

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index).search(captured.capture(), any());
        assertThat(captured.getValue().query()).hasSize(SearchRequest.MAX_QUERY_LENGTH);
    }

    @Test
    void canSkipGlossaryExpansion() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = mock(QueryExpander.class);
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(), 0, "keyword"));
        SearchService service = service(index, expander);

        SearchRequest literal = new SearchRequest(
                "sperren tabelle", 5, "keyword", null, null, null, 200, 0, null, false);
        SearchResult result = service.search(literal);

        verify(expander, org.mockito.Mockito.never()).expand(anyString(), any());
        assertThat(result.query()).isEqualTo("sperren tabelle");
        assertThat(result.expandedQuery()).isEqualTo("sperren tabelle");
    }

    @Test
    void hostileBooleanSyntaxBecomesAStructuredInvalidQuery() throws Exception {
        try (LuceneSearchIndex index = new LuceneSearchIndex(properties())) {
            index.indexChunks(List.of(chunk(10L, 1L, "job queue processing", 1, 2)));
            index.commitAndRefresh();
            SearchService service = service(index);

            org.assertj.core.api.Assertions.assertThatThrownBy(
                    () -> service.search(request("job OR AND NOT", 5, 0, null)))
                    .isInstanceOf(SearchException.class)
                    .satisfies(error -> {
                        SearchException searchError = (SearchException) error;
                        assertThat(searchError.code()).isEqualTo(SearchException.INVALID_QUERY);
                        assertThat(searchError.getMessage()).doesNotContain("Search failed");
                    });
        }
    }

    @Test
    void parseFailuresBecomeInvalidQueryWithoutASearchFailedPrefix() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenThrow(new java.io.IOException(
                "Cannot parse query: job OR",
                new org.apache.lucene.queryparser.classic.ParseException("job OR")));
        SearchService service = service(index, expander());

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> service.search(request("job OR", 5, 0, null)))
                .isInstanceOf(SearchException.class)
                .satisfies(error -> {
                    SearchException searchError = (SearchException) error;
                    assertThat(searchError.code()).isEqualTo(SearchException.INVALID_QUERY);
                    assertThat(searchError.getMessage()).doesNotContain("Search failed");
                });
    }

    @Test
    void emptyResultIsNotAnswerable() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(), 0, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("kubernetes ingress", 5, 0, null));

        assertThat(result.answerable()).isFalse();
        assertThat(result.confidence()).isZero();
        assertThat(result.answerabilityReason()).isEqualTo(Answerability.REASON_NO_MATCH);
    }

    @Test
    void doesNotRetryWithoutTheAutoCorrectFlag() throws Exception {
        SearchIndex index = mock(SearchIndex.class, withSettings().extraInterfaces(TermVocabulary.class));
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(), 0, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("savepiont", 5, 0, null));

        verify(index, times(1)).search(any(SearchRequest.class), any());
        verify((TermVocabulary) index, never()).suggest(anyList());
        assertThat(result.expandedQuery()).isEqualTo("savepiont");
    }

    @Test
    void retriesOnceWithAUniqueCorrectionAndReportsItAsExpandedQuery() throws Exception {
        SearchIndex index = mock(SearchIndex.class, withSettings().extraInterfaces(TermVocabulary.class));
        when(((TermVocabulary) index).knows("savepiont")).thenReturn(false);
        when(((TermVocabulary) index).suggest(List.of("savepiont")))
                .thenReturn(List.of("savepoint"));
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(List.of(), 0, "keyword"),
                new SearchOutcome(List.of(hit(801L, 42L, 1.0, "SAVEPOINT releases locks.")),
                        1, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoCorrect(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(request("savepiont", 5, 0, null));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, times(2)).search(captured.capture(), any());
        assertThat(captured.getAllValues().get(0).query()).isEqualTo("savepiont");
        assertThat(captured.getAllValues().get(1).query()).isEqualTo("savepoint");
        assertThat(result.expandedQuery()).isEqualTo("savepoint");
        assertThat(result.hits()).hasSize(1);
    }

    @Test
    void correctsEvenWhenTheOriginalQueryHasHits() throws Exception {
        SearchIndex index = mock(SearchIndex.class,
                withSettings().extraInterfaces(TermVocabulary.class));
        when(((TermVocabulary) index).knows("profle")).thenReturn(false);
        when(((TermVocabulary) index).knows("profile")).thenReturn(true);
        when(((TermVocabulary) index).suggest(List.of("profle")))
                .thenReturn(List.of("profile"));
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(List.of(hit(811L, 42L, 1.0, "a passage about rows")),
                        1, "keyword"),
                new SearchOutcome(List.of(hit(812L, 42L, 1.0, "profiles passage")),
                        1, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoCorrect(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(request("profle", 5, 0, null));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, times(2)).search(captured.capture(), any());
        assertThat(captured.getAllValues().get(0).query()).isEqualTo("profle");
        assertThat(captured.getAllValues().get(1).query()).isEqualTo("profile");
        assertThat(result.expandedQuery()).isEqualTo("profile");
    }

    @Test
    void acceptsACorrectionThatLiftsTheTermIntoTheTopHit() throws Exception {
        SearchIndex index = mock(SearchIndex.class,
                withSettings().extraInterfaces(TermVocabulary.class));
        when(((TermVocabulary) index).knows("savepiont")).thenReturn(false);
        when(((TermVocabulary) index).suggest(List.of("savepiont")))
                .thenReturn(List.of("savepoint"));
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(List.of(hit(821L, 42L, 1.0, "rollback notes")), 1, "keyword"),
                new SearchOutcome(List.of(hit(822L, 43L, 1.0, "SAVEPOINT releases locks.")),
                        1, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoCorrect(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(request("savepiont", 5, 0, null));

        verify(index, times(2)).search(any(SearchRequest.class), any());
        assertThat(result.expandedQuery()).isEqualTo("savepoint");
        assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(822L);
    }

    @Test
    void rejectsACorrectionThatDoesNotChangeTheTopHit() throws Exception {
        SearchIndex index = mock(SearchIndex.class,
                withSettings().extraInterfaces(TermVocabulary.class));
        when(((TermVocabulary) index).knows("savepiont")).thenReturn(false);
        when(((TermVocabulary) index).suggest(List.of("savepiont")))
                .thenReturn(List.of("savepoint"));
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(List.of(hit(831L, 42L, 1.0, "rollback notes")), 1, "keyword"),
                new SearchOutcome(List.of(hit(832L, 43L, 1.0, "rollback notes")), 1, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoCorrect(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(request("savepiont", 5, 0, null));

        verify(index, times(2)).search(any(SearchRequest.class), any());
        assertThat(result.expandedQuery()).isEqualTo("savepiont");
        assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(831L);
    }

    @Test
    void doesNotTurnAnOffCorpusHelmQuestionIntoHelp() throws Exception {
        SearchIndex index = mock(SearchIndex.class,
                withSettings().extraInterfaces(TermVocabulary.class));
        when(((TermVocabulary) index).suggest(anyList())).thenReturn(List.of("help"));
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(List.of(hit(841L, 42L, 1.0, "Kubernetes ingress routing")),
                        1, "keyword"),
                new SearchOutcome(List.of(hit(842L, 43L, 1.0, "Actuator endpoints")),
                        1, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoCorrect(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(
                request("How do I configure a Kubernetes ingress with Helm?", 5, 0, null));

        verify(index, times(2)).search(any(SearchRequest.class), any());
        assertThat(result.expandedQuery())
                .isEqualTo("How do I configure a Kubernetes ingress with Helm?");
        assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(841L);
    }

    @Test
    void rejectsACorrectionThatLosesReachableMatches() throws Exception {
        SearchIndex index = mock(SearchIndex.class,
                withSettings().extraInterfaces(TermVocabulary.class));
        when(((TermVocabulary) index).knows("savepiont")).thenReturn(false);
        when(((TermVocabulary) index).suggest(List.of("savepiont")))
                .thenReturn(List.of("savepoint"));
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(List.of(hit(851L, 42L, 1.0, "rollback notes")), 3, "keyword"),
                new SearchOutcome(List.of(hit(852L, 43L, 1.0, "SAVEPOINT releases locks.")),
                        1, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoCorrect(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(request("savepiont", 5, 0, null));

        verify(index, times(2)).search(any(SearchRequest.class), any());
        assertThat(result.expandedQuery()).isEqualTo("savepiont");
        assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(851L);
    }

    @Test
    void doesNotCorrectWhenEveryTokenIsKnown() throws Exception {
        SearchIndex index = mock(SearchIndex.class,
                withSettings().extraInterfaces(TermVocabulary.class));
        when(((TermVocabulary) index).knows("profile")).thenReturn(true);
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(List.of(hit(813L, 42L, 1.0, "profile passage")),
                        1, "hybrid"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoCorrect(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(request("profile", 5, 0, null));

        verify(index, times(1)).search(any(SearchRequest.class), any());
        verify((TermVocabulary) index, never()).suggest(anyList());
        assertThat(result.expandedQuery()).isEqualTo("profile");
    }

    @Test
    void neverAutoCorrectsIdentifierQueries() throws Exception {
        SearchIndex index = mock(SearchIndex.class, withSettings().extraInterfaces(TermVocabulary.class));
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(
                        List.of(hit(814L, 42L, 1.0, "SQLCODE -803 duplicate key")),
                        1, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoCorrect(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(request("SQLCODE -803", 5, 0, null));

        verify(index, times(1)).search(any(SearchRequest.class), any());
        verify((TermVocabulary) index, never()).suggest(anyList());
        assertThat(result.expandedQuery()).isEqualTo("SQLCODE -803");
    }

    @Test
    void correctsATypoFromTheIndexVocabularyAndRetriesOnce() throws Exception {
        KbProperties properties = properties();
        properties.getSearch().setAutoCorrect(true);
        try (LuceneSearchIndex index = new LuceneSearchIndex(properties)) {
            index.indexChunks(List.of(chunk(10L, 1L, "savepoint releases locks", 1, 2)));
            index.commitAndRefresh();
            SearchService service = serviceWith(index, expander(), properties);

            SearchResult result = service.search(request("savepiont", 5, 0, null));

            assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(10L);
            assertThat(result.expandedQuery()).isEqualTo("savepoint");
        }
    }

    @Test
    void autoModeResolvesIdentifierQueriesToKeyword() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(401L, 42L, 1.0, "SQLCODE -803 means duplicate key.")), 1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("SQLCODE -803", 5, 0, null, "auto"));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index).search(captured.capture(), any());
        assertThat(captured.getValue().mode()).isEqualTo("keyword");
        assertThat(result.mode()).isEqualTo("keyword");
    }

    @Test
    void autoModeResolvesNaturalQuestionsToHybrid() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(402L, 42L, 0.03, "The buffer pool holds cached pages.")), 1, "hybrid"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(
                request("how do i size the buffer pool", 5, 0, null, "auto"));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, org.mockito.Mockito.atLeastOnce()).search(captured.capture(), any());
        assertThat(captured.getAllValues().get(0).mode()).isEqualTo("hybrid");
        assertThat(result.mode()).isEqualTo("hybrid");
    }

    @Test
    void explicitModesArePassedThroughUnchanged() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(), 0, "keyword"));
        SearchService service = service(index, expander());

        service.search(request("SQLCODE -803", 5, 0, null, "hybrid"));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, org.mockito.Mockito.atLeastOnce()).search(captured.capture(), any());
        assertThat(captured.getAllValues().get(0).mode()).isEqualTo("hybrid");
    }

    @Test
    void autoScopeIsOnByDefault() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(), 0, "keyword"));
        SearchService service = service(index, expander());

        service.search(request("How do I lock a table in Db2?", 5, 0, null));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, org.mockito.Mockito.atLeastOnce()).search(captured.capture(), any());
        assertThat(captured.getAllValues().get(0).product()).isEqualTo("db2");
    }

    @Test
    void autoScopeCanBeDisabled() throws Exception {
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoScope(false);
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(), 0, "keyword"));
        SearchService service = serviceWith(index, expander(), properties);

        service.search(request("How do I lock a table in Db2?", 5, 0, null));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index).search(captured.capture(), any());
        assertThat(captured.getValue().product()).isNull();
    }

    @Test
    void autoScopeAppliesTheSingleProductBeforeExpansion() throws Exception {
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoScope(true);
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = expander();
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(), 0, "keyword"));
        SearchService service = serviceWith(index, expander, properties);

        service.search(request("How do I lock a table in Db2?", 5, 0, null));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, org.mockito.Mockito.atLeastOnce()).search(captured.capture(), any());
        assertThat(captured.getAllValues().get(0).product()).isEqualTo("db2");
        // The product is set before expansion, so scoped aliases can fire.
        verify(expander).expand("How do I lock a table in Db2?", "db2");
    }

    @Test
    void autoScopeDoesNotGuessForAmbiguousOrGenericQuestions() throws Exception {
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoScope(true);
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(), 0, "keyword"));
        SearchService service = serviceWith(index, expander(), properties);

        service.search(request("Spring Batch with Db2", 5, 0, null));
        service.search(request("How do I lock a table?", 5, 0, null));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, times(2)).search(captured.capture(), any());
        assertThat(captured.getAllValues())
                .extracting(SearchRequest::product)
                .containsOnlyNulls();
    }

    @Test
    void explicitProductWinsOverAutoScope() throws Exception {
        KbProperties properties = new KbProperties();
        properties.getSearch().setAutoScope(true);
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = expander();
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(), 0, "keyword"));
        SearchService service = serviceWith(index, expander, properties);

        service.search(new SearchRequest(
                "How do I lock a table in Db2?", 5, "keyword", "cics", null, null, 200));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index).search(captured.capture(), any());
        assertThat(captured.getValue().product()).isEqualTo("cics");
        verify(expander).expand("How do I lock a table in Db2?", "cics");
    }

    @Test
    void calibratedRuleNamesItsGateAndFallsBackToV1WithoutAModel() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(601L, 42L, 1.0, "alpha passage")), 1, "keyword"));
        when(index.termStats(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(new SearchIndex.TermStats(100, java.util.Map.of("alpha", 1)));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule("calibrated");
        SearchService service = serviceWith(index, expander(), properties);
        service.useCalibratedModel(new AnswerabilityModel(
                new double[8], new double[] {1, 1, 1, 1, 1, 1, 1, 1},
                new double[] {4.0, 4.0, 0, 0, 0, 0, 0, 0},
                0.0, 1.0, 0.0, 0.9, null));

        SearchResult result = service.search(request("alpha", 5, 0, null));

        assertThat(result.answerabilityMethod()).isEqualTo(AnswerabilityModel.METHOD);
        assertThat(result.answerable()).isTrue();
        assertThat(result.confidence()).isGreaterThan(0.9);

        service.useCalibratedModel(null);
        SearchResult fallback = service.search(request("alpha", 5, 0, null));
        assertThat(fallback.answerabilityMethod()).isEqualTo(Answerability.METHOD_V1);
        assertThat(fallback.calibrationDegraded()).isTrue();
        assertThat(result.calibrationDegraded()).isFalse();
    }

    @Test
    void calibratedFallbackIsFlaggedWhenStatisticsAreUnavailable() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(602L, 42L, 1.0, "alpha passage")), 1, "keyword"));
        when(index.termStats(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(SearchIndex.TermStats.UNAVAILABLE);
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule("calibrated");
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult fallback = service.search(request("alpha", 5, 0, null));

        assertThat(fallback.answerabilityMethod()).isEqualTo(Answerability.METHOD_V1);
        assertThat(fallback.calibrationDegraded()).isTrue();
    }

    @Test
    void v2RuleNamesItsGateAndKeepsTheV1FallbackWhenStatisticsAreMissing() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(701L, 42L, 1.0, "alpha passage")), 1, "keyword"));
        when(index.termStats(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(new SearchIndex.TermStats(100, java.util.Map.of("alpha", 1)));
        KbProperties properties = new KbProperties();
        properties.getSearch().setAnswerabilityRule("v2");
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(request("alpha", 5, 0, null));
        assertThat(result.answerabilityMethod()).isEqualTo(Answerability.METHOD_V2);
        assertThat(result.answerable()).isTrue();

        when(index.termStats(org.mockito.ArgumentMatchers.anyCollection()))
                .thenReturn(SearchIndex.TermStats.UNAVAILABLE);
        SearchResult fallback = service.search(request("alpha", 5, 0, null));
        assertThat(fallback.answerabilityMethod()).isEqualTo(Answerability.METHOD_V1);
    }

    @Test
    void keepsSearchResultsWhenTheQueryLogWriteFails() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(101L, 42L, 1, 2)), 1, "keyword"));
        QueryLogRepository queryLog = mock(QueryLogRepository.class);
        doThrow(new IllegalStateException("database is down"))
                .when(queryLog).log(any(QueryLogEntry.class));
        SearchService service = new SearchService(index, mock(EmbeddingService.class),
                expander(), mock(CrossEncoderReranker.class), mock(PassageReranker.class),
                queryLog, mock(KbMetrics.class), new KbProperties());

        SearchResult result = service.search(request("alpha", 5, 0, null));

        assertThat(result.returned()).isEqualTo(1);
        assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(101L);
    }

    @Test
    void logsTheAnswerabilityDecisionAndProductForEveryQuery() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = mock(QueryExpander.class);
        when(expander.expand(anyString(), any())).thenReturn("lock table");
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(101L, 42L, 0.75, "lock table in exclusive mode")), 1, "keyword"));
        QueryLogRepository queryLog = mock(QueryLogRepository.class);
        SearchService service = new SearchService(index, mock(EmbeddingService.class),
                expander, mock(CrossEncoderReranker.class), mock(PassageReranker.class),
                queryLog, mock(KbMetrics.class), new KbProperties());
        SearchRequest request = new SearchRequest("lock", 5, "keyword", "db2", null, null, 200);

        SearchResult result = service.search(request);

        ArgumentCaptor<QueryLogEntry> logged = ArgumentCaptor.forClass(QueryLogEntry.class);
        verify(queryLog).log(logged.capture());
        QueryLogEntry entry = logged.getValue();
        assertThat(entry.queryText()).isEqualTo("lock");
        assertThat(entry.product()).isEqualTo("db2");
        assertThat(entry.expandedQuery()).isEqualTo("lock table");
        assertThat(entry.resultMode()).isEqualTo("keyword");
        assertThat(entry.mode()).isEqualTo("keyword");
        assertThat(entry.topDocId()).isEqualTo(42L);
        assertThat(entry.topChunkId()).isEqualTo(101L);
        assertThat(entry.topScore()).isEqualTo(0.75);
        assertThat(entry.hitCount()).isEqualTo(1);
        assertThat(entry.answerable()).isEqualTo(result.answerable());
        assertThat(entry.confidence()).isEqualTo(result.confidence());
        assertThat(entry.answerabilityMethod()).isEqualTo(result.answerabilityMethod());
    }

    @Test
    void secondIdenticalSearchDoesNotHitTheIndexAgain() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(901L, 42L, 1.0, "alpha passage")), 1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult first = service.search(request("alpha", 5, 0, null));
        SearchResult second = service.search(request("alpha", 5, 0, null));

        verify(index, times(1)).search(any(SearchRequest.class), any());
        assertThat(second.hits()).containsExactlyElementsOf(first.hits());
    }

    @Test
    void keywordFallbackForAHybridRequestIsNotCached() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(List.of(), 0, 0, "keyword"),
                new SearchOutcome(List.of(hit(908L, 42L, 0.5, "alpha passage")), 1, 1, "hybrid"),
                new SearchOutcome(List.of(hit(908L, 42L, 0.5, "alpha passage")), 1, 1, "hybrid"));
        SearchService service = service(index, expander());

        SearchResult fallback = service.search(request("alpha", 5, 0, null, "hybrid"));
        SearchResult recovered = service.search(request("alpha", 5, 0, null, "hybrid"));
        SearchResult cached = service.search(request("alpha", 5, 0, null, "hybrid"));

        // The degraded keyword answer must not become the hybrid cache entry.
        assertThat(fallback.mode()).isEqualTo("keyword");
        assertThat(recovered.mode()).isEqualTo("hybrid");
        assertThat(cached.mode()).isEqualTo("hybrid");
        // Fallback miss, recovered miss-and-store, third call hit.
        verify(index, times(2)).search(any(SearchRequest.class), any());
    }

    @Test
    void differentRawQueriesThatExpandToTheSameRequestAreSeparateCacheEntries() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = mock(QueryExpander.class);
        // Both phrasings produce the same effective request, but the passage
        // reranker scores with the raw query, so they must not share an entry.
        when(expander.expand(anyString(), any())).thenReturn("lock table");
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(907L, 42L, 1.0, "lock table in exclusive mode")), 1, "keyword"));
        SearchService service = service(index, expander);

        service.search(request("lock", 5, 0, null));
        service.search(request("lock table", 5, 0, null));
        verify(index, times(2)).search(any(SearchRequest.class), any());

        // An exact repeated call still hits its own entry.
        service.search(request("lock", 5, 0, null));
        verify(index, times(2)).search(any(SearchRequest.class), any());
    }

    @Test
    void topKAndOffsetArePartOfTheResultCacheKey() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(902L, 42L, 1.0, "alpha passage")), 1, "keyword"));
        SearchService service = service(index, expander());

        service.search(request("alpha", 5, 0, null));
        service.search(request("alpha", 10, 0, null));
        service.search(request("alpha", 5, 1, null));

        // The retrieval window differs for every request, so every one is a miss.
        verify(index, times(3)).search(any(SearchRequest.class), any());
    }

    @Test
    void indexGenerationBumpInvalidatesTheResultCache() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        AtomicLong generation = new AtomicLong(1);
        when(index.generation()).thenAnswer(invocation -> generation.get());
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(903L, 42L, 1.0, "alpha passage")), 1, "keyword"));
        SearchService service = service(index, expander());

        service.search(request("alpha", 5, 0, null));
        service.search(request("alpha", 5, 0, null));
        verify(index, times(1)).search(any(SearchRequest.class), any());

        // A refresh published new documents: the old outcome must not be served.
        generation.incrementAndGet();
        service.search(request("alpha", 5, 0, null));
        verify(index, times(2)).search(any(SearchRequest.class), any());
    }

    @Test
    void zeroResultCacheSizeDisablesTheCache() throws Exception {
        KbProperties properties = new KbProperties();
        properties.getSearch().setResultCacheSize(0);
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(904L, 42L, 1.0, "alpha passage")), 1, "keyword"));
        SearchService service = serviceWith(index, expander(), properties);

        service.search(request("alpha", 5, 0, null));
        service.search(request("alpha", 5, 0, null));

        verify(index, times(2)).search(any(SearchRequest.class), any());
    }

    @Test
    void optimizerOverrideBypassesCacheAndQueryLog() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(911L, 42L, 1.0, "alpha passage")), 1, 1, "keyword"));
        when(index.search(any(SearchRequest.class), any(), any(), any())).thenReturn(
                new SearchOutcome(List.of(hit(911L, 42L, 1.0, "alpha passage")), 1, 1,
                        "keyword"));
        QueryLogRepository queryLog = mock(QueryLogRepository.class);
        QueryExpander expander = expander();
        when(expander.expand(anyString(), any(), any())).thenAnswer(
                invocation -> invocation.getArgument(0));
        SearchService service = new SearchService(index, mock(EmbeddingService.class),
                expander, mock(CrossEncoderReranker.class), mock(PassageReranker.class),
                queryLog, mock(KbMetrics.class), new KbProperties());
        EffectiveProductProfile profile = new EffectiveProductProfile("demo", null, "demo",
                new KbProperties.ProductProfile());

        service.search(request("alpha", 5, 0, null), profile, false, false);
        service.search(request("alpha", 5, 0, null), profile, false, false);

        verify(index, times(2)).search(any(SearchRequest.class), any(), any(), any());
        verify(queryLog, never()).log(any(QueryLogEntry.class));
    }

    @Test
    void rankingProfileChangeInvalidatesTheCachedOutcome() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(910L, 42L, 1.0, "alpha passage")), 1, 1, "keyword"));
        SearchService service = serviceWith(index, expander(), new KbProperties());

        service.search(request("alpha", 5, 0, null));
        service.search(request("alpha", 5, 0, null));
        verify(index, times(1)).search(any(SearchRequest.class), any());

        service.onRankingProfileChanged(new RankingProfileChangedEvent("db2"));
        service.search(request("alpha", 5, 0, null));

        verify(index, times(2)).search(any(SearchRequest.class), any());
    }

    @Test
    void cachedResultStillWritesQueryLogAndReturnsAFreshTimestamp() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(905L, 42L, 1.0, "alpha passage")), 1, "keyword"));
        QueryLogRepository queryLog = mock(QueryLogRepository.class);
        SearchService service = new SearchService(index, mock(EmbeddingService.class),
                expander(), mock(CrossEncoderReranker.class), mock(PassageReranker.class),
                queryLog, mock(KbMetrics.class), new KbProperties());

        service.useClock(Clock.fixed(Instant.parse("2026-01-01T00:00:00Z"), ZoneOffset.UTC));
        SearchResult first = service.search(request("alpha", 5, 0, null));
        service.useClock(Clock.fixed(Instant.parse("2026-01-01T00:00:01Z"), ZoneOffset.UTC));
        SearchResult second = service.search(request("alpha", 5, 0, null));

        // The index ran once, but the logging path and the timestamp did not.
        verify(index, times(1)).search(any(SearchRequest.class), any());
        verify(queryLog, times(2)).log(any(QueryLogEntry.class));
        assertThat(second).isNotSameAs(first);
        assertThat(first.retrievedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:00Z"));
        assertThat(second.retrievedAt()).isEqualTo(Instant.parse("2026-01-01T00:00:01Z"));
        assertThat(second.answerable()).isEqualTo(first.answerable());
    }

    @Test
    void deepModeForcesThePassageCascadeAndReportsTheReordering() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        SearchHit first = hit(920L, 42L, 1.0, "alpha one");
        SearchHit second = hit(921L, 42L, 0.9, "alpha two");
        SearchHit third = hit(922L, 42L, 0.8, "alpha three");
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(first, second, third), 3, 3, "hybrid"));
        CrossEncoderReranker crossEncoder = mock(CrossEncoderReranker.class);
        when(crossEncoder.rerank(anyString(), any(), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(2));
        PassageReranker passage = mock(PassageReranker.class);
        when(passage.rerank(anyString(), anyList(),
                org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(List.of(third, first, second));
        SearchService service = serviceWith(index, expander(), new KbProperties(),
                crossEncoder, passage);

        SearchResult result = service.search(request("alpha", 5, 0, null, "deep"));

        assertThat(result.mode()).isEqualTo("hybrid");
        assertThat(result.passageReranked()).isTrue();
        assertThat(result.hits()).extracting(SearchHit::chunkId)
                .containsExactly(922L, 920L, 921L);
        verify(passage).rerank(anyString(), anyList(),
                org.mockito.ArgumentMatchers.anyInt());
    }

    @Test
    void deepModeWithoutAReorderingReportsFalseAndKeepsHybridOrder() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        SearchHit first = hit(930L, 42L, 1.0, "alpha one");
        SearchHit second = hit(931L, 42L, 0.9, "alpha two");
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(first, second), 2, 2, "hybrid"));
        CrossEncoderReranker crossEncoder = mock(CrossEncoderReranker.class);
        when(crossEncoder.rerank(anyString(), any(), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(2));
        PassageReranker passage = mock(PassageReranker.class);
        when(passage.rerank(anyString(), anyList(),
                org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(List.of(first, second));
        SearchService service = serviceWith(index, expander(), new KbProperties(),
                crossEncoder, passage);

        SearchResult result = service.search(request("alpha", 5, 0, null, "deep"));
        SearchResult retried = service.search(request("alpha", 5, 0, null, "deep"));

        assertThat(result.mode()).isEqualTo("hybrid");
        assertThat(result.passageReranked()).isFalse();
        assertThat(result.hits()).extracting(SearchHit::chunkId)
                .containsExactly(930L, 931L);
        // An unchanged deep result may mean the rerank model was missing or a
        // scoring attempt failed; it must not be cached for the whole generation.
        assertThat(retried.hits()).extracting(SearchHit::chunkId)
                .containsExactly(930L, 931L);
        verify(index, times(2)).search(any(SearchRequest.class), any());
    }

    @Test
    void deepAndHybridDoNotShareACacheEntry() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        SearchHit first = hit(940L, 42L, 1.0, "alpha passage");
        SearchHit second = hit(941L, 43L, 0.9, "alpha passage two");
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(first, second), 2, 2, "hybrid"));
        CrossEncoderReranker crossEncoder = mock(CrossEncoderReranker.class);
        when(crossEncoder.rerank(anyString(), any(), anyList()))
                .thenAnswer(invocation -> invocation.getArgument(2));
        PassageReranker passage = mock(PassageReranker.class);
        when(passage.rerank(anyString(), anyList(),
                org.mockito.ArgumentMatchers.anyInt()))
                .thenReturn(List.of(second, first));
        SearchService service = serviceWith(index, expander(), new KbProperties(),
                crossEncoder, passage);

        SearchResult deep = service.search(request("alpha", 5, 0, null, "deep"));
        SearchResult hybrid = service.search(request("alpha", 5, 0, null, "hybrid"));
        SearchResult deepCached = service.search(request("alpha", 5, 0, null, "deep"));

        assertThat(deep.passageReranked()).isTrue();
        assertThat(hybrid.passageReranked()).isFalse();
        assertThat(deepCached.passageReranked()).isTrue();
        verify(index, times(2)).search(any(SearchRequest.class), any());
    }

    @Test
    void coalescesConcurrentIdenticalSearches() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        when(index.search(any(SearchRequest.class), any())).thenAnswer(invocation -> {
            calls.incrementAndGet();
            entered.countDown();
            release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            return new SearchOutcome(
                    List.of(hit(950L, 42L, 1.0, "alpha passage")), 1, "keyword");
        });
        SearchService service = service(index, expander());
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<SearchResult> leader = pool.submit(
                    () -> service.search(request("alpha", 5, 0, null)));
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            java.util.concurrent.Future<SearchResult> follower = pool.submit(
                    () -> service.search(request("alpha", 5, 0, null)));
            long deadline = System.nanoTime()
                    + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (service.coalescedSearches() == 0 && System.nanoTime() < deadline) {
                java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
            }
            assertThat(service.coalescedSearches()).isEqualTo(1);
            release.countDown();
            assertThat(follower.get(5, java.util.concurrent.TimeUnit.SECONDS).hits())
                    .extracting(SearchHit::chunkId).containsExactly(950L);
            assertThat(leader.get(5, java.util.concurrent.TimeUnit.SECONDS).hits())
                    .extracting(SearchHit::chunkId).containsExactly(950L);
            assertThat(calls.get()).isEqualTo(1);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void cacheDisabledConcurrentIdenticalSearchesStillCoalesceAndAreNotCached() throws Exception {
        KbProperties properties = new KbProperties();
        properties.getSearch().setResultCacheSize(0);
        SearchIndex index = mock(SearchIndex.class);
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        when(index.search(any(SearchRequest.class), any())).thenAnswer(invocation -> {
            calls.incrementAndGet();
            entered.countDown();
            release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            return new SearchOutcome(
                    List.of(hit(951L, 42L, 1.0, "alpha passage")), 1, "keyword");
        });
        SearchService service = serviceWith(index, expander(), properties);
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<SearchResult> leader = pool.submit(
                    () -> service.search(request("alpha", 5, 0, null)));
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            java.util.concurrent.Future<SearchResult> follower = pool.submit(
                    () -> service.search(request("alpha", 5, 0, null)));
            long deadline = System.nanoTime()
                    + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (service.coalescedSearches() == 0 && System.nanoTime() < deadline) {
                java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
            }
            assertThat(service.coalescedSearches()).isEqualTo(1);
            release.countDown();
            assertThat(follower.get(5, java.util.concurrent.TimeUnit.SECONDS).hits())
                    .extracting(SearchHit::chunkId).containsExactly(951L);
            assertThat(leader.get(5, java.util.concurrent.TimeUnit.SECONDS).hits())
                    .extracting(SearchHit::chunkId).containsExactly(951L);
            assertThat(calls.get()).isEqualTo(1);

            // No entry was stored: a later identical call retrieves again.
            service.search(request("alpha", 5, 0, null));
            assertThat(calls.get()).isEqualTo(2);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void coalescedWaiterComputesIndependentlyWhenLeaderStalls() throws Exception {
        KbProperties properties = new KbProperties();
        properties.getSearch().setCoalesceTimeoutMillis(100);
        SearchIndex index = mock(SearchIndex.class);
        java.util.concurrent.CountDownLatch entered = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        when(index.search(any(SearchRequest.class), any())).thenAnswer(invocation -> {
            int call = calls.incrementAndGet();
            entered.countDown();
            if (call == 1) {
                release.await(5, java.util.concurrent.TimeUnit.SECONDS);
            }
            return new SearchOutcome(
                    List.of(hit(952L, 42L, 1.0, "alpha passage")), 1, "keyword");
        });
        SearchService service = serviceWith(index, expander(), properties);
        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newFixedThreadPool(2);
        try {
            java.util.concurrent.Future<SearchResult> leader = pool.submit(
                    () -> service.search(request("alpha", 5, 0, null)));
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            java.util.concurrent.Future<SearchResult> follower = pool.submit(
                    () -> service.search(request("alpha", 5, 0, null)));
            long deadline = System.nanoTime()
                    + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
            while (service.coalescedSearches() == 0 && System.nanoTime() < deadline) {
                java.util.concurrent.locks.LockSupport.parkNanos(1_000_000L);
            }
            assertThat(service.coalescedSearches()).isEqualTo(1);

            // The follower must not hang on the stalled leader: after the bound
            // it runs its own retrieval and returns a normal result.
            SearchResult followerResult =
                    follower.get(5, java.util.concurrent.TimeUnit.SECONDS);
            assertThat(followerResult.hits())
                    .extracting(SearchHit::chunkId).containsExactly(952L);
            assertThat(calls.get()).isEqualTo(2);
            assertThat(leader.isDone()).isFalse();

            release.countDown();
            assertThat(leader.get(5, java.util.concurrent.TimeUnit.SECONDS).hits())
                    .extracting(SearchHit::chunkId).containsExactly(952L);
            assertThat(calls.get()).isEqualTo(2);
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void failedRetrievalIsNotCached() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any()))
                .thenThrow(new java.io.IOException("backend down"))
                .thenReturn(new SearchOutcome(List.of(hit(906L, 42L, 1.0, "alpha passage")),
                        1, "keyword"));
        SearchService service = service(index, expander());

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> service.search(request("alpha", 5, 0, null)))
                .isInstanceOf(SearchException.class);
        SearchResult recovered = service.search(request("alpha", 5, 0, null));

        verify(index, times(2)).search(any(SearchRequest.class), any());
        assertThat(recovered.hits()).extracting(SearchHit::chunkId).containsExactly(906L);
    }

    @Test
    void multiQueryFusionRunsPlannedVariantsAndExposesProvenance() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(
                        hit(1L, 10L, 2.0, "SQLCODE -803 duplicate key"),
                        hit(2L, 20L, 1.0, "SQLCODE explanation")), 2, "keyword"));
        KbProperties properties = new KbProperties();
        properties.getSearch().setMultiQueryEnabled(true);
        SearchService service = serviceWith(index, expander(), properties);

        SearchResult result = service.search(new SearchRequest(
                "What does SQLCODE -803 mean in CICS?", 5, "keyword", null, null, null, 200,
                0, null));

        assertThat(result.hits()).isNotEmpty();
        assertThat(result.hits().get(0).variantProvenance()).isNotNull();
        assertThat(result.hits().get(0).variantProvenance().variants())
                .contains(MultiQueryPlanner.ORIGINAL);
        // Original, identifier-only and stopword-stripped variants ran; the
        // product variant is deduplicated because auto-scope already applied it.
        ArgumentCaptor<SearchRequest> requests = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index, org.mockito.Mockito.atLeast(3)).search(requests.capture(), any());
        assertThat(requests.getAllValues())
                .anySatisfy(request -> {
                    assertThat(request.query()).contains("-803");
                    assertThat(request.query()).doesNotContain("What");
                });
    }

    @Test
    void multiQueryIsOffByDefault() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(hit(1L, 10L, 2.0, "alpha")), 1, "keyword"));
        SearchService service = service(index, expander());

        SearchResult result = service.search(request("What does SQLCODE -803 mean?", 5, 0, null));

        assertThat(result.hits().get(0).variantProvenance()).isNull();
        verify(index, times(1)).search(any(SearchRequest.class), any());
    }

    @Test
    void rankingProfileChangeDuringRetrievalPreventsCachingTheStaleOutcome() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        java.util.concurrent.CountDownLatch entered =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch release =
                new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.atomic.AtomicInteger calls =
                new java.util.concurrent.atomic.AtomicInteger();
        when(index.search(any(SearchRequest.class), any())).thenAnswer(invocation -> {
            int call = calls.incrementAndGet();
            if (call == 1) {
                entered.countDown();
                release.await(5, java.util.concurrent.TimeUnit.SECONDS);
                return new SearchOutcome(
                        List.of(hit(700L, 42L, 1.0, "alpha stale passage")), 1, "keyword");
            }
            return new SearchOutcome(
                    List.of(hit(701L, 42L, 1.0, "alpha fresh passage")), 1, "keyword");
        });
        RankingProfileResolver resolver = mock(RankingProfileResolver.class);
        KbProperties.ProductProfile profile = new KbProperties.ProductProfile();
        when(resolver.resolve(org.mockito.ArgumentMatchers.nullable(String.class)))
                .thenReturn(new EffectiveProductProfile(null, null, null, profile),
                        new EffectiveProductProfile(null, null, "db2", profile));
        QueryExpander expander = expander();
        when(expander.expand(anyString(), any(), any())).thenAnswer(
                invocation -> invocation.getArgument(0));
        SearchService service = service(index, expander);
        service.setRankingProfiles(resolver);

        java.util.concurrent.ExecutorService pool =
                java.util.concurrent.Executors.newSingleThreadExecutor();
        try {
            java.util.concurrent.Future<SearchResult> first = pool.submit(
                    () -> service.search(request("alpha", 5, 0, null)));
            assertThat(entered.await(5, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            service.onRankingProfileChanged(new RankingProfileChangedEvent("db2"));
            release.countDown();

            assertThat(first.get(5, java.util.concurrent.TimeUnit.SECONDS).hits())
                    .extracting(SearchHit::chunkId).containsExactly(700L);
            SearchResult second = service.search(request("alpha", 5, 0, null));
            assertThat(second.hits()).extracting(SearchHit::chunkId).containsExactly(701L);
            verify(index, times(2)).search(any(SearchRequest.class), any());
            verify(resolver, times(2))
                    .resolve(org.mockito.ArgumentMatchers.nullable(String.class));
        } finally {
            release.countDown();
            pool.shutdownNow();
        }
    }

    @Test
    void explicitProductIsCanonicalizedForResultsCacheAndQueryLog() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        when(index.search(any(SearchRequest.class), any()))
                .thenReturn(new SearchOutcome(List.of(), 0, "keyword"));
        QueryLogRepository queryLog = mock(QueryLogRepository.class);
        SearchService service = new SearchService(index, mock(EmbeddingService.class),
                expander(), mock(CrossEncoderReranker.class), mock(PassageReranker.class),
                queryLog, mock(KbMetrics.class), new KbProperties());

        SearchResult spaced = service.search(new SearchRequest(
                "How do I lock a table in Db2?", 5, "keyword", " DB2 ", null, null, 200));

        assertThat(spaced.effectiveProduct()).isEqualTo("db2");
        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index).search(captured.capture(), any());
        assertThat(captured.getValue().product()).isEqualTo("db2");
        ArgumentCaptor<QueryLogEntry> entry = ArgumentCaptor.forClass(QueryLogEntry.class);
        verify(queryLog).log(entry.capture());
        assertThat(entry.getValue().product()).isEqualTo("db2");

        SearchResult canonical = service.search(new SearchRequest(
                "How do I lock a table in Db2?", 5, "keyword", "db2", null, null, 200));
        assertThat(canonical.effectiveProduct()).isEqualTo("db2");
        verify(index, times(1)).search(any(SearchRequest.class), any());
    }

    private SearchService service(LuceneSearchIndex index) {
        return service(index, expander());
    }

    private SearchService service(SearchIndex index, QueryExpander expander) {
        return serviceWith(index, expander, new KbProperties());
    }

    private SearchService serviceWith(SearchIndex index, QueryExpander expander,
            KbProperties properties) {
        return serviceWith(index, expander, properties,
                mock(CrossEncoderReranker.class), mock(PassageReranker.class));
    }

    private SearchService serviceWith(SearchIndex index, QueryExpander expander,
            KbProperties properties, CrossEncoderReranker crossEncoder,
            PassageReranker passage) {
        return new SearchService(index, mock(EmbeddingService.class), expander,
                crossEncoder, passage,
                mock(QueryLogRepository.class), mock(KbMetrics.class), properties);
    }

    private static QueryExpander expander() {
        QueryExpander expander = mock(QueryExpander.class);
        when(expander.expand(anyString(), any())).thenAnswer(
                invocation -> invocation.getArgument(0));
        return expander;
    }

    private static SearchRequest request(String query, int topK, int offset, String version) {
        return request(query, topK, offset, version, "keyword");
    }

    private static SearchRequest request(String query, int topK, int offset, String version,
            String mode) {
        return new SearchRequest(query, topK, mode, null, null, null, 200, offset, version);
    }

    /** Db2 uses OR BM25, so the fixture's tail also matches the full query. */
    private static SearchRequest db2Request(String query, int topK, int offset) {
        return new SearchRequest(query, topK, "keyword", "db2-luw", null, null, 200, offset, null);
    }

    private KbProperties properties() {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene").toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setMmrLambda(0.7);
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getEmbedding().setDim(DIM);
        return properties;
    }

    /**
     * 25 reachable hits: the top five carry every query token, the remaining
     * twenty only {@code alpha} of them. A page drawn from the tail therefore
     * looks unanswerable when the gate reads its snippets instead of the rank
     * head.
     */
    private static List<IndexedChunk> answerabilityFixture() {
        List<IndexedChunk> chunks = new ArrayList<>();
        for (int i = 0; i < 25; i++) {
            long chunkId = 1000L + i;
            long docId = 100L + i;
            String body = i < 5 ? "alpha bravo charlie delta" : "alpha zulu";
            chunks.add(new IndexedChunk(chunkId, "hash-" + chunkId, docId,
                    "https://example.test/" + docId, body, "Manual > " + body, body,
                    "db2-luw", "1.0", "PUBLIC_WEB", "APACHE2", "en", 0, 1, 2, null));
        }
        return chunks;
    }

    private static IndexedChunk chunk(long chunkId, long docId, String body, int lineStart,
            int lineEnd) {
        return new IndexedChunk(chunkId, "hash-" + chunkId, docId,
                "https://example.test/" + docId, body, "Manual > " + body, body, "demo", "1.0",
                "PUBLIC_WEB", "APACHE2", "en", 0, lineStart, lineEnd, null);
    }

    private static SearchHit hit(long chunkId, long docId, int lineStart, int lineEnd) {
        return new SearchHit(chunkId, docId, "Title", "uri", "demo", "1.0", "PUBLIC_WEB",
                "APACHE2", "en", "Manual > Title", 1.0, "snippet", lineStart, lineEnd);
    }

    private static SearchHit hit(long chunkId, long docId, double score, String snippet) {
        return new SearchHit(chunkId, docId, "Documentation", "uri", "demo", "1.0", "PUBLIC_WEB",
                "APACHE2", "en", "Manual > Documentation", score, snippet, 1, 20);
    }

    private static SearchHit productHit(long chunkId, String product, String snippet) {
        return new SearchHit(chunkId, chunkId * 10, "Documentation", "uri", product, "1.0",
                "PUBLIC_WEB", "APACHE2", "en", "Manual > Documentation", 1.0, snippet, 1, 20);
    }

    private static SearchHit conflictHit(long chunkId, long docId, String product,
            String version, String snippet) {
        return new SearchHit(chunkId, docId, "Limits", "uri", product, version, "PUBLIC_WEB",
                "APACHE2", "en", "Manual > Limits", 1.0, snippet, 1, 20);
    }

    /**
     * Twelve hits with the query terms everywhere, but the exact dotted key
     * only in rank 7 (snippet). Keyword/vector ranks are ordered and reversed
     * across the tail so the Kendall-tau feature differs between a five-hit and
     * a ten-hit feature window.
     */
    private static List<SearchHit> entityAtRankSevenFixture() {
        List<SearchHit> hits = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            String snippet = index == 6
                    ? "Set spring.jpa.ddl-auto to update the schema."
                    : "spring jpa ddl auto configuration";
            int keywordRank = index + 1;
            int vectorRank = index < 5 ? index + 1 : 12 - index;
            hits.add(new SearchHit(100L + index, 10L + index, "Spring Boot Reference",
                    "uri", "spring-boot", "3.5", "PUBLIC_WEB", "APACHE2", "en",
                    "Spring Boot > Externalized Configuration", 1.0, snippet, 1, 20,
                    null, null, keywordRank, vectorRank, "prose", 0, 1.0, 1.0, null, null,
                    null));
        }
        return hits;
    }
}
