package io.github.dkruempe.kb.eval;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeMap;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.IndexState;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.domain.SectionRecord;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.EffectiveProductProfile;
import io.github.dkruempe.kb.search.ProductScope;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.store.IndexStateRepository;
import io.github.dkruempe.kb.store.SectionRepository;
import io.github.dkruempe.kb.store.SourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

/**
 * Runs the gold question set against the live index: resolves each expected
 * document from Derby, searches with the same {@link SearchService} the MCP
 * tool uses, and reports Recall@K, MRR@K, latency and citation resolvability.
 *
 * <p>Questions whose expected document cannot be resolved are reported as
 * invalid and excluded from the metrics; they almost always mean the corpus is
 * missing or the gold set drifted.
 */
@Service
public class EvalRunner {

    private static final Logger log = LoggerFactory.getLogger(EvalRunner.class);

    private final EvalSetLoader loader;
    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final SearchService searchService;
    private final DocumentService documentService;
    private final KbProperties properties;
    private final AnswerabilityProbeLoader probeLoader;
    private final IndexStateRepository indexState;
    private final SectionRepository sections;
    private final EvalTargetResolver targetResolver;
    private volatile List<QuestionDiagnostic> lastDiagnostics = List.of();
    private volatile List<Map<String, Object>> lastTableDiagnostics = List.of();
    private volatile List<Map<String, Object>> lastCapture = List.of();
    private volatile AnswerabilityCounts lastAnswerability = new AnswerabilityCounts(0, 0, 0, 0);
    private volatile java.util.List<String> lastFalseNegatives = java.util.List.of();
    private volatile java.util.List<AnswerabilitySample> lastPositiveSamples = java.util.List.of();
    private volatile java.util.List<AnswerabilitySample> lastNegativeSamples = java.util.List.of();
    private volatile RequestContract lastContract = RequestContract.DEFAULT;
    private volatile String lastModelNote = "";

    /**
     * Request contract shared by positive and negative answerability rows:
     * mode, top-K, snippet budget and the ignore-product policy.
     */
    public record RequestContract(String mode, int topK, int snippetTokens,
            boolean ignoreProduct) {

        public static final RequestContract DEFAULT = new RequestContract("auto", 5, 300, false);

        public Map<String, Object> toMap() {
            Map<String, Object> map = new LinkedHashMap<>();
            map.put("mode", mode);
            map.put("topK", topK);
            map.put("snippetTokens", snippetTokens);
            map.put("ignoreProduct", ignoreProduct);
            map.put("productPolicy",
                    ignoreProduct ? "null (ignoreProduct)" : "gold question product");
            map.put("negativeProductPolicy",
                    "probe product when declared, null otherwise");
            return map;
        }
    }

    public EvalRunner(EvalSetLoader loader, SourceRepository sources, DocumentRepository documents,
            ChunkRepository chunks, SearchService searchService, DocumentService documentService,
            KbProperties properties, AnswerabilityProbeLoader probeLoader,
            IndexStateRepository indexState, SectionRepository sections) {
        this.loader = loader;
        this.documents = documents;
        this.chunks = chunks;
        this.searchService = searchService;
        this.documentService = documentService;
        this.properties = properties;
        this.probeLoader = probeLoader;
        this.indexState = indexState;
        this.sections = sections;
        this.targetResolver = new EvalTargetResolver(sources, documents);
    }

    /** Receives the number of finished questions after each one. */
    @FunctionalInterface
    public interface ProgressListener {
        void onQuestion(int completed, int total);
    }

    private static final ProgressListener NO_PROGRESS = (completed, total) -> {
        // No-op for callers that do not display progress.
    };

    /** Explicit knobs for evaluation runs; the optimizer uses this instead of mutating the shared bean. */
    public record EvalRunConfig(String mode, int topK, String split, long splitSeed,
            String product, java.util.List<String> questionIds,
            EffectiveProductProfile override, boolean recordQuery, boolean recordMetrics,
            boolean warmup, boolean ignoreProduct) {

        public EvalRunConfig {
            mode = mode == null || mode.isBlank() ? "keyword" : mode;
            split = split == null || split.isBlank() ? EvalSplit.OFF : split;
            questionIds = questionIds == null ? java.util.List.of()
                    : java.util.List.copyOf(questionIds);
        }

        public static EvalRunConfig from(KbProperties.Eval eval) {
            return new EvalRunConfig(eval.getMode(), eval.getTopK(), eval.getSplit(),
                    eval.getSplitSeed(), null, java.util.List.of(), null, true, true,
                    eval.isWarmup(), eval.isIgnoreProduct());
        }
    }

    public EvalReport runAndWrite(Path evalFile) throws IOException {
        return runAndWrite(evalFile, NO_PROGRESS);
    }

    public EvalReport runAndWrite(Path evalFile, ProgressListener progress) throws IOException {
        return runAndWrite(evalFile, progress, EvalRunConfig.from(properties.getEval()));
    }

    public EvalReport runAndWrite(Path evalFile, ProgressListener progress,
            EvalRunConfig config) throws IOException {
        EvalReport report = run(evalFile, progress, config);
        Path outputDir = outputDir();
        Files.createDirectories(outputDir);
        Path json = outputDir.resolve("eval-report.json");
        Path markdown = outputDir.resolve("eval-report.md");

        ObjectMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
        mapper.writeValue(json.toFile(), report);
        Files.writeString(markdown, report.renderMarkdown());

        String captureDir = properties.getEval().getCapture();
        if (captureDir != null && !captureDir.isBlank()) {
            Path dir = Path.of(captureDir).toAbsolutePath().normalize();
            Files.createDirectories(dir);
            String name = evalFile.getFileName() == null
                    ? "eval"
                    : evalFile.getFileName().toString().replaceFirst("\\.[^.]+$", "");
            Path capture = dir.resolve(name + ".json");
            mapper.writeValue(capture.toFile(), lastCapture);
            log.info("Eval capture written to {}", capture.toAbsolutePath());
        }

        if (properties.getEval().isDiagnostics()) {
            Path diagnostics = outputDir.resolve("eval-diagnostics.md");
            Files.writeString(diagnostics, renderDiagnostics());
            Path tableDiagnostics = outputDir.resolve("eval-table-diagnostics.json");
            mapper.writeValue(tableDiagnostics.toFile(), lastTableDiagnostics);
            log.info("Eval diagnostics written to {} and {}", diagnostics.toAbsolutePath(),
                    tableDiagnostics.toAbsolutePath());
        }

        log.info("Eval report written to {} and {}", markdown.toAbsolutePath(), json.toAbsolutePath());
        return report;
    }

    public EvalReport run(Path evalFile) {
        return run(evalFile, NO_PROGRESS);
    }

    public EvalReport run(Path evalFile, ProgressListener progress) {
        return run(evalFile, progress, EvalRunConfig.from(properties.getEval()));
    }

    public EvalReport run(Path evalFile, ProgressListener progress, EvalRunConfig config) {
        EvalQuestionSet questionSet = loader.load(evalFile);
        int questionsBefore = questionSet.questions().size();
        List<EvalQuestion> questions = questionSet.questions();
        if (config.product() != null && !config.product().isBlank()) {
            questions = questions.stream()
                    .filter(question -> question.product() != null
                            && io.github.dkruempe.kb.search.ProductScope.appliesToScope(
                                    question.product(), config.product()))
                    .toList();
        }
        if (config.questionIds() != null && !config.questionIds().isEmpty()) {
            java.util.Set<String> ids = java.util.Set.copyOf(config.questionIds());
            questions = questions.stream().filter(question -> ids.contains(question.id())).toList();
        }
        questions = EvalSplit.filter(questions, config.split(), config.splitSeed());
        if (questions.size() != questionSet.questions().size()) {
            log.info("Eval filter/split '{}' product={} selected {} of {} questions (seed {})",
                    config.split(), config.product(), questions.size(),
                    questionSet.questions().size(), config.splitSeed());
        }
        int topK = Math.max(1, config.topK());
        int snippetTokens = Math.max(40, properties.getEval().getSnippetTokens());
        String mode = config.mode() == null
                ? "keyword"
                : config.mode().strip().toLowerCase(java.util.Locale.ROOT);
        boolean ignoreProduct = config.ignoreProduct();
        if (ignoreProduct) {
            log.info("Eval product filter ignored: all questions run with product=null");
        }
        lastContract = new RequestContract(mode, topK, snippetTokens, ignoreProduct);
        EvalReport.RunConfig runConfig = runConfig(config, questionsBefore, questions, topK, mode,
                ignoreProduct);
        CorpusSnapshot snapshot = snapshot();
        EvalReport.CorpusFingerprint fingerprint = snapshot.fingerprint();

        Map<String, EvalTargetResolver.Resolution> resolutions = new HashMap<>();
        for (EvalQuestion question : questions) {
            resolutions.computeIfAbsent(resolutionKey(question), key -> resolve(question));
        }
        List<EvalReport.QuestionResult> results = new ArrayList<>();
        List<QuestionDiagnostic> diagnostics = new ArrayList<>();
        List<Map<String, Object>> tableDiagnostics = new ArrayList<>();
        List<Map<String, Object>> capture = new ArrayList<>();
        List<Integer> validRanks = new ArrayList<>();
        List<Integer> strictRanks = new ArrayList<>();
        List<Long> latencies = new ArrayList<>();
        int positives = 0;
        int positivesAnswerable = 0;
        int positivesWithHit = 0;
        int positiveHitsAnswerable = 0;
        java.util.List<String> falseNegatives = new ArrayList<>();
        java.util.List<AnswerabilitySample> positiveSamples = new ArrayList<>();
        long citationChecked = 0;
        long citationResolvable = 0;
        long termChecked = 0;
        long termMatched = 0;
        long tableSectionCount = 0;
        long tableDocTermCount = 0;
        long tableSectionTermCount = 0;
        long tableSectionTermStrictCount = 0;
        long tableTargetTotal = 0;
        long docTermCount = 0;
        long sectionCount = 0;
        int tableBranchActiveQuestions = 0;
        int tableIntentPrefilterCount = 0;
        int tableIntentFinalCount = 0;
        int tableIntentFalsePositiveCount = 0;
        int scopeLabelledQuestions = 0;
        int scopeFalsePositives = 0;
        int scopeGoldNullQuestions = 0;
        int scopeGoldNullWithEffectiveProduct = 0;
        int scopeExplicitScopedQuestions = 0;
        boolean tableIntentRarityEvaluated = false;
        java.util.List<Long> tableTargetIds = new ArrayList<>();
        java.util.List<EvalReport.TargetAnchor> tableTargetAnchors = new ArrayList<>();
        java.util.List<EvalReport.TargetAnchor> tableExcludedAnchors = new ArrayList<>();
        boolean intentProbes = evalFile.getFileName() != null
                && evalFile.getFileName().toString().contains("intent-negative");
        String effectiveMode = mode;

        long warmupMs = 0;
        if (config.warmup()) {
            EvalQuestion warmupQuestion = questions.stream()
                    .filter(question -> resolutions.get(resolutionKey(question)).valid())
                    .findFirst()
                    .orElse(null);
            String warmupQuery = warmupQuestion == null ? "warmup" : warmupQuestion.question();
            String warmupProduct = warmupQuestion == null || ignoreProduct
                    ? null
                    : warmupQuestion.product();
            long warmupStart = System.nanoTime();
            try {
                SearchRequest warmup = new SearchRequest(
                        warmupQuery, topK, mode, warmupProduct, null, null, snippetTokens);
                if (config.override() == null && config.recordQuery() && config.recordMetrics()) {
                    searchService.search(warmup);
                } else {
                    searchService.search(warmup, config.override(), false, false);
                }
            } catch (RuntimeException e) {
                log.warn("Eval warmup failed (continuing): {}", e.getMessage());
            }
            warmupMs = (System.nanoTime() - warmupStart) / 1_000_000;
            log.info("Eval warmup completed in {} ms (excluded from p50/p95)", warmupMs);
        }

        for (EvalQuestion question : questions) {
            EvalTargetResolver.Resolution resolution = resolutions.computeIfAbsent(
                    resolutionKey(question), key -> resolve(question));
            if (!resolution.valid()) {
                results.add(invalid(question, resolution.reason()));
                progress.onQuestion(results.size(), questions.size());
                continue;
            }

            long start = System.nanoTime();
            SearchRequest questionRequest = new SearchRequest(
                    question.question(), topK, mode, ignoreProduct ? null : question.product(),
                    null, null, snippetTokens);
            SearchService.SearchExplanation explanation =
                    config.override() == null && config.recordQuery() && config.recordMetrics()
                            ? searchService.explain(questionRequest)
                            : searchService.explain(questionRequest, config.override(),
                                    config.recordQuery(), config.recordMetrics());
            SearchResult result = explanation.result();
            String goldProduct = ProductScope.normalize(question.product());
            String reportedEffective = ProductScope.normalize(result.effectiveProduct());
            String reportedStrategy = result.scopeStrategy();
            String reportedReason = result.scopeReason();
            boolean explicitScoped = !ignoreProduct && goldProduct != null;
            if (explicitScoped) {
                scopeExplicitScopedQuestions++;
                if (reportedEffective == null) {
                    reportedEffective = goldProduct;
                }
                if (reportedStrategy == null) {
                    reportedStrategy = SearchResult.SCOPE_EXPLICIT;
                }
                if (reportedReason == null) {
                    reportedReason = "explicit_product";
                }
            }
            if (goldProduct == null) {
                scopeGoldNullQuestions++;
                if (reportedEffective != null) {
                    scopeGoldNullWithEffectiveProduct++;
                }
            } else {
                scopeLabelledQuestions++;
                boolean automatic = !explicitScoped
                        && !SearchResult.SCOPE_EXPLICIT.equals(reportedStrategy);
                if (automatic && reportedEffective != null
                        && !ProductScope.appliesToScope(goldProduct, reportedEffective)) {
                    scopeFalsePositives++;
                }
            }
            if (properties.getEval().getCapture() != null
                    && !properties.getEval().getCapture().isBlank()) {
                Map<String, Object> captured = new LinkedHashMap<>();
                captured.put("id", question.id());
                captured.put("mode", result.mode());
                captured.put("requestedMode", mode);
                captured.put("requestProduct", questionRequest.product());
                captured.put("requestedTopK", topK);
                captured.put("requestedSnippetTokens", snippetTokens);
                if (config.override() != null) {
                    captured.put("overrideProduct", config.override().product());
                }
                captured.put("chunkIds", result.hits().stream().map(SearchHit::chunkId).toList());
                captured.put("scores", result.hits().stream().map(SearchHit::score).toList());
                captured.put("keywordRanks",
                        result.hits().stream().map(SearchHit::keywordRank).toList());
                captured.put("vectorRanks",
                        result.hits().stream().map(SearchHit::vectorRank).toList());
                captured.put("expandedQuery", result.expandedQuery());
                captured.put("effectiveProduct", reportedEffective);
                captured.put("effectiveVersion", result.effectiveVersion());
                captured.put("scopeStrategy", reportedStrategy);
                captured.put("scopeReason", reportedReason);
                captured.put("answerabilityStatus", result.answerabilityStatus());
                captured.put("answerabilityReason", result.answerabilityReason());
                captured.put("answerabilityMethod", result.answerabilityMethod());
                captured.put("answerable", result.answerable());
                captured.put("confidence", result.confidence());
                try {
                    captured.put("productEvidence", searchService.productEvidence(
                            question.question(), questionRequest.product()).toMap(5));
                } catch (RuntimeException e) {
                    captured.put("productEvidence", null);
                }
                captured.put("hits", result.hits().stream().map(hit -> {
                    Map<String, Object> row = new LinkedHashMap<>();
                    row.put("chunkId", hit.chunkId());
                    row.put("docId", hit.docId());
                    row.put("title", hit.title());
                    row.put("product", hit.product());
                    row.put("headingPath", hit.headingPath());
                    row.put("score", hit.score());
                    row.put("chunkKind", hit.chunkKind());
                    return row;
                }).toList());
                captured.put("tableIntentPrefilter",
                        explanation.stages().tableIntentPrefilter());
                captured.put("tableBranchActive", explanation.stages().tableBranchActive());
                captured.put("buildSha", io.github.dkruempe.kb.config.BuildInfo.commit());
                capture.add(captured);
            }
            TableGold tableGold = tableGold(question, resolution);
            // `deep` is a requested mode that resolves to hybrid at retrieval.
            // Keep the requested label in the report so a deep run is not
            // indistinguishable from a plain hybrid run.
            effectiveMode = SearchService.isDeep(mode) ? SearchService.MODE_DEEP : result.mode();
            long latencyMs = (System.nanoTime() - start) / 1_000_000;

            positives++;
            if (result.answerable()) {
                positivesAnswerable++;
            }
            int rank = HitMatcher.firstMatchingRank(
                    result.hits(), resolution.docIds(), question.headingContains());
            int strictRank = HitMatcher.firstMatchingRankStrict(
                    result.hits(), resolution.docIds(), question.headingContains());
            if (rank > 0) {
                positivesWithHit++;
                positiveSamples.add(new AnswerabilitySample(question.id(), true,
                        explanation.v1(), explanation.v2(), explanation.mixed(),
                        explanation.strict(), explanation.features()));
                if (result.answerable()) {
                    positiveHitsAnswerable++;
                } else {
                    falseNegatives.add(question.id() + " (" + result.answerabilityReason()
                            + ", " + String.format(java.util.Locale.ROOT, "%.2f",
                                    result.confidence()) + ")");
                }
            }
            SearchHit matched = rank > 0 ? result.hits().get(rank - 1) : null;
            String top1Title = result.hits().isEmpty() ? null : result.hits().get(0).title();

            boolean termHitAnywhere = false;
            boolean docTermHit = false;
            boolean sectionTermHit = false;
            if (!question.mustContainTerms().isEmpty()) {
                for (SearchHit hit : result.hits()) {
                    String text = chunkText(hit);
                    if (!HitMatcher.containsAllTerms(text, question.mustContainTerms())) {
                        continue;
                    }
                    termHitAnywhere = true;
                    if (resolution.docIds().contains(hit.docId())) {
                        docTermHit = true;
                        if (HitMatcher.matchesSection(
                                hit, resolution.docIds(), question.headingContains())) {
                            sectionTermHit = true;
                        }
                    }
                }
            }

            boolean tableSectionHit = tableGold.sectionIds().stream()
                    .anyMatch(id -> result.hits().stream()
                            .anyMatch(hit -> hit.chunkId() == id && "table".equals(hit.chunkKind())));
            boolean tableDocTermHit = tableGold.docTermIds().stream()
                    .anyMatch(id -> result.hits().stream()
                            .anyMatch(hit -> hit.chunkId() == id && "table".equals(hit.chunkKind())));
            boolean tableSectionTermHit = tableGold.sectionTermIds().stream()
                    .anyMatch(id -> result.hits().stream()
                            .anyMatch(hit -> hit.chunkId() == id && "table".equals(hit.chunkKind())));
            boolean tableSectionTermStrictHit = tableGold.sectionTermStrictIds().stream()
                    .anyMatch(id -> result.hits().stream()
                            .anyMatch(hit -> hit.chunkId() == id && "table".equals(hit.chunkKind())));
            if (tableGold.target()) {
                tableTargetTotal++;
                tableTargetIds.addAll(tableGold.tableIds());
                tableTargetAnchors.add(anchor(question));
                if (tableSectionHit) {
                    tableSectionCount++;
                }
                if (tableDocTermHit) {
                    tableDocTermCount++;
                }
                if (tableSectionTermHit) {
                    tableSectionTermCount++;
                }
                if (tableSectionTermStrictHit) {
                    tableSectionTermStrictCount++;
                }
            } else {
                tableExcludedAnchors.add(anchor(question));
            }
            if (docTermHit) {
                docTermCount++;
            }
            if (rank > 0) {
                sectionCount++;
            }
            if (explanation.stages().tableBranchActive()) {
                tableBranchActiveQuestions++;
            }
            if (explanation.stages().tableIntentPrefilter()) {
                tableIntentPrefilterCount++;
                if (intentProbes) {
                    tableIntentFalsePositiveCount++;
                }
            }
            if (explanation.stages().tableIntentFinal()) {
                tableIntentFinalCount++;
            }
            tableIntentRarityEvaluated |= explanation.stages().tableIntentRarityEvaluated();
            if (properties.getEval().isDiagnostics()) {
                Map<String, Object> stage = new LinkedHashMap<>();
                stage.put("id", question.id());
                stage.put("goldTableChunkIds", tableGold.tableIds());
                stage.put("bm25Ranks", explanation.stages().bm25Ranks());
                stage.put("vectorRanks", explanation.stages().vectorRanks());
                stage.put("tableRanks", explanation.stages().tableRanks());
                stage.put("fusedScores", explanation.stages().fusedScores());
                stage.put("preMmrScores", explanation.stages().preMmrScores());
                stage.put("mmrOrder", explanation.stages().mmrOrder());
                stage.put("tableBranchActive", explanation.stages().tableBranchActive());
                stage.put("tableIntentPrefilter", explanation.stages().tableIntentPrefilter());
                stage.put("tableIntentFinal", explanation.stages().tableIntentFinal());
                stage.put("tableIntentRarityEvaluated",
                        explanation.stages().tableIntentRarityEvaluated());
                stage.put("bestTableCoverage", explanation.stages().tableCoverage());
                tableDiagnostics.add(stage);
            }

            if (properties.getEval().isDiagnostics()) {
                diagnostics.add(new QuestionDiagnostic(
                        question.id(),
                        question.question(),
                        question.category().slug(),
                        question.expectedDescription(),
                        rank,
                        termHitAnywhere,
                        docTermHit,
                        sectionTermHit,
                        result.hits().stream()
                                .map(hit -> new HitLine(hit.docId(), hit.title(), hit.headingPath(),
                                        hit.chunkKind(), hit.score()))
                                .toList()));
            }

            Boolean citationOk = null;
            if (matched != null) {
                citationChecked++;
                citationOk = documentService.get(matched.docId(), null, 200).isPresent();
                if (citationOk) {
                    citationResolvable++;
                }
            }

            boolean termsCheckedHere = !question.mustContainTerms().isEmpty();
            boolean termsFound = false;
            if (termsCheckedHere && matched != null) {
                termChecked++;
                String text = chunkText(matched);
                termsFound = HitMatcher.containsAllTerms(text, question.mustContainTerms());
                if (termsFound) {
                    termMatched++;
                }
            }

            validRanks.add(rank);
            strictRanks.add(strictRank);
            latencies.add(latencyMs);
            results.add(new EvalReport.QuestionResult(
                    question.id(),
                    question.question(),
                    question.category().slug(),
                    question.expectedDescription(),
                    rank > 0 ? EvalReport.Status.HIT : EvalReport.Status.MISS,
                    null,
                    rank,
                    strictRank,
                    matched == null ? null : matched.docId(),
                    matched == null ? null : matched.title(),
                    matched == null ? null : matched.headingPath(),
                    top1Title,
                    latencyMs,
                    citationOk,
                    termsCheckedHere,
                    termsFound,
                    reportedEffective,
                    reportedStrategy,
                    reportedReason));
            progress.onQuestion(results.size(), questions.size());
        }

        int invalidCount = results.size() - validRanks.size();
        lastDiagnostics = List.copyOf(diagnostics);
        lastTableDiagnostics = List.copyOf(tableDiagnostics);
        lastCapture = List.copyOf(capture);
        lastAnswerability = new AnswerabilityCounts(positives, positivesAnswerable,
                positivesWithHit, positiveHitsAnswerable);
        lastFalseNegatives = java.util.List.copyOf(falseNegatives);
        lastPositiveSamples = java.util.List.copyOf(positiveSamples);
        String corpusFingerprint = snapshot.corpusFingerprint();
        String contentSha = snapshot.contentSha();
        EvalReport.TableMetrics table = new EvalReport.TableMetrics(
                tableSectionCount,
                tableTargetTotal == 0 ? 0.0 : (double) tableSectionCount / tableTargetTotal,
                tableDocTermCount,
                tableTargetTotal == 0 ? 0.0 : (double) tableDocTermCount / tableTargetTotal,
                tableSectionTermCount,
                tableTargetTotal == 0 ? 0.0 : (double) tableSectionTermCount / tableTargetTotal,
                tableSectionTermStrictCount,
                tableTargetTotal,
                tableTargetIds,
                tableTargetAnchors,
                tableExcludedAnchors,
                docTermCount,
                validRanks.isEmpty() ? 0.0 : (double) docTermCount / validRanks.size(),
                sectionCount,
                validRanks.isEmpty() ? 0.0 : (double) sectionCount / validRanks.size(),
                corpusFingerprint,
                contentSha,
                sha256(evalFile),
                properties.getSearch().isTableBranchEnabled(),
                properties.getSearch().getTableBoost(),
                properties.getSearch().getTableBranchWeight(),
                properties.getSearch().getTableBranchWeightUnscoped(),
                properties.getSearch().getTableBranchTopK(),
                properties.getSearch().getTableIntentMaxDocFreqRatio(),
                tableBranchActiveQuestions,
                tableIntentPrefilterCount,
                tableIntentFinalCount,
                tableIntentRarityEvaluated,
                intentProbes ? tableIntentFalsePositiveCount : null,
                intentProbes && !validRanks.isEmpty()
                        ? 1.0 - (double) tableIntentFalsePositiveCount / validRanks.size()
                        : null,
                intentProbes);
        EvalReport.ScopeMetrics scope = new EvalReport.ScopeMetrics(
                scopeLabelledQuestions,
                scopeFalsePositives,
                RetrievalMetrics.ratio(scopeFalsePositives, scopeLabelledQuestions),
                scopeLabelledQuestions,
                scopeGoldNullQuestions,
                scopeGoldNullWithEffectiveProduct,
                scopeExplicitScopedQuestions);
        return new EvalReport(
                Instant.now().toString(),
                evalFile.toString(),
                topK,
                effectiveMode,
                ignoreProduct,
                questions.size(),
                validRanks.size(),
                invalidCount,
                RetrievalMetrics.recall(validRanks),
                RetrievalMetrics.mrr(validRanks),
                RetrievalMetrics.recall(strictRanks),
                RetrievalMetrics.mrr(strictRanks),
                RetrievalMetrics.percentile(latencies, 50),
                RetrievalMetrics.percentile(latencies, 95),
                warmupMs,
                citationChecked,
                citationResolvable,
                termChecked,
                termMatched,
                categoryMetrics(results),
                List.copyOf(results),
                table,
                fingerprint,
                RetrievalMetrics.recallAt(validRanks, 1),
                RetrievalMetrics.recallAt(validRanks, 5),
                RetrievalMetrics.recallAt(strictRanks, 1),
                RetrievalMetrics.recallAt(strictRanks, 5),
                scope,
                runConfig);
    }

    /**
     * Corpus and build identity, read once per run. The counts are the ones the
     * existing repositories already maintain; no new aggregate query is needed
     * beyond the section count and the single-row {@code index_state} read.
     */
    public String currentCorpusFingerprint() {
        return snapshot().fingerprint().toString();
    }

    private record CorpusSnapshot(EvalReport.CorpusFingerprint fingerprint,
            String corpusFingerprint, String contentSha) {
    }

    private CorpusSnapshot snapshot() {
        IndexState state = indexState == null ? null : indexState.load();
        if (state == null) {
            state = IndexState.empty();
        }
        KbProperties.Rerank rerank = properties.getRerank();
        boolean rerankEnabled = rerank != null && rerank.isEnabled();
        String documentsFingerprint = documents.corpusFingerprint();
        String contentSha = null;
        if (documentsFingerprint != null) {
            int separator = documentsFingerprint.lastIndexOf(':');
            contentSha = separator < 0
                    ? documentsFingerprint
                    : documentsFingerprint.substring(separator + 1);
        }
        long activeChunks = chunks.countActive();
        String corpusFingerprint = documentsFingerprint == null
                ? null
                : activeChunks + ":" + documentsFingerprint;
        EvalReport.CorpusFingerprint fingerprint = new EvalReport.CorpusFingerprint(
                documents.count(),
                activeChunks,
                sections == null ? 0L : sections.count(),
                state.chunkCount(),
                state.derbyRev(),
                state.luceneGen(),
                state.updatedAt() == null ? null : state.updatedAt().toString(),
                DatabaseBootstrap.CURRENT_SCHEMA_VERSION,
                appVersion(),
                commit(),
                properties.getEmbedding() == null ? null : properties.getEmbedding().getModel(),
                rerankEnabled ? rerank.getModel() : null,
                rerankEnabled ? rerank.getProducts() : List.of(),
                contentSha);
        return new CorpusSnapshot(fingerprint, corpusFingerprint, contentSha);
    }

    EvalReport.CorpusFingerprint fingerprint() {
        return snapshot().fingerprint();
    }

    private EvalReport.RunConfig runConfig(EvalRunConfig config, int questionsBefore,
            List<EvalQuestion> questions, int topK, String mode, boolean ignoreProduct) {
        String split = config.split() == null || config.split().isBlank()
                ? EvalSplit.OFF
                : config.split().strip().toLowerCase(Locale.ROOT);
        String productFilter = config.product() == null || config.product().isBlank()
                ? null
                : ProductScope.normalize(config.product());
        String ids = questions.stream().map(EvalQuestion::id).sorted()
                .collect(java.util.stream.Collectors.joining("\n"));
        Map<String, Object> flags = configFlags(topK, mode, ignoreProduct);
        String canonical = flags.entrySet().stream()
                .map(entry -> entry.getKey() + "=" + entry.getValue())
                .collect(java.util.stream.Collectors.joining("\n"));
        return new EvalReport.RunConfig(split, config.splitSeed(), productFilter,
                questionsBefore, questions.size(), sha256Text(ids), sha256Text(canonical), flags);
    }

    private Map<String, Object> configFlags(int topK, String mode, boolean ignoreProduct) {
        KbProperties.Search search = properties.getSearch();
        KbProperties.Rerank rerank = properties.getRerank();
        KbProperties.Search.PassageRerank passage = search.getPassageRerank();
        Map<String, Object> flags = new TreeMap<>();
        flags.put("mode", mode);
        flags.put("topK", topK);
        flags.put("ignoreProduct", ignoreProduct);
        flags.put("answerabilityRule", search.effectiveAnswerabilityRule());
        flags.put("autoScope", search.isAutoScope());
        flags.put("productEvidenceEnabled", search.isProductEvidenceEnabled());
        flags.put("productEvidenceMinScore", search.getProductEvidenceMinScore());
        flags.put("productEvidenceClearMargin", search.getProductEvidenceClearMargin());
        flags.put("productEvidenceAmbiguousMargin", search.getProductEvidenceAmbiguousMargin());
        flags.put("productEvidenceMinCoverage", search.getProductEvidenceMinCoverage());
        flags.put("evidenceSoftBoostWeight", search.getEvidenceSoftBoostWeight());
        flags.put("evidenceSoftBoostTopN", search.getEvidenceSoftBoostTopN());
        flags.put("evidenceProductDiversityEnabled", search.isEvidenceProductDiversityEnabled());
        flags.put("headingTokenBoost", search.getHeadingTokenBoost());
        flags.put("postgresHeadingTokenRerankEnabled",
                search.isPostgresHeadingTokenRerankEnabled());
        flags.put("unscopedHeadingTokenRerankEnabled",
                search.isUnscopedHeadingTokenRerankEnabled());
        flags.put("unscopedCanonicalRulesEnabled", search.isUnscopedCanonicalRulesEnabled());
        flags.put("cicsIdentifierHeadingRerankEnabled",
                search.isCicsIdentifierHeadingRerankEnabled());
        flags.put("multiQueryEnabled", search.isMultiQueryEnabled());
        flags.put("multiQueryMaxVariants", search.getMultiQueryMaxVariants());
        flags.put("multiProductScopeEnabled", search.isMultiProductScopeEnabled());
        flags.put("autoCorrect", search.isAutoCorrect());
        flags.put("glossaryEnabled", search.isGlossaryEnabled());
        flags.put("glossaryMaxTerms", search.getGlossaryMaxTerms());
        flags.put("tableBranchEnabled", search.isTableBranchEnabled());
        flags.put("tableBoost", search.getTableBoost());
        flags.put("tableBranchWeight", search.getTableBranchWeight());
        if (rerank != null) {
            flags.put("rerankEnabled", rerank.isEnabled());
            flags.put("rerankModel", rerank.getModel());
            flags.put("rerankTopN", rerank.getTopN());
            flags.put("rerankProducts", List.copyOf(rerank.getProducts()));
        }
        if (passage != null) {
            flags.put("passageRerankEnabled", passage.isEnabled());
            flags.put("passageRerankTriggerMode", passage.getTriggerMode());
        }
        return flags;
    }

    /**
     * Version from the single build source, see {@link BuildInfo#version()};
     * null when the eval runs outside a packaged build.
     */
    static String appVersion() {
        return BuildInfo.version();
    }

    /**
     * Abbreviated commit from an optional {@code git.properties} on the
     * classpath. Null when the build did not add one; never fails the eval.
     */
    static String commit() {
        return classpathProperty("/git.properties",
                "git.commit.id.abbrev", "git.commit.id");
    }

    private static String classpathProperty(String resource, String... keys) {
        try (InputStream in = EvalRunner.class.getResourceAsStream(resource)) {
            if (in == null) {
                return null;
            }
            Properties properties = new Properties();
            properties.load(in);
            for (String key : keys) {
                String value = properties.getProperty(key);
                if (value != null && !value.isBlank()) {
                    return value;
                }
            }
            return null;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Runs the negative probe set through the same search path the MCP uses and
     * reports how many probes the answerability gate wrongly accepts. Gold-set
     * true positives are taken from the last {@link #run} call, so the two
     * numbers always describe the same configuration.
     */
    public java.util.List<String> lastFalseNegatives() {
        return lastFalseNegatives;
    }

    /** Labelled positive rows (hit@10 subset) from the most recent gold run. */
    public java.util.List<AnswerabilitySample> lastPositiveSamples() {
        return lastPositiveSamples;
    }

    /** Positive/answerability counts of the last gold run, for the optimizer. */
    public AnswerabilityCounts lastAnswerability() {
        return lastAnswerability;
    }

    /**
     * Positive counts judged by the strict gate of the most recent gold run.
     * Uses only {@code positive()} rows, so {@code truePositiveRate()} is the
     * strict true-positive rate. {@code fallback} is already applied by
     * {@link AnswerabilitySample#strictAnswerable()}.
     */
    public AnswerabilityCounts lastStrictAnswerability() {
        int rows = 0;
        int strictAnswerable = 0;
        for (AnswerabilitySample sample : lastPositiveSamples) {
            if (!sample.positive()) {
                continue;
            }
            rows++;
            if (sample.strictAnswerable()) {
                strictAnswerable++;
            }
        }
        return new AnswerabilityCounts(rows, strictAnswerable, rows, strictAnswerable);
    }

    /** Labelled negative rows from the most recent {@link #runNegatives} call. */
    public java.util.List<AnswerabilitySample> lastNegativeSamples() {
        return lastNegativeSamples;
    }

    /** Non-writing negative probe evaluation for the optimizer. */
    public NegativeCounts evaluateNegatives(Path probeFile, EffectiveProductProfile override,
            String product) {
        AnswerabilityProbeSet probeSet = probeLoader.load(probeFile);
        RequestContract contract = lastContract;
        int total = 0;
        int rejected = 0;
        int strictRejected = 0;
        List<String> falsePositives = new ArrayList<>();
        for (AnswerabilityProbe probe : probeSet.probes()) {
            if (product != null && !product.isBlank()
                    && (probe.product() == null
                            || !ProductScope.appliesToScope(probe.product(), product))) {
                continue;
            }
            total++;
            SearchService.SearchExplanation explanation = searchService.explain(
                    requestFor(probe.question(), probe.product(), contract),
                    override, false, false);
            SearchResult result = explanation.result();
            if (result.answerable()) {
                falsePositives.add(probe.id());
            } else {
                rejected++;
            }
            // Same strict -> mixed -> v1 fallback as AnswerabilitySample.strictAnswerable().
            io.github.dkruempe.kb.search.Answerability.Verdict strict =
                    explanation.strict() != null
                            ? explanation.strict()
                            : explanation.mixed() != null ? explanation.mixed()
                                    : explanation.v1();
            if (!strict.answerable()) {
                strictRejected++;
            }
        }
        return new NegativeCounts(total, rejected, strictRejected,
                List.copyOf(falsePositives));
    }

    /** Negative counts without calibration or file output. */
    public record NegativeCounts(int total, int rejected, int strictRejected,
            List<String> falsePositives) {
        public double falsePositiveRate() {
            return total == 0 ? 0.0 : (double) falsePositives.size() / total;
        }

        /** False-positive rate of the strict gate, using the configured gate as fallback. */
        public double strictFalsePositiveRate() {
            return total == 0 ? 0.0 : (double) (total - strictRejected) / total;
        }
    }

    private static SearchRequest requestFor(String query, String product,
            RequestContract contract) {
        // A negative probe's declared product is its test context, not a gold
        // label to be stripped by ignoreProduct: wrong-product probes are only
        // negative under that scope. Gold questions still honor ignoreProduct.
        return new SearchRequest(query, contract.topK(), contract.mode(), product,
                null, null, contract.snippetTokens());
    }

    public NegativeReport runNegatives(Path probeFile) {
        AnswerabilityProbeSet probeSet = probeLoader.load(probeFile);
        RequestContract contract = lastContract;
        int rejected = 0;
        List<String> falsePositives = new ArrayList<>();
        List<AnswerabilitySample> negatives = new ArrayList<>();
        List<ProbeOutcome> outcomes = new ArrayList<>();
        for (AnswerabilityProbe probe : probeSet.probes()) {
            SearchService.SearchExplanation explanation = searchService.explain(
                    requestFor(probe.question(), probe.product(), contract));
            SearchResult result = explanation.result();
            if (result.answerable()) {
                String top = result.hits().isEmpty() ? "-" : result.hits().get(0).title();
                falsePositives.add(probe.id() + " (" + result.confidence() + ", " + top + ")");
            } else {
                rejected++;
            }
            outcomes.add(new ProbeOutcome(probe.id(), probe.kind().slug(), probe.lang(),
                    probe.product(), result.answerable()));
            negatives.add(new AnswerabilitySample(probe.id(), false,
                    explanation.v1(), explanation.v2(), explanation.mixed(),
                    explanation.strict(), explanation.features()));
        }
        lastNegativeSamples = java.util.List.copyOf(negatives);
        List<AnswerabilitySample> samples = new ArrayList<>(lastPositiveSamples);
        samples.addAll(negatives);

        // Fit/VALIDATE on the same rows the two rule columns used. The table is
        // paired by construction; the calibrated column is out-of-fold.
        AnswerabilityCalibrator.Training training = null;
        String calibrationNote = null;
        try {
            training = AnswerabilityCalibrator.train(samples);
        } catch (RuntimeException e) {
            calibrationNote = e.getMessage();
        }
        List<AnswerabilitySample> paired = training == null ? samples : training.samples();
        double threshold = training == null
                ? AnswerabilityCalibrator.costThreshold()
                : training.model().threshold();
        List<AnswerabilityCalibrator.RuleMetrics> rules = AnswerabilityCalibrator.pairedMetrics(
                paired, training == null ? null : training.outOfFoldProbabilities(), threshold);
        String modelNote = AnswerabilityAudit.modelLimitationNote(training);
        lastModelNote = modelNote == null ? "" : modelNote;
        String audit = AnswerabilityAudit.render(probeSet, paired, lastAnswerability, training,
                calibrationNote, threshold, contract,
                lastModelNote);
        try {
            java.nio.file.Files.createDirectories(outputDir());
            java.nio.file.Files.writeString(outputDir().resolve("answerability-audit.md"), audit);
        } catch (IOException e) {
            log.warn("Could not write answerability audit: {}", e.getMessage());
        }
        NegativeReport report = new NegativeReport(probeSet.probes().size(), rejected,
                List.copyOf(falsePositives), lastAnswerability, List.copyOf(rules),
                training == null ? "" : AnswerabilityAudit.cvTable(training), audit,
                threshold, calibrationNote, List.copyOf(outcomes));
        writeAnswerabilityJson(report);
        return report;
    }

    /**
     * Machine-readable companion to {@code answerability-audit.md}. The release
     * gate reads this instead of parsing the markdown table.
     */
    private void writeAnswerabilityJson(NegativeReport report) {
        java.util.Map<String, Object> root = new java.util.LinkedHashMap<>();
        int positivesTotal = report.positives().positives();
        int answerableAll = report.positives().answerable();
        int positivesWithHit = report.positives().withHit();
        int answerableWithHit = report.positives().withHitAnswerable();
        double tprAll = positivesTotal == 0
                ? 0.0
                : (double) answerableAll / positivesTotal;
        double tprGivenHit10 = report.truePositiveRate();
        root.put("generatedAt", java.time.Instant.now().toString());
        root.put("probes", report.total());
        root.put("rejected", report.rejected());
        root.put("falsePositiveRate", report.falsePositiveRate());
        root.put("falsePositives", report.falsePositives());
        root.put("positives", positivesTotal);
        root.put("answerable", answerableAll);
        root.put("positivesWithHit", positivesWithHit);
        root.put("answerableWithHit", answerableWithHit);
        root.put("truePositiveRate", tprGivenHit10);
        root.put("positivesTotal", positivesTotal);
        root.put("answerableAll", answerableAll);
        root.put("tprAll", tprAll);
        root.put("tprGivenHit10", tprGivenHit10);
        root.put("calibratedThreshold", report.calibratedThreshold());
        root.put("rules", report.rules());
        root.put("requestContract", lastContract.toMap());
        root.put("modelNote", lastModelNote);
        int falsePositives = report.total() - report.rejected();
        root.put("falsePositiveRateCI", wilson(falsePositives, report.total()));
        root.put("truePositiveRateCI", wilson(answerableWithHit, positivesWithHit));
        root.put("byKind", stratification(report.outcomes(), ProbeOutcome::kind));
        root.put("byLang", stratification(report.outcomes(), ProbeOutcome::lang));
        root.put("byProduct", stratification(report.outcomes(), ProbeOutcome::product));
        // Deprecated aliases kept for existing consumers: supportAt1 was the
        // all-positive answerable rate, supportAt5 was TPR conditioned on hit@10.
        root.put("supportAt1", tprAll);
        root.put("supportAt5", tprGivenHit10);
        try {
            java.nio.file.Files.createDirectories(outputDir());
            ObjectMapper mapper = JsonMapper.builder().enable(SerializationFeature.INDENT_OUTPUT).build();
            mapper.writeValue(outputDir().resolve("answerability.json").toFile(), root);
        } catch (IOException e) {
            log.warn("Could not write answerability report: {}", e.getMessage());
        }
    }

    /** True-positive counts from the most recent gold run. */
    public record AnswerabilityCounts(int positives, int answerable, int withHit,
            int withHitAnswerable) {

        public double truePositiveRate() {
            return withHit == 0 ? 0.0 : (double) withHitAnswerable / withHit;
        }

        /** All-positive answerable rate (end-to-end TPR including retrieval misses). */
        public double answerableRate() {
            return positives == 0 ? 0.0 : (double) answerable / positives;
        }
    }

    /**
     * Wilson 95 % interval for a binomial rate. A small probe set must not be
     * reported as a point estimate: the interval makes the uncertainty visible.
     */
    private static Map<String, Object> wilson(int successes, int n) {
        Map<String, Object> interval = new java.util.LinkedHashMap<>();
        interval.put("successes", successes);
        interval.put("n", n);
        if (n <= 0) {
            interval.put("rate", 0.0);
            interval.put("lower", 0.0);
            interval.put("upper", 1.0);
            return interval;
        }
        double p = successes / (double) n;
        double z = 1.96;
        double denominator = 1.0 + z * z / n;
        double center = (p + z * z / (2.0 * n)) / denominator;
        double margin = z * Math.sqrt(p * (1.0 - p) / n + z * z / (4.0 * n * n))
                / denominator;
        interval.put("rate", round4(p));
        interval.put("lower", round4(Math.max(0.0, center - margin)));
        interval.put("upper", round4(Math.min(1.0, center + margin)));
        return interval;
    }

    private static Map<String, Object> stratification(List<ProbeOutcome> outcomes,
            java.util.function.Function<ProbeOutcome, String> key) {
        Map<String, int[]> counts = new java.util.TreeMap<>();
        for (ProbeOutcome outcome : outcomes) {
            String value = key.apply(outcome);
            String bucket = value == null || value.isBlank() ? "unscoped" : value;
            int[] row = counts.computeIfAbsent(bucket, ignored -> new int[2]);
            row[0]++;
            if (outcome.answerable()) {
                row[1]++;
            }
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        counts.forEach((bucket, row) -> {
            Map<String, Object> entry = new java.util.LinkedHashMap<>();
            entry.put("probes", row[0]);
            entry.put("falsePositives", row[1]);
            entry.put("fpr", round4(row[1] / (double) row[0]));
            entry.put("ci", wilson(row[1], row[0]));
            result.put(bucket, entry);
        });
        return result;
    }

    private static double round4(double value) {
        return Math.round(value * 10_000.0) / 10_000.0;
    }

    /**
     * @param total          probes evaluated
     * @param rejected       probes the configured gate correctly called unanswerable
     * @param falsePositives human-readable id, confidence and top title
     * @param rules          paired tp/fp/fn/tn and rates for v1, v2 and calibrated
     * @param cvTable        five-fold table for the calibrated gate, or empty
     * @param auditMarkdown  full audit section, also written next to the eval report
     */
    public record NegativeReport(int total, int rejected, List<String> falsePositives,
            AnswerabilityCounts positives, List<AnswerabilityCalibrator.RuleMetrics> rules,
            String cvTable, String auditMarkdown, double calibratedThreshold,
            String calibrationNote, List<ProbeOutcome> outcomes) {

        /** Compatibility shape for callers that only consume the configured gate. */
        public NegativeReport(int total, int rejected, List<String> falsePositives,
                AnswerabilityCounts positives) {
            this(total, rejected, falsePositives, positives, List.of(), "", "", 0.0, null,
                    List.of());
        }

        /** Compatibility shape before per-probe outcomes were exported. */
        public NegativeReport(int total, int rejected, List<String> falsePositives,
                AnswerabilityCounts positives, List<AnswerabilityCalibrator.RuleMetrics> rules,
                String cvTable, String auditMarkdown, double calibratedThreshold,
                String calibrationNote) {
            this(total, rejected, falsePositives, positives, rules, cvTable, auditMarkdown,
                    calibratedThreshold, calibrationNote, List.of());
        }

        public NegativeReport {
            falsePositives = falsePositives == null ? List.of() : List.copyOf(falsePositives);
            rules = rules == null ? List.of() : List.copyOf(rules);
            outcomes = outcomes == null ? List.of() : List.copyOf(outcomes);
        }

        public double falsePositiveRate() {
            return total == 0 ? 0.0 : (double) (total - rejected) / total;
        }

        public double truePositiveRate() {
            return positives.withHit() == 0
                    ? 0.0
                    : (double) positives.withHitAnswerable() / positives.withHit();
        }
    }

    /**
     * One negative probe's verdict, enough to stratify FPR by kind, language and
     * product without re-reading the probe file. {@code answerable=true} is a
     * false positive (the gate should have refused).
     */
    public record ProbeOutcome(String id, String kind, String lang, String product,
            boolean answerable) {
    }

    private String renderDiagnostics() {
        StringBuilder out = new StringBuilder("# KB retrieval diagnostics\n\n");
        for (QuestionDiagnostic diagnostic : lastDiagnostics) {
            out.append("## ").append(diagnostic.id())
                    .append(" (").append(diagnostic.category()).append(")\n\n");
            out.append("- Question: ").append(diagnostic.question()).append('\n');
            out.append("- Expected: ").append(diagnostic.expected()).append('\n');
            out.append("- Rank: ").append(diagnostic.rank() > 0 ? diagnostic.rank() : "MISS")
                    .append('\n');
            out.append("- Term hit anywhere in top-k: ").append(diagnostic.termHit())
                    .append('\n');
            out.append("- Doc term hit in top-k: ").append(diagnostic.docTermHit())
                    .append('\n');
            out.append("- Section term hit in top-k: ").append(diagnostic.sectionTermHit())
                    .append("\n\n");
            out.append("| # | doc | title | heading | kind | score |\n"
                    + "|---|---|---|---|---|---|\n");
            int position = 1;
            for (HitLine hit : diagnostic.hits()) {
                out.append("| ").append(position++)
                        .append(" | ").append(hit.docId())
                        .append(" | ").append(escape(hit.title()))
                        .append(" | ").append(escape(hit.heading()))
                        .append(" | ").append(escape(hit.chunkKind()))
                        .append(" | ").append(String.format(java.util.Locale.ROOT, "%.4f", hit.score()))
                        .append(" |\n");
            }
            out.append('\n');
        }
        return out.toString();
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("|", "\\|").replace("\n", " ");
    }

    private record QuestionDiagnostic(String id, String question, String category, String expected,
            int rank, boolean termHit, boolean docTermHit, boolean sectionTermHit,
            List<HitLine> hits) {
    }

    private record HitLine(long docId, String title, String heading, String chunkKind,
            double score) {
    }

    private Path outputDir() {
        String configured = properties.getEval().getOutputDir();
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        return Path.of(properties.getHome(), "eval").toAbsolutePath().normalize();
    }

    /**
     * Expected document ids for a gold question, empty when it cannot be
     * resolved. Used by offline harnesses that need the same gold resolution as
     * {@link #run} without re-implementing it.
     */
    Set<Long> resolveDocIds(EvalQuestion question) {
        EvalTargetResolver.Resolution resolution = resolve(question);
        return resolution.valid() ? resolution.docIds() : Set.of();
    }

    private static EvalReport.QuestionResult invalid(EvalQuestion question, String reason) {
        return new EvalReport.QuestionResult(
                question.id(),
                question.question(),
                question.category().slug(),
                question.expectedDescription(),
                EvalReport.Status.INVALID,
                reason,
                0,
                0,
                null,
                null,
                null,
                null,
                0,
                null,
                !question.mustContainTerms().isEmpty(),
                false);
    }

    private record TableGold(Set<Long> tableIds, Set<Long> sectionIds, Set<Long> docTermIds,
            Set<Long> sectionTermIds, Set<Long> sectionTermStrictIds) {

        static TableGold none() {
            return new TableGold(Set.of(), Set.of(), Set.of(), Set.of(), Set.of());
        }

        boolean target() {
            return !tableIds.isEmpty();
        }
    }

    private TableGold tableGold(EvalQuestion question, EvalTargetResolver.Resolution resolution) {
        if (!resolution.valid()) {
            return TableGold.none();
        }
        Set<Long> tableIds = new java.util.LinkedHashSet<>();
        Set<Long> sectionIds = new java.util.LinkedHashSet<>();
        Set<Long> docTermIds = new java.util.LinkedHashSet<>();
        Set<Long> sectionTermIds = new java.util.LinkedHashSet<>();
        Set<Long> sectionTermStrictIds = new java.util.LinkedHashSet<>();
        String expected = question.headingContains();
        for (long docId : resolution.docIds()) {
            Map<Long, String> headingBySection = new HashMap<>();
            for (SectionRecord section : sections.findByDocId(docId)) {
                headingBySection.put(section.id(), section.headingPath());
            }
            for (ChunkRecord chunk : chunks.findByDocId(docId)) {
                if (chunk.kind() != ChunkKind.TABLE) {
                    continue;
                }
                tableIds.add(chunk.id());
                String heading = chunk.sectionId() == null
                        ? null
                        : headingBySection.get(chunk.sectionId());
                boolean sectionMatch = HitMatcher.matchesTableSection(
                        chunk.docId(), heading, resolution.docIds(), expected);
                boolean termMatch = !question.mustContainTerms().isEmpty()
                        && HitMatcher.containsAllTerms(chunk.text(), question.mustContainTerms());
                if (termMatch) {
                    docTermIds.add(chunk.id());
                }
                if (sectionMatch) {
                    sectionIds.add(chunk.id());
                    if (termMatch) {
                        sectionTermIds.add(chunk.id());
                        String normalizedActual = heading == null ? null : heading
                                .toLowerCase(java.util.Locale.ROOT).strip();
                        String normalizedExpected = expected == null ? null : expected
                                .toLowerCase(java.util.Locale.ROOT).strip();
                        if (normalizedActual != null && normalizedExpected != null
                                && normalizedActual.contains(normalizedExpected)) {
                            sectionTermStrictIds.add(chunk.id());
                        }
                    }
                }
            }
        }
        return new TableGold(tableIds, sectionIds, docTermIds, sectionTermIds,
                sectionTermStrictIds);
    }

    private String chunkText(SearchHit hit) {
        if (hit == null) {
            return null;
        }
        return chunks.findById(hit.chunkId())
                .map(ChunkRecord::text)
                .filter(text -> text != null)
                .orElse(hit.snippet());
    }

    private static String sha256(Path file) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(Files.readAllBytes(file));
            return HexFormat.of().formatHex(bytes);
        } catch (IOException | NoSuchAlgorithmException e) {
            return null;
        }
    }

    private static String sha256Text(String value) {
        try {
            byte[] bytes = MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(bytes);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    private static EvalReport.TargetAnchor anchor(EvalQuestion question) {
        return new EvalReport.TargetAnchor(question.externalId(), question.headingContains(),
                question.mustContainTerms());
    }

    private EvalTargetResolver.Resolution resolve(EvalQuestion question) {
        return targetResolver.resolve(question, false);
    }

    private static List<EvalReport.CategoryMetrics> categoryMetrics(
            List<EvalReport.QuestionResult> results) {
        Map<String, List<Integer>> ranksByCategory = new LinkedHashMap<>();
        for (EvalQuestion.Category category : EvalQuestion.Category.values()) {
            ranksByCategory.put(category.slug(), new ArrayList<>());
        }
        for (EvalReport.QuestionResult result : results) {
            if (result.status() != EvalReport.Status.INVALID) {
                ranksByCategory.computeIfAbsent(result.category(), key -> new ArrayList<>())
                        .add(result.rank());
            }
        }
        List<EvalReport.CategoryMetrics> metrics = new ArrayList<>();
        for (Map.Entry<String, List<Integer>> entry : ranksByCategory.entrySet()) {
            if (entry.getValue().isEmpty()) {
                continue;
            }
            metrics.add(new EvalReport.CategoryMetrics(
                    entry.getKey(),
                    entry.getValue().size(),
                    RetrievalMetrics.recall(entry.getValue()),
                    RetrievalMetrics.mrr(entry.getValue())));
        }
        return List.copyOf(metrics);
    }

    private static String resolutionKey(EvalQuestion question) {
        return question.source() + '\u0000'
                + (question.externalId() == null ? "" : question.externalId()) + '\u0000'
                + (question.titleRegex() == null ? "" : question.titleRegex());
    }
}
