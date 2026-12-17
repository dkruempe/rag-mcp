package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.domain.SearchTimings;
import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.ProductEvidence;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.SectionRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

class EvalRunnerTest {

    @TempDir
    Path tempDir;

    private SourceRepository sources;
    private DocumentRepository documents;
    private ChunkRepository chunks;
    private SearchService search;
    private DocumentService documentService;
    private IndexStateRepository indexState;
    private SectionRepository sections;
    private KbProperties properties;
    private EvalRunner runner;

    private final SourceRecord source = new SourceRecord(
            1L, SourceKind.GIT_REPO, "docs", null, "APACHE2", "{}", true, null);
    private final DocumentRecord lockDoc = document(10L, "a.adoc", "Locking Manual");
    private final DocumentRecord otherDoc = document(11L, "b.adoc", "Other Manual");

    @BeforeEach
    void setUp() {
        sources = mock(SourceRepository.class);
        documents = mock(DocumentRepository.class);
        chunks = mock(ChunkRepository.class);
        search = mock(SearchService.class);
        documentService = mock(DocumentService.class);
        indexState = mock(IndexStateRepository.class);
        sections = mock(SectionRepository.class);
        properties = new KbProperties();
        properties.getEval().setOutputDir(tempDir.resolve("eval").toString());
        runner = new EvalRunner(new EvalSetLoader(), sources, documents, chunks, search,
                documentService, properties, new AnswerabilityProbeLoader(), indexState, sections);

        when(indexState.load()).thenReturn(new io.github.dkruempe.kb.domain.IndexState(
                42L, 7L, 120L, Instant.parse("2026-11-01T12:00:00Z")));
        when(documents.count()).thenReturn(205L);
        when(chunks.countActive()).thenReturn(35_837L);
        when(sections.count()).thenReturn(9_123L);
        when(sources.findByName("docs")).thenReturn(Optional.of(source));
        when(documents.findBySourceAndExternalId(1L, "a.adoc")).thenReturn(Optional.of(lockDoc));
        when(documents.findBySourceAndExternalId(1L, "b.adoc")).thenReturn(Optional.of(otherDoc));
        when(documentService.get(eq(10L), isNull(), anyInt()))
                .thenReturn(Optional.of(new DocumentService.DocumentDetail(lockDoc, List.of())));
        when(chunks.findById(100L)).thenReturn(Optional.of(new io.github.dkruempe.kb.domain.ChunkRecord(
                100L, 10L, null, 0, "exclusive lock on a table", 10, "hash",
                io.github.dkruempe.kb.domain.ChunkKind.PROSE, 1, 2)));

        when(search.search(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            if (request.query().toLowerCase().contains("lock")) {
                return result(request, List.of(
                        hit(99L, "Other > LOCK TABLE", "wrong"),
                        hit(10L, "Locking Manual > LOCK TABLE", "lock table statement")));
            }
            return result(request, List.of(hit(99L, "Other > Unrelated", "nothing useful")));
        });
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation ->
                SearchService.SearchExplanation.of(search.search(invocation.getArgument(0))));
    }

    @Test
    void computesRecallMrrAndDiagnosticsAndSkipsInvalidQuestions() throws Exception {
        Path file = write("""
                version: 1
                questions:
                  - id: hit-second
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                    must_contain_terms: ["exclusive"]
                  - id: miss
                    question: "unfindable topic"
                    category: de-paraphrase
                    source: docs
                    external_id: b.adoc
                  - id: invalid
                    question: "where is it?"
                    category: identifier
                    source: missing
                    external_id: x.adoc
                """);

        EvalReport report = runner.run(file);

        assertThat(report.totalQuestions()).isEqualTo(3);
        assertThat(report.validQuestions()).isEqualTo(2);
        assertThat(report.invalidQuestions()).isEqualTo(1);
        assertThat(report.recallAtK()).isEqualTo(0.5);
        assertThat(report.recallAt1()).isZero();
        assertThat(report.recallAt5()).isEqualTo(0.5);
        assertThat(report.strictRecallAt1()).isZero();
        assertThat(report.strictRecallAt5()).isEqualTo(0.5);
        assertThat(report.mrrAtK()).isEqualTo(0.25);
        assertThat(report.strictRecallAtK()).isEqualTo(0.5);
        assertThat(report.strictMrrAtK()).isEqualTo(0.25);
        assertThat(report.citationChecked()).isEqualTo(1);
        assertThat(report.citationResolvable()).isEqualTo(1);
        assertThat(report.termChecked()).isEqualTo(1);
        assertThat(report.termMatched()).isEqualTo(1);
        assertThat(report.warmupMs()).isGreaterThanOrEqualTo(0);
        assertThat(report.results()).filteredOn(result -> result.status() == EvalReport.Status.HIT)
                .singleElement()
                .satisfies(result -> {
                    assertThat(result.rank()).isEqualTo(2);
                    assertThat(result.matchedDocId()).isEqualTo(10L);
                    assertThat(result.citationOk()).isTrue();
                });
        assertThat(report.results()).filteredOn(result -> result.status() == EvalReport.Status.INVALID)
                .singleElement()
                .satisfies(result -> assertThat(result.reason()).contains("unknown source"));
        assertThat(report.categories()).extracting(EvalReport.CategoryMetrics::category)
                .containsExactlyInAnyOrder("en-natural", "de-paraphrase");
        verify(search, times(3)).search(any(SearchRequest.class));
    }

    @Test
    void reportsProgressForEveryQuestionIncludingInvalidOnes() throws Exception {
        Path file = write("""
                version: 1
                questions:
                  - id: hit
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                  - id: miss
                    question: "unfindable topic"
                    category: de-paraphrase
                    source: docs
                    external_id: b.adoc
                  - id: invalid
                    question: "where is it?"
                    category: identifier
                    source: missing
                    external_id: x.adoc
                """);
        java.util.List<String> events = new java.util.ArrayList<>();

        runner.run(file, (completed, total) -> events.add(completed + "/" + total));

        assertThat(events).containsExactly("1/3", "2/3", "3/3");
    }

    @Test
    void writesMarkdownAndJson() throws Exception {
        Path file = write("""
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);

        EvalReport report = runner.runAndWrite(file);

        Path markdown = tempDir.resolve("eval/eval-report.md");
        Path json = tempDir.resolve("eval/eval-report.json");
        assertThat(markdown).exists();
        assertThat(json).exists();
        assertThat(Files.readString(markdown))
                .contains("# KB retrieval evaluation")
                .contains("| Recall@1 | 0.000 |")
                .contains("| Recall@5 | 1.000 |")
                .contains("| Recall@10 | 1.000 |")
                .contains("## Scope provenance")
                .contains("(strict substring)");
        assertThat(Files.readString(json))
                .contains("\"recallAtK\" : 1.0")
                .contains("\"recallAt1\" : 0.0")
                .contains("\"recallAt5\" : 1.0")
                .contains("\"scope\" : {")
                .contains("\"runConfig\" : {")
                .contains("\"status\" : \"HIT\"")
                .contains("\"corpus\" : {")
                .contains("\"chunks\" : 35837");
        assertThat(report.recallAtK()).isEqualTo(1.0);
        assertThat(Files.readString(markdown))
                .contains("- Corpus: 205 documents, 35837 chunks, 9123 sections")
                .contains("- Index: generation 7, watermark 42");
    }

    @Test
    void populatesCorpusFingerprintFromRepositoriesAndIndexState() throws Exception {
        Path file = write("""
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);

        EvalReport report = runner.run(file);

        EvalReport.CorpusFingerprint corpus = report.corpus();
        assertThat(corpus).isNotNull();
        assertThat(corpus.documents()).isEqualTo(205L);
        assertThat(corpus.chunks()).isEqualTo(35_837L);
        assertThat(corpus.sections()).isEqualTo(9_123L);
        assertThat(corpus.indexedChunks()).isEqualTo(120L);
        assertThat(corpus.derbyRev()).isEqualTo(42L);
        assertThat(corpus.indexGeneration()).isEqualTo(7L);
        assertThat(corpus.indexUpdatedAt()).isEqualTo("2026-11-01T12:00:00Z");
        assertThat(corpus.schemaVersion())
                .isEqualTo(io.github.dkruempe.kb.config.DatabaseBootstrap.CURRENT_SCHEMA_VERSION);
        assertThat(corpus.embeddingModel()).isEqualTo(properties.getEmbedding().getModel());
        assertThat(corpus.rerankModel()).isEqualTo(properties.getRerank().getModel());
        assertThat(corpus.rerankProducts()).containsExactly("spring-batch");
        // Read once per run, not per question.
        verify(indexState, times(1)).load();
        verify(documents, times(1)).count();
        verify(chunks, times(1)).countActive();
        verify(sections, times(1)).count();
    }

    @Test
    void fingerprintDisablesRerankModelWhenRerankIsOff() throws Exception {
        properties.getRerank().setEnabled(false);
        Path file = write("""
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);

        EvalReport.CorpusFingerprint corpus = runner.run(file).corpus();

        assertThat(corpus.rerankModel()).isNull();
        assertThat(corpus.rerankProducts()).isEmpty();
    }

    @Test
    void writesTopHitsDiagnosticsWhenRequested() throws Exception {
        properties.getEval().setDiagnostics(true);
        Path file = write("""
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);

        runner.runAndWrite(file);

        Path diagnostics = tempDir.resolve("eval/eval-diagnostics.md");
        assertThat(diagnostics).exists();
        assertThat(Files.readString(diagnostics))
                .contains("# KB retrieval diagnostics")
                .contains("Locking Manual > LOCK TABLE")
                .contains("| # | doc | title | heading | kind | score |")
                .contains("Term hit anywhere in top-k:")
                .contains("- Doc term hit in top-k:")
                .contains("- Section term hit in top-k:");
    }

    @Test
    void docTermHitIgnoresTermsInOtherDocuments() throws Exception {
        properties.getEval().setDiagnostics(true);
        when(search.search(any(SearchRequest.class))).thenAnswer(invocation ->
                result(invocation.getArgument(0), List.of(
                        hit(11L, "Other Manual > LOCK TABLE", "exclusive lock on a table"),
                        hit(10L, "Locking Manual > LOCK TABLE", "table statement only"))));
        when(chunks.findById(110L)).thenReturn(Optional.empty());
        when(chunks.findById(100L)).thenReturn(Optional.of(new io.github.dkruempe.kb.domain.ChunkRecord(
                100L, 10L, null, 0, "table statement only", 10, "hash",
                io.github.dkruempe.kb.domain.ChunkKind.PROSE, 1, 2)));
        Path file = write("""
                questions:
                  - id: wrong-document
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                    must_contain_terms: ["exclusive"]
                """);

        runner.runAndWrite(file);

        assertThat(Files.readString(tempDir.resolve("eval/eval-diagnostics.md")))
                .contains("- Term hit anywhere in top-k: true")
                .contains("- Doc term hit in top-k: false")
                .contains("- Section term hit in top-k: false");
    }

    @Test
    void sectionTermHitRequiresTheExpectedHeading() throws Exception {
        properties.getEval().setDiagnostics(true);
        when(search.search(any(SearchRequest.class))).thenAnswer(invocation ->
                result(invocation.getArgument(0), List.of(
                        hit(10L, "Locking Manual > Overview", "exclusive lock on a table"))));
        Path file = write("""
                questions:
                  - id: wrong-heading
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                    must_contain_terms: ["exclusive"]
                """);

        runner.runAndWrite(file);

        assertThat(Files.readString(tempDir.resolve("eval/eval-diagnostics.md")))
                .contains("- Doc term hit in top-k: true")
                .contains("- Section term hit in top-k: false");
    }

    @Test
    void sectionTermHitIsFalseWithoutHeadingContains() throws Exception {
        properties.getEval().setDiagnostics(true);
        when(search.search(any(SearchRequest.class))).thenAnswer(invocation ->
                result(invocation.getArgument(0), List.of(
                        hit(10L, "Locking Manual > LOCK TABLE", "exclusive lock on a table"))));
        Path file = write("""
                questions:
                  - id: no-heading
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    must_contain_terms: ["exclusive"]
                """);

        runner.runAndWrite(file);

        assertThat(Files.readString(tempDir.resolve("eval/eval-diagnostics.md")))
                .contains("- Doc term hit in top-k: true")
                .contains("- Section term hit in top-k: false");
    }

    @Test
    void titleRegexSelectsExpectedDocuments() throws Exception {
        when(documents.findActiveBySource(1L)).thenReturn(List.of(lockDoc, otherDoc));
        Path file = write("""
                questions:
                  - question: "How do I lock a table?"
                    source: docs
                    title_regex: "Locking.*"
                    heading_contains: "LOCK TABLE"
                """);

        EvalReport report = runner.run(file);

        assertThat(report.invalidQuestions()).isZero();
        assertThat(report.recallAtK()).isEqualTo(1.0);
    }

    @Test
    void resolvesExternalIdByUniquePathSuffix() throws Exception {
        when(documents.findBySourceAndExternalId(1L, "features/a.adoc"))
                .thenReturn(Optional.empty());
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(20L, "documentation/pages/features/a.adoc", "A"),
                document(21L, "documentation/pages/other.adoc", "Other")));
        Path file = write("""
                questions:
                  - question: "unfindable topic"
                    source: docs
                    external_id: features/a.adoc
                """);

        EvalReport report = runner.run(file);

        assertThat(report.invalidQuestions()).isZero();
        assertThat(report.results()).singleElement()
                .satisfies(result -> assertThat(result.status()).isEqualTo(EvalReport.Status.MISS));
    }

    @Test
    void rejectsAmbiguousPathSuffix() throws Exception {
        when(documents.findBySourceAndExternalId(1L, "a.adoc")).thenReturn(Optional.empty());
        when(documents.findActiveBySource(1L)).thenReturn(List.of(
                document(20L, "pages/one/a.adoc", "One"),
                document(21L, "pages/two/a.adoc", "Two")));
        Path file = write("""
                questions:
                  - question: "unfindable topic"
                    source: docs
                    external_id: a.adoc
                """);

        EvalReport report = runner.run(file);

        assertThat(report.invalidQuestions()).isEqualTo(1);
        assertThat(report.results()).singleElement()
                .satisfies(result -> assertThat(result.reason()).contains("ambiguous"));
    }

    @Test
    void ignoresQuestionProductWhenConfigured() throws Exception {
        properties.getEval().setIgnoreProduct(true);
        Path file = write("""
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: spring-boot
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);

        EvalReport report = runner.runAndWrite(file);

        ArgumentCaptor<SearchRequest> requests = ArgumentCaptor.forClass(SearchRequest.class);
        verify(search, times(2)).search(requests.capture());
        assertThat(requests.getAllValues()).extracting(SearchRequest::product)
                .containsOnlyNulls();
        assertThat(report.ignoreProduct()).isTrue();
        assertThat(Files.readString(tempDir.resolve("eval/eval-report.md")))
                .contains("Product filter: ignored (product=null, MCP default path)");
    }

    @Test
    void keepsQuestionProductByDefault() throws Exception {
        Path file = write("""
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: spring-boot
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);

        EvalReport report = runner.run(file);

        ArgumentCaptor<SearchRequest> requests = ArgumentCaptor.forClass(SearchRequest.class);
        verify(search, times(2)).search(requests.capture());
        assertThat(requests.getAllValues()).extracting(SearchRequest::product)
                .containsOnly("spring-boot");
        assertThat(report.ignoreProduct()).isFalse();
    }

    @Test
    void appliesTuneSplitBeforeGoldResolution() throws Exception {
        properties.getEval().setSplit("tune");
        List<String> ids = java.util.stream.IntStream.rangeClosed(1, 12)
                .mapToObj(index -> String.format("q-%02d", index))
                .toList();
        StringBuilder yaml = new StringBuilder("version: 1\nquestions:\n");
        for (String id : ids) {
            yaml.append("  - id: ").append(id).append('\n')
                    .append("    question: \"How do I lock a table?\"\n")
                    .append("    category: en-natural\n")
                    .append("    source: docs\n")
                    .append("    external_id: a.adoc\n")
                    .append("    heading_contains: \"LOCK TABLE\"\n");
        }
        Path file = write(yaml.toString());

        EvalReport report = runner.run(file);

        List<String> expected = ids.stream()
                .filter(id -> EvalSplit.isTune(id, 42L))
                .toList();
        assertThat(expected).isNotEmpty().hasSizeLessThan(ids.size());
        assertThat(report.totalQuestions()).isEqualTo(expected.size());
        assertThat(report.results()).extracting(EvalReport.QuestionResult::id)
                .containsExactlyElementsOf(expected);
    }

    @Test
    void productFilterAndOverrideAreAppliedBeforeTheSplit() throws Exception {
        Path file = write("""
                version: 1
                questions:
                  - id: a-1
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: prod-a
                    external_id: a.adoc
                  - id: b-1
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: prod-b
                    external_id: a.adoc
                """);
        SearchResult result = new SearchResult("q", "q", List.of(), 0, 0, false, "keyword",
                Instant.EPOCH);
        io.github.dkruempe.kb.search.EffectiveProductProfile profile =
                new io.github.dkruempe.kb.search.EffectiveProductProfile("prod-a", null, "prod-a",
                        new KbProperties.ProductProfile());
        when(search.explain(any(SearchRequest.class), any(),
                org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.anyBoolean()))
                .thenAnswer(invocation -> SearchService.SearchExplanation.of(result));
        EvalRunner.EvalRunConfig config = new EvalRunner.EvalRunConfig("keyword", 5, "off", 42,
                "prod-a", List.of(), profile, false, false, false, false);

        EvalReport report = runner.run(file, (completed, total) -> { }, config);

        assertThat(report.totalQuestions()).isEqualTo(1);
        org.mockito.Mockito.verify(search).explain(any(SearchRequest.class),
                org.mockito.ArgumentMatchers.eq(profile), org.mockito.ArgumentMatchers.eq(false),
                org.mockito.ArgumentMatchers.eq(false));
    }

    @Test
    void recordsContentShaFromTheSameCorpusSnapshotAsCounts() throws Exception {
        when(documents.corpusFingerprint()).thenReturn("205:42:deadbeef");
        Path file = write("""
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);

        EvalReport report = runner.run(file);

        assertThat(report.corpus().contentSha()).isEqualTo("deadbeef");
        assertThat(report.table().corpusFingerprint()).isEqualTo("35837:205:42:deadbeef");
        assertThat(report.table().corpusContentSha256()).isEqualTo("deadbeef");
        verify(documents, times(1)).corpusFingerprint();
        verify(documents, times(1)).count();
        verify(chunks, times(1)).countActive();
        verify(sections, times(1)).count();
        verify(indexState, times(1)).load();
    }

    @Test
    void db2AliasCoversBothPlatformsWithoutScopeFalsePositive() throws Exception {
        properties.getEval().setIgnoreProduct(true);
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return SearchService.SearchExplanation.of(resultWithScope(request, List.of(),
                    "expanded query", "db2", "evidence_product",
                    "product_evidence_clear_margin"));
        });
        Path file = write("""
                version: 1
                questions:
                  - id: db2-luw-question
                    question: "How do I read a Db2 LUW SQLCODE?"
                    category: identifier
                    source: docs
                    product: db2-luw
                    external_id: a.adoc
                """);

        EvalReport report = runner.run(file);

        EvalReport.ScopeMetrics scope = report.scope();
        assertThat(scope.labelledQuestions()).isEqualTo(1);
        assertThat(scope.falsePositiveRateDenominator()).isEqualTo(1);
        assertThat(scope.falsePositives()).isZero();
        assertThat(scope.falsePositiveRate()).isZero();
        assertThat(report.results()).singleElement().satisfies(result -> {
            assertThat(result.effectiveProduct()).isEqualTo("db2");
            assertThat(result.scopeStrategy()).isEqualTo("evidence_product");
            assertThat(result.scopeReason()).isEqualTo("product_evidence_clear_margin");
        });
    }

    @Test
    void nullGoldIsReportedSeparatelyAndExcludedFromFalsePositiveDenominator() throws Exception {
        properties.getEval().setIgnoreProduct(true);
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return SearchService.SearchExplanation.of(resultWithScope(request, List.of(),
                    "expanded query", "postgresql", "evidence_product",
                    "product_evidence_clear_margin"));
        });
        Path file = write("""
                version: 1
                questions:
                  - id: null-gold
                    question: "How do I vacuum a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                  - id: wrong-scope
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: spring-boot
                    external_id: a.adoc
                """);

        EvalReport report = runner.run(file);

        EvalReport.ScopeMetrics scope = report.scope();
        assertThat(scope.labelledQuestions()).isEqualTo(1);
        assertThat(scope.falsePositiveRateDenominator()).isEqualTo(1);
        assertThat(scope.falsePositives()).isEqualTo(1);
        assertThat(scope.falsePositiveRate()).isEqualTo(1.0);
        assertThat(scope.goldNullQuestions()).isEqualTo(1);
        assertThat(scope.goldNullWithEffectiveProduct()).isEqualTo(1);
        assertThat(scope.explicitScopedQuestions()).isZero();
        assertThat(report.renderMarkdown())
                .contains("| Labelled questions (gold product present, valid) | 1 |")
                .contains("| Automatic scope false positives | 1/1 (100.0%) |")
                .contains("| Gold-null questions (excluded from FP denominator) | 1 |");
    }

    @Test
    void explicitScopeHasZeroFalsePositivesAndReportsExplicitStrategy() throws Exception {
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            return SearchService.SearchExplanation.of(resultWithScope(request, List.of(),
                    "expanded query", "spring-boot", "explicit", "explicit_product"));
        });
        Path file = write("""
                version: 1
                questions:
                  - id: explicit
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: spring-boot
                    external_id: a.adoc
                """);

        EvalReport report = runner.run(file);

        assertThat(report.scope().labelledQuestions()).isEqualTo(1);
        assertThat(report.scope().falsePositives()).isZero();
        assertThat(report.scope().explicitScopedQuestions()).isEqualTo(1);
        assertThat(report.results()).singleElement().satisfies(result -> {
            assertThat(result.effectiveProduct()).isEqualTo("spring-boot");
            assertThat(result.scopeStrategy()).isEqualTo("explicit");
            assertThat(result.scopeReason()).isEqualTo("explicit_product");
        });
    }

    @Test
    void splitAndConfigProvenanceAreRecorded() throws Exception {
        properties.getEval().setSplit("tune");
        List<String> ids = java.util.stream.IntStream.rangeClosed(1, 12)
                .mapToObj(index -> String.format("q-%02d", index))
                .toList();
        StringBuilder yaml = new StringBuilder("version: 1\nquestions:\n");
        for (String id : ids) {
            yaml.append("  - id: ").append(id).append('\n')
                    .append("    question: \"How do I lock a table?\"\n")
                    .append("    category: en-natural\n")
                    .append("    source: docs\n")
                    .append("    external_id: a.adoc\n")
                    .append("    heading_contains: \"LOCK TABLE\"\n");
        }
        Path file = write(yaml.toString());

        EvalReport first = runner.run(file);

        List<String> expected = ids.stream()
                .filter(id -> EvalSplit.isTune(id, 42L))
                .toList();
        EvalReport.RunConfig config = first.runConfig();
        assertThat(config.split()).isEqualTo("tune");
        assertThat(config.splitSeed()).isEqualTo(42L);
        assertThat(config.productFilter()).isNull();
        assertThat(config.questionsBefore()).isEqualTo(12);
        assertThat(config.questionsAfter()).isEqualTo(expected.size());
        assertThat(config.selectedQuestionIdsHash()).isNotBlank();
        assertThat(config.configHash()).isNotBlank();
        assertThat(config.flags()).containsEntry("autoScope", true)
                .containsEntry("answerabilityRule", "strict");

        EvalReport second = runner.run(file);
        assertThat(second.runConfig().configHash()).isEqualTo(config.configHash());

        properties.getSearch().setAutoScope(false);
        EvalReport changed = runner.run(file);
        assertThat(changed.runConfig().configHash()).isNotEqualTo(config.configHash());
        assertThat(changed.runConfig().flags()).containsEntry("autoScope", false);
    }

    @Test
    void productFilterMetadataIsRecorded() throws Exception {
        Path file = write("""
                version: 1
                questions:
                  - id: a-1
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: prod-a
                    external_id: a.adoc
                  - id: b-1
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: prod-b
                    external_id: a.adoc
                """);
        SearchResult result = resultWithScope(new SearchRequest("q", 5, "keyword", "prod-a",
                null, null, 300), List.of(), "expanded", "prod-a", "explicit", "explicit_product");
        io.github.dkruempe.kb.search.EffectiveProductProfile profile =
                new io.github.dkruempe.kb.search.EffectiveProductProfile("prod-a", null, "prod-a",
                        new KbProperties.ProductProfile());
        when(search.explain(any(SearchRequest.class), any(),
                org.mockito.ArgumentMatchers.anyBoolean(),
                org.mockito.ArgumentMatchers.anyBoolean()))
                .thenAnswer(invocation -> SearchService.SearchExplanation.of(result));
        EvalRunner.EvalRunConfig config = new EvalRunner.EvalRunConfig("keyword", 5, "off", 42,
                "PROD-A", List.of(), profile, false, false, false, false);

        EvalReport report = runner.run(file, (completed, total) -> { }, config);

        assertThat(report.runConfig().productFilter()).isEqualTo("prod-a");
        assertThat(report.runConfig().questionsBefore()).isEqualTo(2);
        assertThat(report.runConfig().questionsAfter()).isEqualTo(1);
        assertThat(report.runConfig().split()).isEqualTo("off");
    }

    @Test
    void captureRecordsRequestDerivedScopeEvidenceAndHits() throws Exception {
        properties.getEval().setCapture(tempDir.resolve("capture").toString());
        when(search.productEvidence("How do I lock a table?", "spring-boot"))
                .thenReturn(new ProductEvidence.Decision(ProductEvidence.Strength.CLEAR,
                        "spring-boot", List.of(), "spring-boot", "explicit_product"));
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            List<SearchHit> hits = List.of(hit(10L, "Locking Manual > LOCK TABLE",
                    "exclusive lock on a table"));
            return SearchService.SearchExplanation.of(resultWithScope(request, hits,
                    "expanded lock query", "spring-boot", "explicit", "explicit_product"));
        });
        Path file = write("""
                version: 1
                questions:
                  - id: captured
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: spring-boot
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);

        runner.runAndWrite(file);

        JsonNode capture = JsonMapper.builder().build()
                .readTree(tempDir.resolve("capture/questions.json").toFile());
        assertThat(capture.isArray()).isTrue();
        JsonNode row = capture.get(0);
        assertThat(row.path("id").asString()).isEqualTo("captured");
        assertThat(row.path("requestProduct").asString()).isEqualTo("spring-boot");
        assertThat(row.path("requestedTopK").asInt()).isEqualTo(10);
        assertThat(row.path("expandedQuery").asString()).isEqualTo("expanded lock query");
        assertThat(row.path("effectiveProduct").asString()).isEqualTo("spring-boot");
        assertThat(row.path("scopeStrategy").asString()).isEqualTo("explicit");
        assertThat(row.path("scopeReason").asString()).isEqualTo("explicit_product");
        assertThat(row.path("productEvidence").path("product").asString())
                .isEqualTo("spring-boot");
        assertThat(row.path("productEvidence").path("reason").asString())
                .isEqualTo("explicit_product");
        assertThat(row.path("hits")).hasSize(1);
        JsonNode capturedHit = row.path("hits").get(0);
        assertThat(capturedHit.path("chunkId").asLong()).isEqualTo(100L);
        assertThat(capturedHit.path("docId").asLong()).isEqualTo(10L);
        assertThat(capturedHit.path("product").asString()).isEqualTo("product");
        assertThat(capturedHit.path("headingPath").asString())
                .isEqualTo("Locking Manual > LOCK TABLE");
        assertThat(capturedHit.path("title").asString()).isEqualTo("Title");
    }

    @Test
    void captureHonorsIgnoreProductAndOverrideContext() throws Exception {
        properties.getEval().setCapture(tempDir.resolve("capture").toString());
        when(search.productEvidence("How do I lock a table?", null))
                .thenReturn(new ProductEvidence.Decision(ProductEvidence.Strength.CLEAR,
                        "spring-boot", List.of(), null, "clear_margin"));
        io.github.dkruempe.kb.search.EffectiveProductProfile profile =
                new io.github.dkruempe.kb.search.EffectiveProductProfile("spring-boot", null,
                        "spring-boot", new KbProperties.ProductProfile());
        SearchResult overridden = resultWithScope(
                new SearchRequest("How do I lock a table?", 10, "hybrid", null, null, null, 300),
                List.of(hit(10L, "Locking Manual > LOCK TABLE", "exclusive lock on a table")),
                "expanded", "spring-boot", "evidence_product", "product_evidence_clear_margin");
        when(search.explain(any(SearchRequest.class), eq(profile), eq(false), eq(false)))
                .thenAnswer(invocation -> SearchService.SearchExplanation.of(overridden));
        Path file = write("""
                version: 1
                questions:
                  - id: captured-override
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: spring-boot
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);
        EvalRunner.EvalRunConfig config = new EvalRunner.EvalRunConfig("hybrid", 10, "off", 42,
                null, List.of(), profile, false, false, false, true);

        runner.runAndWrite(file, (completed, total) -> { }, config);

        verify(search).productEvidence("How do I lock a table?", null);
        JsonNode row = JsonMapper.builder().build()
                .readTree(tempDir.resolve("capture/questions.json").toFile()).get(0);
        assertThat(row.path("requestProduct").isNull()).isTrue();
        assertThat(row.path("overrideProduct").asString()).isEqualTo("spring-boot");
        assertThat(row.path("effectiveProduct").asString()).isEqualTo("spring-boot");
        assertThat(row.path("scopeStrategy").asString()).isEqualTo("evidence_product");
        assertThat(row.path("scopeReason").asString())
                .isEqualTo("product_evidence_clear_margin");
        assertThat(row.path("productEvidence").path("product").asString())
                .isEqualTo("spring-boot");
    }

    @Test
    void negativesUseTheSameRequestContractAsPositivesAndWriteExplicitDenominators()
            throws Exception {
        properties.getEval().setMode("hybrid");
        properties.getEval().setTopK(7);
        properties.getEval().setSnippetTokens(120);
        List<SearchRequest> requests = new ArrayList<>();
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            requests.add(request);
            if (request.query().toLowerCase().contains("lock")) {
                return SearchService.SearchExplanation.of(resultWithScope(request,
                        List.of(hit(11L, "Other > LOCK TABLE", "wrong"),
                                hit(10L, "Locking Manual > LOCK TABLE", "exclusive lock")),
                        "expanded", "spring-boot", "explicit", "explicit_product"));
            }
            return SearchService.SearchExplanation.of(resultWithAnswerable(request, false));
        });
        Path file = write("""
                version: 1
                questions:
                  - id: positive
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: spring-boot
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);
        Path probes = tempDir.resolve("probes.yaml");
        Files.writeString(probes, """
                version: 1
                probes:
                  - id: neg-1
                    question: "What is an off corpus zzz topic?"
                    kind: off-corpus
                    lang: en
                    anchor_terms: ["zzz"]
                    why: "not in the corpus"
                """);

        runner.run(file);
        runner.runNegatives(probes);

        SearchRequest positive = requests.stream()
                .filter(request -> request.query().contains("lock"))
                .findFirst().orElseThrow();
        SearchRequest negative = requests.stream()
                .filter(request -> request.query().contains("off corpus"))
                .findFirst().orElseThrow();
        assertThat(positive.mode()).isEqualTo("hybrid");
        assertThat(positive.topK()).isEqualTo(7);
        assertThat(positive.maxSnippetTokens()).isEqualTo(120);
        assertThat(negative.mode()).isEqualTo(positive.mode());
        assertThat(negative.topK()).isEqualTo(positive.topK());
        assertThat(negative.maxSnippetTokens()).isEqualTo(positive.maxSnippetTokens());
        assertThat(positive.product()).isEqualTo("spring-boot");
        assertThat(negative.product()).isNull();

        JsonNode json = JsonMapper.builder().build()
                .readTree(tempDir.resolve("eval/answerability.json").toFile());
        assertThat(json.path("positivesTotal").asInt()).isEqualTo(1);
        assertThat(json.path("positivesWithHit").asInt()).isEqualTo(1);
        assertThat(json.path("answerableAll").asInt()).isEqualTo(1);
        assertThat(json.path("answerableWithHit").asInt()).isEqualTo(1);
        assertThat(json.path("tprAll").asDouble()).isEqualTo(1.0);
        assertThat(json.path("tprGivenHit10").asDouble()).isEqualTo(1.0);
        assertThat(json.path("supportAt1").asDouble()).isEqualTo(1.0);
        assertThat(json.path("supportAt5").asDouble()).isEqualTo(1.0);
        assertThat(json.path("requestContract").path("mode").asString()).isEqualTo("hybrid");
        assertThat(json.path("requestContract").path("topK").asInt()).isEqualTo(7);
        assertThat(json.path("requestContract").path("snippetTokens").asInt()).isEqualTo(120);
        assertThat(json.path("requestContract").path("negativeProductPolicy").asString())
                .isEqualTo("probe product when declared, null otherwise");
        assertThat(json.path("modelNote").asString()).isNotBlank();

        String audit = Files.readString(tempDir.resolve("eval/answerability-audit.md"));
        assertThat(audit)
                .contains("Request contract (same mode, topK and snippet budget for positive "
                        + "and negative rows): mode=hybrid, topK=7, snippetTokens=120; "
                        + "ignoreProduct=false, positive product policy=gold question product; "
                        + "negative product policy=probe product when declared, else null")
                .contains("Positive denominators: all valid positives = 1")
                .contains("positives with hit@10 = 1")
                .contains("supplied 1-probe set")
                .doesNotContain("300-entry set");
    }

    @Test
    void wrongProductProbeKeepsItsDeclaredScopeWhenGoldProductsAreIgnored() throws Exception {
        properties.getEval().setMode("hybrid");
        properties.getEval().setTopK(7);
        properties.getEval().setIgnoreProduct(true);
        List<SearchRequest> requests = new ArrayList<>();
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation -> {
            SearchRequest request = invocation.getArgument(0);
            requests.add(request);
            if (request.query().toLowerCase().contains("lock")) {
                return SearchService.SearchExplanation.of(resultWithScope(request,
                        List.of(hit(10L, "Locking Manual > LOCK TABLE", "exclusive lock")),
                        "expanded", "spring-boot", "evidence_product",
                        "product_evidence_clear_margin"));
            }
            return SearchService.SearchExplanation.of(resultWithAnswerable(request, false));
        });
        Path file = write("""
                version: 1
                questions:
                  - id: positive
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    product: spring-boot
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                """);
        Path probes = tempDir.resolve("probes.yaml");
        Files.writeString(probes, """
                version: 1
                probes:
                  - id: wp-1
                    question: "How do I configure Spring Boot actuator endpoints?"
                    kind: wrong-product
                    product: db2-luw
                    lang: en
                    anchor_terms: ["actuator endpoint"]
                    why: "must be refused under db2-luw"
                """);

        runner.run(file);
        runner.runNegatives(probes);

        SearchRequest positive = requests.stream()
                .filter(request -> request.query().contains("lock"))
                .findFirst().orElseThrow();
        SearchRequest negative = requests.stream()
                .filter(request -> request.query().contains("actuator"))
                .findFirst().orElseThrow();
        assertThat(positive.product()).isNull();
        assertThat(negative.product()).isEqualTo("db2-luw");
        assertThat(negative.mode()).isEqualTo(positive.mode());
        assertThat(negative.topK()).isEqualTo(positive.topK());
        assertThat(negative.maxSnippetTokens()).isEqualTo(positive.maxSnippetTokens());
        JsonNode json = JsonMapper.builder().build()
                .readTree(tempDir.resolve("eval/answerability.json").toFile());
        assertThat(json.path("requestContract").path("ignoreProduct").asBoolean()).isTrue();
        assertThat(json.path("requestContract").path("productPolicy").asString())
                .isEqualTo("null (ignoreProduct)");
    }

    @Test
    void nullSnippetAndMissingChunkTextDoNotCrashTermCheck() throws Exception {
        SearchHit nullSnippet = new SearchHit(100L, 10L, "Title", "uri", "product", "1.0",
                "GIT_REPO", "APACHE2", "en", "Locking Manual > LOCK TABLE", 1.0, null, 1, 2);
        when(search.explain(any(SearchRequest.class))).thenAnswer(invocation ->
                SearchService.SearchExplanation.of(result(invocation.getArgument(0),
                        List.of(nullSnippet))));
        when(chunks.findById(100L)).thenReturn(Optional.empty());
        Path file = write("""
                version: 1
                questions:
                  - id: null-snippet
                    question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contains: "LOCK TABLE"
                    must_contain_terms: ["exclusive"]
                """);

        EvalReport report = runner.run(file);

        assertThat(report.termChecked()).isEqualTo(1);
        assertThat(report.termMatched()).isZero();
        assertThat(report.results()).singleElement().satisfies(result -> {
            assertThat(result.status()).isEqualTo(EvalReport.Status.HIT);
            assertThat(result.termsChecked()).isTrue();
            assertThat(result.termsFound()).isFalse();
        });
    }

    private Path write(String yaml) throws Exception {
        Path file = tempDir.resolve("questions.yaml");
        Files.writeString(file, yaml);
        return file;
    }

    private static SearchResult result(SearchRequest request, List<SearchHit> hits) {
        return new SearchResult(request.query(), request.query(), hits, hits.size(), hits.size(),
                false, request.mode(), Instant.EPOCH);
    }

    private static SearchResult resultWithScope(SearchRequest request, List<SearchHit> hits,
            String expandedQuery, String effectiveProduct, String scopeStrategy,
            String scopeReason) {
        return new SearchResult(request.query(), expandedQuery, hits, hits.size(), hits.size(),
                false, 0, request.mode(), Instant.EPOCH, hits.size(), 0.9, true, "ok",
                "mixed", false, 0.9, "term_coverage_v1", SearchTimings.EMPTY, "answerable",
                effectiveProduct, null, scopeStrategy, scopeReason, false);
    }

    private static SearchResult resultWithAnswerable(SearchRequest request, boolean answerable) {
        return new SearchResult(request.query(), request.query(), List.of(), 0, 0, false, 0,
                request.mode(), Instant.EPOCH, 0, 0.1, answerable, "no_match", "mixed", false,
                0.0, "term_coverage_v1", SearchTimings.EMPTY,
                answerable ? "answerable" : "no_match", null, null, "unscoped", null, false);
    }

    private static SearchHit hit(long docId, String heading, String snippet) {
        return new SearchHit(docId * 10, docId, "Title", "uri", "product", "1.0", "GIT_REPO", "APACHE2",
                "en", heading, 1.0, snippet, 1, 2);
    }

    private static DocumentRecord document(long id, String externalId, String title) {
        return new DocumentRecord(id, 1L, externalId, "uri", title, "product", "1.0", "en",
                "text/asciidoc", "APACHE2", "hash", null, null, null, 1L,
                DocumentStatus.ACTIVE, Instant.EPOCH, Instant.EPOCH);
    }
}
