package io.github.dkruempe.kb.search;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.domain.SearchTimings;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.index.IdentifierExtractor;
import io.github.dkruempe.kb.index.SearchIndex;
import io.github.dkruempe.kb.index.SearchIndex.TermStats;
import io.github.dkruempe.kb.index.SearchOutcome;
import io.github.dkruempe.kb.index.TermVocabulary;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.rerank.CrossEncoderReranker;
import io.github.dkruempe.kb.rerank.PassageReranker;
import io.github.dkruempe.kb.store.QueryLogEntry;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    /**
     * Corpus statistics for every token of the query variants, or
     * {@link TermStats#UNAVAILABLE} when no gate needs them, the index cannot
     * answer, or the call fails. A statistics failure must never fail the
     * search.
     */
    /**
     * Fixed feature window, independent of the page. Ten matches the window the
     * model was fitted on (eval top_k=10), so the kendallTau sample keeps its
     * distribution; a five-hit window silently resampled that feature.
     */
    private static List<SearchHit> featureWindow(List<SearchHit> ranked) {
        return ranked.subList(0, Math.min(10, ranked.size()));
    }

    /** Title, heading and snippet of the reachable head, for exact-entity checks. */
    private static String entityWindow(List<SearchHit> ranked) {
        StringBuilder text = new StringBuilder();
        for (SearchHit hit : featureWindow(ranked)) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(hitText(hit));
        }
        return text.toString();
    }

    /**
     * Corpus statistics for every token of the query variants, or
     * {@link TermStats#UNAVAILABLE} when v2 is off, the index cannot answer, or
     * the call fails. A statistics failure must never fail the search.
     */
    private TermStats termStats(boolean required, String... queries) {
        if (!required) {
            return TermStats.UNAVAILABLE;
        }
        Set<String> tokens = new LinkedHashSet<>();
        for (String query : queries) {
            tokens.addAll(Answerability.contentTokens(query));
        }
        if (tokens.isEmpty()) {
            return TermStats.UNAVAILABLE;
        }
        try {
            TermStats stats = index.termStats(tokens);
            return stats == null ? TermStats.UNAVAILABLE : stats;
        } catch (IOException e) {
            log.debug("Term statistics unavailable, keeping answerability v1: {}", e.getMessage());
            return TermStats.UNAVAILABLE;
        }
    }

    /** Caller-facing mode that picks keyword for identifiers and hybrid otherwise. */
    public static final String MODE_AUTO = "auto";

    /**
     * Caller-facing opt-in for the passage cascade. Retrieval is hybrid; the
     * cascade runs for this request even when the product-wide flag is off.
     */
    public static final String MODE_DEEP = "deep";

    private final SearchIndex index;
    private final EmbeddingService embeddings;
    private final QueryExpander expander;
    private final CrossEncoderReranker reranker;
    private final PassageReranker passageReranker;
    private final QueryLogRepository queryLog;
    private final KbMetrics metrics;
    private final KbProperties properties;
    private final SearchResultCache resultCache;
    /**
     * Concurrent identical searches with the same cache key share one
     * computation. Without this, an agent fan-out pays embedding, retrieval and
     * rerank once per caller before the result cache is populated.
     */
    private final Map<SearchResultCache.Key, CompletableFuture<Retrieval>> inFlight =
            new ConcurrentHashMap<>();
    /** Diagnostic counter: how many callers waited on a coalesced leader. */
    private final java.util.concurrent.atomic.LongAdder coalescedSearches =
            new java.util.concurrent.atomic.LongAdder();
    private final Answerability answerability = new Answerability();
    private volatile Optional<AnswerabilityModel> calibratedModel = AnswerabilityModel.defaultModel();
    /** Test hook: deterministic result timestamps without sleeping. */
    private volatile Clock clock = Clock.systemUTC();

    public SearchService(SearchIndex index, EmbeddingService embeddings, QueryExpander expander,
            CrossEncoderReranker reranker, PassageReranker passageReranker,
            QueryLogRepository queryLog, KbMetrics metrics, KbProperties properties) {
        this.index = index;
        this.embeddings = embeddings;
        this.expander = expander;
        this.reranker = reranker;
        this.passageReranker = passageReranker;
        this.queryLog = queryLog;
        this.metrics = metrics;
        this.properties = properties;
        this.resultCache = new SearchResultCache(properties.getSearch().getResultCacheSize());
    }

    /** Test hook: replace the classpath model without touching search wiring. */
    void useCalibratedModel(AnswerabilityModel model) {
        this.calibratedModel = Optional.ofNullable(model);
    }

    /** Test hook: deterministic result timestamps without sleeping. */
    void useClock(Clock clock) {
        this.clock = clock;
    }

    /** Test/diagnostic hook: callers that waited on a coalesced leader. */
    long coalescedSearches() {
        return coalescedSearches.sum();
    }

    public SearchResult search(SearchRequest original) {
        return execute(original, false).result();
    }

    /**
     * Same search path as {@link #search}, additionally returning every gate's
     * verdict and the calibrated feature row. Evaluation and calibration use
     * this so positives and negatives are measured by identical code.
     */
    public SearchExplanation explain(SearchRequest original) {
        Execution execution = execute(original, true);
        return new SearchExplanation(execution.result(), execution.v1(), execution.v2(),
                execution.mixed(), execution.strict(), execution.features(),
                execution.calibratedProbability(), execution.method(), execution.stages());
    }

    private Execution execute(SearchRequest original, boolean explain) {
        // auto is a caller-facing convenience, not an index mode: an exact
        // identifier wants BM25 (the identifier field is what makes it exact),
        // a natural-language question wants the hybrid branch. Resolving here
        // keeps the requested value in the response and the resolved one in
        // retrieval.
        TimingCollector timings = new TimingCollector();
        long resolveStart = System.nanoTime();
        SearchRequest scoped = resolveAutoScope(original);
        TableIntent.Decision tableIntent = tableIntentDecision(scoped.query());
        SearchRequest request = resolveAutoMode(scoped, tableIntent);
        timings.resolveNanos = System.nanoTime() - resolveStart;
        metrics.searchStage("resolve", request.mode(), original.mode(), timings.resolveNanos);
        long start = System.nanoTime();
        long expandStart = System.nanoTime();
        SearchRequest effective = expandedRequest(request);
        timings.addExpand(System.nanoTime() - expandStart);
        metrics.searchStage("expand", request.mode(), original.mode(), timings.expandNanos);
        boolean german = ZeroHitDiagnosis.looksGerman(request.query());
        boolean deep = isDeep(request.mode());
        Retrieval retrieval = retrieve(request, effective, german, start, deep, timings,
                original.mode(), tableIntent);
        SearchOutcome outcome = retrieval.outcome();
        boolean passageReranked = retrieval.passageReranked();
        if (properties.getSearch().isAutoCorrect()
                && IdentifierExtractor.extractQuery(request.query()).isEmpty()
                && hasUnknownToken(request.query())) {
            Optional<QueryCorrector.Correction> corrected = correct(request.query());
            if (corrected.isPresent()) {
                SearchRequest correctedRequest = resolveAutoScope(new SearchRequest(
                        corrected.get().query(), request.topK(),
                        request.mode(), request.product(), request.lang(), request.licenseTag(),
                        request.maxSnippetTokens(), request.offset(), request.version(),
                        request.expand()));
                SearchRequest correctedEffective = expandedRequest(correctedRequest);
                TableIntent.Decision correctedIntent =
                        tableIntentDecision(correctedRequest.query());
                Retrieval correctedRetrieval = retrieve(correctedRequest, correctedEffective,
                        ZeroHitDiagnosis.looksGerman(correctedRequest.query()), start, deep,
                        timings, correctedRequest.mode(), correctedIntent);
                if (correctionHelps(outcome, correctedRetrieval.outcome(),
                        corrected.get().terms())) {
                    log.info("Auto-corrected query to \"{}\"", corrected.get().query());
                    request = correctedRequest;
                    effective = correctedEffective;
                    german = ZeroHitDiagnosis.looksGerman(request.query());
                    outcome = correctedRetrieval.outcome();
                    passageReranked = correctedRetrieval.passageReranked();
                    timings.attempts++;
                } else {
                    log.info("Rejected auto-correction to \"{}\": top hit did not improve",
                            corrected.get().query());
                }
            }
        }
        String expanded = effective.query();
        // The index returns up to retrievalSize() ranked candidates; paging is a
        // view over the already-reranked order, so it cannot disturb ranking.
        // totalMatches counts reachable hits after the per-document cap, so
        // "truncated" is only true when a non-empty next page exists.
        List<SearchHit> ranked = outcome.hits();
        int from = Math.min(request.offset(), ranked.size());
        int to = Math.min(from + request.topK(), ranked.size());
        List<SearchHit> page = List.copyOf(ranked.subList(from, to));
        int returned = page.size();
        boolean truncated = outcome.totalMatches() > (long) from + returned;
        // The verdict is a property of the query and the reachable evidence, not
        // of the requested page: the gate reads the full-text evidence of the
        // reachable head (ranks 1-5), and the calibrated feature row comes from a
        // fixed ten-hit window of the same order. All gates (v1/v2/mixed/
        // calibrated) are therefore offset- and top_k-independent; only hits and
        // paging come from `page`.
        SearchOutcome.Evidence evidence = outcome.evidence();
        TermStats stats = termStats(explain || needsStatistics(),
                request.query(), effective.query());
        // Product scope for the uppercase technical-keyword exception. The
        // explicit request product wins; otherwise the single product the query
        // names may scope it (auto-scope has usually already applied it). No
        // product and no unambiguous detection means no exception.
        String answerabilityProduct = answerabilityProduct(request);
        String rule = properties.getSearch().effectiveAnswerabilityRule();

        long answerStart = System.nanoTime();
        Answerability.Verdict v1 = Answerability.offsetExhausted();
        Answerability.Verdict v2 = null;
        Answerability.Verdict mixed = null;
        Answerability.Verdict strict = null;
        AnswerabilityFeatures features = null;
        Double calibratedProbability = null;
        String method = Answerability.METHOD_V1;
        Answerability.Verdict verdict;
        if (page.isEmpty() && !ranked.isEmpty()) {
            // The query has hits, but this offset is past the last one. That is
            // not an answerability problem: say so instead of blaming filters.
            verdict = Answerability.offsetExhausted();
        } else if (page.isEmpty()) {
            verdict = answerability.evaluate(request.query(), page, null, null);
            v1 = verdict;
        } else {
            String topHit = evidence == null ? null : evidence.topHit();
            String window = evidence == null ? null : evidence.window();
            Answerability.Verdict v1Original = answerability.evaluate(
                    request.query(), page, topHit, window, answerabilityProduct);
            v1 = v1Original;
            double expandedThreshold = german
                    ? Answerability.DEFAULT_THRESHOLD_GERMAN
                    : answerability.threshold();
            Answerability.Verdict v1Expanded = null;
            if (!expanded.equals(request.query())) {
                // German questions are expanded to English before retrieval. The
                // evidence is English, the question is not, so keep the better
                // supported verdict.
                v1Expanded = answerability.evaluate(
                        effective.query(), page, topHit, window, expandedThreshold,
                        answerabilityProduct);
                if (v1Expanded.confidence() > v1.confidence()) {
                    v1 = v1Expanded;
                }
            }
            mixed = answerability.evaluateMixed(request.query(), page, topHit, window,
                    v1Original);
            Answerability.Verdict expandedMixed = null;
            if (v1Expanded != null) {
                expandedMixed = answerability.evaluateMixed(
                        effective.query(), page, topHit, window, expandedThreshold, v1Expanded);
                if (expandedMixed.confidence() > mixed.confidence()) {
                    mixed = expandedMixed;
                }
            }
            if ("strict".equals(rule) || explain) {
                // Entity checks read the full body of the five-chunk coverage
                // window plus the snippets of the reachable ten-hit head: a key
                // can sit past the snippet in a top-5 body, and a command's
                // parameters can sit in the sixth hit.
                String entityText = (window == null ? "" : window) + "\n" + entityWindow(ranked);
                strict = answerability.evaluateStrict(request.query(), page, topHit, entityText,
                        mixed, stats, !german, german);
                if (expandedMixed != null) {
                    Answerability.Verdict expandedStrict = answerability.evaluateStrict(
                            effective.query(), page, topHit, entityText, expandedMixed, stats,
                            true, german);
                    strict = preferAnswerable(strict, expandedStrict);
                }
            }
            if (stats.available()) {
                v2 = answerability.evaluateRanked(request.query(), page, topHit, window, stats,
                        v1Original);
                if (v1Expanded != null) {
                    Answerability.Verdict expandedV2 = answerability.evaluateRanked(
                            effective.query(), page, topHit, window, expandedThreshold, stats,
                            v1Expanded);
                    if (expandedV2.confidence() > v2.confidence()) {
                        v2 = expandedV2;
                    }
                }
                features = AnswerabilityFeatures.extract(request.query(), featureWindow(ranked),
                        topHit, window, stats, outcome.vectorScores(), german);
                if (!expanded.equals(request.query())) {
                    // Retrieval ran on the expanded English query and the
                    // evidence is English, so the feature row is taken from that
                    // same query. The German flag still records the original
                    // phrasing. Choosing per-model would make training and
                    // serving disagree about which row was scored.
                    features = AnswerabilityFeatures.extract(effective.query(),
                            featureWindow(ranked), topHit, window, stats,
                            outcome.vectorScores(), german);
                }
            }
            if ("calibrated".equals(rule)) {
                Optional<AnswerabilityModel> model = calibratedModel;
                if (model.isPresent() && features != null) {
                    calibratedProbability = model.get().probability(features);
                    boolean answerable = calibratedProbability >= model.get().threshold();
                    method = AnswerabilityModel.METHOD;
                    verdict = new Answerability.Verdict(answerable, calibratedProbability,
                            features.idfCoverageTop1(), features.idfCoverageTop5(),
                            v1.identifierAnchored(),
                            answerable ? Answerability.REASON_CONFIDENT
                                    : Answerability.REASON_LOW_COVERAGE);
                } else {
                    log.debug("Calibrated gate requested but model or statistics unavailable; "
                            + "keeping answerability v1");
                    verdict = v1;
                }
            } else if ("v2".equals(rule) && v2 != null) {
                verdict = v2;
                method = Answerability.METHOD_V2;
            } else if ("mixed".equals(rule) && mixed != null) {
                verdict = mixed;
                method = Answerability.METHOD_MIXED;
            } else if ("strict".equals(rule) && strict != null) {
                verdict = strict;
                method = Answerability.METHOD_STRICT;
            } else {
                verdict = v1;
            }
        }
        // Product mismatch is an override, not a gate: the active rule still
        // names answerability_method. A question that names exactly one product
        // must not be answered by a hit from another product, however well the
        // terms overlap. Ambiguous queries and empty pages keep their verdict.
        if (!page.isEmpty() && !Answerability.REASON_OFFSET_EXHAUSTED.equals(verdict.reason())) {
            List<String> detected = ProductScope.detectProducts(request.query());
            if (detected.size() == 1) {
                String topProduct = ProductScope.normalize(page.get(0).product());
                if (topProduct != null
                        && !ProductScope.filterValues(detected.get(0)).contains(topProduct)) {
                    verdict = Answerability.productMismatch(verdict);
                }
            }
        }
        // The decision stays on the existing gate; only the reported headline
        // confidence gets the IDF view. An off-corpus question whose only match
        // is a frequent word ("capital" in every manual) falls well below the
        // unweighted 0.5 without changing answerable. When statistics or the
        // feature row are unavailable, the v1 scalar remains and the basis says
        // so. coverageV1 is always the old 0.6*top1 + 0.4*top5 scalar.
        double coverageV1 = v1 == null ? verdict.confidence() : v1.confidence();
        double reportedConfidence = verdict.confidence();
        String confidenceBasis = SearchResult.CONFIDENCE_BASIS_TERM_COVERAGE;
        if ("strict".equals(rule) && stats.available() && features != null) {
            reportedConfidence = Math.max(0.0, Math.min(1.0,
                    0.6 * features.idfCoverageTop1() + 0.4 * features.idfCoverageTop5()));
            confidenceBasis = SearchResult.CONFIDENCE_BASIS_IDF;
        }
        timings.addAnswerability(System.nanoTime() - answerStart);
        metrics.searchStage("answerability", request.mode(), original.mode(),
                timings.answerabilityNanos);
        long elapsedNanos = System.nanoTime() - start;
        long latencyMs = elapsedNanos / 1_000_000;
        metrics.search(outcome.mode(), "ok", elapsedNanos, returned);
        Long topDocId = page.isEmpty() ? null : page.get(0).docId();
        Long topChunkId = page.isEmpty() ? null : page.get(0).chunkId();
        Double topScore = page.isEmpty() ? null : page.get(0).score();
        SearchTimings persistedTimings = timings.toTimings(elapsedNanos);
        long logStart = System.nanoTime();
        try {
            queryLog.log(new QueryLogEntry(request.query(), outcome.mode(), topDocId, returned,
                    (int) latencyMs, request.product(), verdict.answerable(),
                    reportedConfidence, method, topChunkId, effective.query(), topScore,
                    request.mode(), persistedTimings));
        } catch (RuntimeException e) {
            log.warn("Could not write query log: {}", e.getMessage());
        }
        metrics.searchStage("log_write", request.mode(), original.mode(),
                System.nanoTime() - logStart);
        long resultStart = System.nanoTime();
        SearchResult result = new SearchResult(
                request.query(),
                effective.query(),
                page,
                outcome.totalMatches(),
                returned,
                truncated,
                request.offset(),
                outcome.mode(),
                Instant.now(clock),
                outcome.candidateMatches(),
                reportedConfidence,
                verdict.answerable(),
                verdict.reason(),
                method,
                passageReranked,
                coverageV1,
                confidenceBasis,
                persistedTimings);
        metrics.searchStage("result_build", request.mode(), original.mode(),
                System.nanoTime() - resultStart);
        return new Execution(result, v1, v2, mixed, strict, features,
                calibratedProbability, method, outcome.stages());
    }

    /**
     * One retrieval pass with the already-expanded request. Kept separate so
     * the optional spelling retry runs the exact same BM25/KNN/rerank path.
     *
     * <p>Concurrent identical requests coalesce: the first caller computes,
     * the others wait on the same future. This matters before the result cache
     * is warm, when an agent fan-out would otherwise run the embedding and the
     * retrieval once per caller. A degraded keyword fallback is shared with the
     * waiters of that same moment but is not cached; a later request retries.</p>
     */
    private Retrieval retrieve(SearchRequest request, SearchRequest effective, boolean german,
            long start, boolean deep, TimingCollector timings, String requestedMode,
            TableIntent.Decision tableIntent) {
        // The key is the post-expansion request plus everything else that
        // changes retrieval output. The raw pre-expansion query is part of it
        // because the passage reranker scores with the caller's phrasing. The
        // generation is read once; a refresh during retrieval can only cause an
        // extra miss, never a stale hit.
        long generation = index.generation();
        SearchResultCache.Key key =
                SearchResultCache.key(effective, request.query(), german, generation);
        SearchResultCache.Cached cached = resultCache.getEntry(key, generation);
        if (cached != null) {
            timings.cacheHit = true;
            metrics.searchCache("hit");
            return new Retrieval(cached.outcome(), cached.passageReranked());
        }
        if (!resultCache.enabled()) {
            timings.cacheHit = null;
            return retrieveUncached(request, effective, german, start, deep, generation, timings,
                    requestedMode, tableIntent);
        }
        timings.cacheHit = false;
        metrics.searchCache("miss");
        CompletableFuture<Retrieval> mine = new CompletableFuture<>();
        CompletableFuture<Retrieval> leader = inFlight.putIfAbsent(key, mine);
        if (leader != null) {
            coalescedSearches.increment();
            timings.coalesced = true;
            metrics.searchCache("coalesced");
            return await(leader);
        }
        timings.coalesced = false;
        try {
            Retrieval computed =
                    retrieveUncached(request, effective, german, start, deep, generation,
                            timings, requestedMode, tableIntent);
            mine.complete(computed);
            return computed;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            inFlight.remove(key, mine);
        }
    }

    private static SearchOutcome withTableIntent(SearchOutcome outcome,
            TableIntent.Decision decision) {
        return new SearchOutcome(outcome.hits(), outcome.totalMatches(),
                outcome.candidateMatches(), outcome.mode(), outcome.evidence(),
                outcome.vectorScores(), outcome.stages().withTableIntent(
                        decision.prefilter(), decision.lookup(), decision.rarityEvaluated()));
    }

    /** Waits for the coalesced leader and rethrows its failure unchanged. */
    private static Retrieval await(CompletableFuture<Retrieval> future) {
        try {
            return future.join();
        } catch (CompletionException e) {
            Throwable cause = e.getCause() == null ? e : e.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error error) {
                throw error;
            }
            if (cause instanceof IOException io) {
                throw new SearchException(SearchException.BACKEND_ERROR,
                        "Search backend error: " + io.getMessage(), io);
            }
            throw new IllegalStateException("Coalesced search failed", cause);
        }
    }

    private Retrieval retrieveUncached(SearchRequest request, SearchRequest effective,
            boolean german, long start, boolean deep, long generation, TimingCollector timings,
            String requestedMode, TableIntent.Decision tableIntent) {
        try {
            long embedStart = System.nanoTime();
            float[] queryVector = needsVector(request.mode())
                    ? embeddings.queryVector(effective.query()).orElse(null)
                    : null;
            long embedNanos = System.nanoTime() - embedStart;
            timings.addEmbedding(embedNanos);
            metrics.searchStage("embed", request.mode(), requestedMode, embedNanos);
            long luceneStart = System.nanoTime();
            boolean tableActive = TableBranchPolicy.evaluate(request, tableIntent,
                    queryVector != null, properties).active();
            SearchOutcome outcome = tableActive
                    ? index.search(effective, queryVector, tableIntent)
                    : index.search(effective, queryVector);
            outcome = withTableIntent(outcome, tableIntent);
            long luceneNanos = System.nanoTime() - luceneStart;
            timings.addLucene(luceneNanos);
            metrics.searchStage("lucene", request.mode(), requestedMode, luceneNanos);
            // Opt-in passage cascade. `deep` forces it for one request; the
            // product-wide flag and its trigger keep it off for everyone else.
            // The harness that measured support@1 0.505 scores the caller's
            // query, so the raw query is passed through instead of the
            // glossary-expanded one.
            boolean passageReranked = false;
            if ("hybrid".equals(outcome.mode())
                    && (deep || (properties.getSearch().getPassageRerank().isEnabled()
                            && passageReranker.appliesTo(request.product())
                            && passageReranker.shouldRerank(outcome.hits())))) {
                long passageStart = System.nanoTime();
                List<SearchHit> before = outcome.hits();
                List<SearchHit> reranked = passageReranker.rerank(request.query(), before,
                        request.maxSnippetTokens());
                if (reranked == null) {
                    reranked = before;
                }
                passageReranked = !sameChunkOrder(before, reranked);
                long passageNanos = System.nanoTime() - passageStart;
                timings.addPassageRerank(passageNanos);
                metrics.searchStage("passage_rerank", request.mode(), requestedMode,
                        passageNanos);
                outcome = new SearchOutcome(
                        reranked,
                        outcome.totalMatches(), outcome.candidateMatches(), outcome.mode(),
                        outcome.evidence(), outcome.vectorScores(), outcome.stages());
            }
            // The cross-encoder is tuned on English Spring Batch gold questions.
            // On German free-form questions it is neutral-to-negative and it is
            // the dominant latency tail, so it is skipped for German queries.
            if ("hybrid".equals(outcome.mode()) && !german) {
                long crossStart = System.nanoTime();
                outcome = new SearchOutcome(
                        reranker.rerank(effective.query(), request.product(), outcome.hits()),
                        outcome.totalMatches(), outcome.candidateMatches(), outcome.mode(),
                        outcome.evidence(), outcome.vectorScores(), outcome.stages());
                long crossNanos = System.nanoTime() - crossStart;
                timings.addCrossEncoder(crossNanos);
                metrics.searchStage("cross_encoder", request.mode(), requestedMode,
                        crossNanos);
            }
            // A request that asked for hybrid/vector/deep but silently degraded
            // to keyword (missing or transiently failing query vector) must not
            // poison the key for the rest of the index generation. Only store
            // an outcome whose mode matches the resolved request. A deep result
            // whose cascade did not reorder is not cached either: it may mean
            // the rerank model was missing or scoring failed, and a cached
            // unranked hybrid page would hide a recovered model for the whole
            // generation.
            if (outcome.mode().equalsIgnoreCase(resolvedMode(effective.mode()))
                    && (!deep || passageReranked)) {
                resultCache.put(effective, request.query(), german, generation, outcome,
                        passageReranked);
                metrics.searchCache("put");
            }
            return new Retrieval(outcome, passageReranked);
        } catch (IOException e) {
            metrics.search(request.mode(), "error", System.nanoTime() - start, 0);
            if (e.getCause() instanceof org.apache.lucene.queryparser.classic.ParseException) {
                throw new SearchException(SearchException.INVALID_QUERY,
                        "The query could not be parsed as a search expression.", e);
            }
            throw new SearchException(SearchException.BACKEND_ERROR,
                    "Search backend error: " + e.getMessage(), e);
        }
    }

    /**
     * Prefer the answerable verdict; for two verdicts of the same decision keep
     * the more confident one. German questions are checked twice (original and
     * expanded), and neither phrasing may veto the other.
     */
    private static Answerability.Verdict preferAnswerable(Answerability.Verdict first,
            Answerability.Verdict second) {
        if (first == null) {
            return second;
        }
        if (second == null) {
            return first;
        }
        if (first.answerable() != second.answerable()) {
            return first.answerable() ? first : second;
        }
        return first.confidence() >= second.confidence() ? first : second;
    }

    private static boolean sameChunkOrder(List<SearchHit> first, List<SearchHit> second) {
        if (first == null || second == null || first.size() != second.size()) {
            return false;
        }
        for (int index = 0; index < first.size(); index++) {
            if (first.get(index).chunkId() != second.get(index).chunkId()) {
                return false;
            }
        }
        return true;
    }

    private SearchRequest expandedRequest(SearchRequest request) {
        String expanded = request.expand()
                ? expander.expand(request.query(), request.product())
                : request.query();
        return expanded.equals(request.query())
                ? request
                : new SearchRequest(expanded, request.topK(), request.mode(), request.product(),
                        request.lang(), request.licenseTag(), request.maxSnippetTokens(),
                        request.offset(), request.version(), request.expand());
    }

    /**
     * Spelling correction needs a vocabulary. Alternative indexes and test
     * doubles that only implement {@link SearchIndex} simply get no suggestion.
     */
    private Optional<QueryCorrector.Correction> correct(String query) {
        if (!(index instanceof TermVocabulary vocabulary)) {
            return Optional.empty();
        }
        return new QueryCorrector(vocabulary).correction(query);
    }

    /**
     * A correction is only taken when it demonstrably helps: every replaced term
     * must appear in the corrected top hit's title, heading or snippet, none of
     * them may already appear in the original top hit, and the corrected query
     * must not lose reachable matches. Without this, a small vocabulary turns
     * off-corpus words into plausible ones (Helm to help, Rust to rus).
     */
    private static boolean correctionHelps(SearchOutcome original, SearchOutcome corrected,
            Set<String> terms) {
        if (terms.isEmpty() || corrected.totalMatches() < original.totalMatches()) {
            return false;
        }
        SearchHit correctedTop = corrected.hits().isEmpty() ? null : corrected.hits().get(0);
        if (correctedTop == null) {
            return false;
        }
        String correctedText = hitText(correctedTop);
        SearchHit originalTop = original.hits().isEmpty() ? null : original.hits().get(0);
        String originalText = originalTop == null ? "" : hitText(originalTop);
        for (String term : terms) {
            if (!correctedText.contains(term) || originalText.contains(term)) {
                return false;
            }
        }
        return true;
    }

    /** Lower-case title, heading path and snippet: the evidence a reader sees first. */
    private static String hitText(SearchHit hit) {
        return String.join(" ",
                hit.title() == null ? "" : hit.title(),
                hit.headingPath() == null ? "" : hit.headingPath(),
                hit.snippet() == null ? "" : hit.snippet()).toLowerCase(Locale.ROOT);
    }

    private boolean hasUnknownToken(String query) {
        if (!(index instanceof TermVocabulary vocabulary)) {
            return false;
        }
        return new QueryCorrector(vocabulary).hasUnknownToken(query);
    }

    private boolean needsStatistics() {
        String rule = properties.getSearch().effectiveAnswerabilityRule();
        return "v2".equals(rule) || "strict".equals(rule) || "calibrated".equals(rule);
    }

    /**
     * {@code auto} becomes {@code keyword} when the query names a technical
     * identifier (SQLCODE, message id, EXEC CICS command, dotted key) and
     * {@code hybrid} otherwise. Every explicit mode is passed through untouched.
     */
    private SearchRequest resolveAutoMode(SearchRequest request, TableIntent.Decision tableIntent) {
        String mode = request.mode();
        if (mode == null || !MODE_AUTO.equals(mode.strip().toLowerCase(Locale.ROOT))) {
            return request;
        }
        boolean tableActive = TableBranchPolicy.evaluate(request, tableIntent,
                embeddings.available(), properties).active();
        String resolved = tableActive || IdentifierExtractor.extractQuery(request.query()).isEmpty()
                ? "hybrid"
                : "keyword";
        return new SearchRequest(request.query(), request.topK(), resolved, request.product(),
                request.lang(), request.licenseTag(), request.maxSnippetTokens(), request.offset(),
                request.version(), request.expand());
    }

    private TableIntent.Decision tableIntentDecision(String query) {
        if (!properties.getSearch().isTableBranchEnabled()) {
            return new TableIntent.Decision(false, false);
        }
        TableIntent.Signal signal = TableIntent.prefilter(query);
        if (!signal.lookup()) {
            return new TableIntent.Decision(false, false);
        }
        TermStats stats = TermStats.UNAVAILABLE;
        if (!signal.candidateTokens().isEmpty()) {
            try {
                stats = index.termStats(signal.candidateTokens());
            } catch (IOException e) {
                log.debug("Table-intent rarity stats unavailable: {}", e.getMessage());
            }
        }
        return TableIntent.decide(query, stats,
                properties.getSearch().getTableIntentMaxDocFreqRatio());
    }

    /**
     * Opt-in product scope for the default path: when the caller set no product
     * and the query names exactly one product, that product is applied before
     * glossary expansion so product-scoped aliases fire. Ambiguous or generic
     * queries stay unfiltered; an explicit product always wins.
     */
    private SearchRequest resolveAutoScope(SearchRequest request) {
        if (!properties.getSearch().isAutoScope()
                || (request.product() != null && !request.product().isBlank())) {
            return request;
        }
        List<String> detected = ProductScope.detectProducts(request.query());
        if (detected.size() != 1) {
            return request;
        }
        String product = detected.get(0);
        log.info("Auto-scoped search to product={}", product);
        return new SearchRequest(request.query(), request.topK(), request.mode(), product,
                request.lang(), request.licenseTag(), request.maxSnippetTokens(), request.offset(),
                request.version(), request.expand());
    }

    /**
     * Product scope for the answerability gate: the request product when set,
     * otherwise the single product the query names. Ambiguous queries stay
     * unscoped, so the uppercase technical-keyword exception never guesses.
     */
    private static String answerabilityProduct(SearchRequest request) {
        String product = ProductScope.normalize(request.product());
        if (product != null) {
            return product;
        }
        List<String> detected = ProductScope.detectProducts(request.query());
        return detected.size() == 1 ? detected.get(0) : null;
    }

    private static boolean needsVector(String mode) {
        if (mode == null) {
            return false;
        }
        String normalized = mode.strip().toLowerCase(Locale.ROOT);
        return "hybrid".equals(normalized) || "vector".equals(normalized)
                || MODE_DEEP.equals(normalized);
    }

    public static boolean isDeep(String mode) {
        return mode != null && MODE_DEEP.equals(mode.strip().toLowerCase(Locale.ROOT));
    }

    /**
     * Mode the index actually runs. {@code deep} is hybrid plus a per-request
     * cascade and must not be treated as a distinct index mode.
     */
    static String resolvedMode(String mode) {
        return isDeep(mode) ? "hybrid" : mode;
    }

    /** Result of one retrieval pass plus whether the cascade reordered it. */
    private record Retrieval(SearchOutcome outcome, boolean passageReranked) {
    }

    /**
     * Mutable per-request timing accumulator. Stages are summed across
     * auto-correction attempts; {@code -1} means the stage never ran.
     */
    private static final class TimingCollector {
        private long resolveNanos;
        private long expandNanos = -1;
        private long embeddingNanos = -1;
        private long luceneNanos = -1;
        private long passageRerankNanos = -1;
        private long crossEncoderNanos = -1;
        private long answerabilityNanos = -1;
        private Boolean cacheHit;
        private Boolean coalesced;
        private int attempts = 1;

        private void addExpand(long nanos) {
            expandNanos = add(expandNanos, nanos);
        }

        private void addEmbedding(long nanos) {
            embeddingNanos = add(embeddingNanos, nanos);
        }

        private void addLucene(long nanos) {
            luceneNanos = add(luceneNanos, nanos);
        }

        private void addPassageRerank(long nanos) {
            passageRerankNanos = add(passageRerankNanos, nanos);
        }

        private void addCrossEncoder(long nanos) {
            crossEncoderNanos = add(crossEncoderNanos, nanos);
        }

        private void addAnswerability(long nanos) {
            answerabilityNanos = add(answerabilityNanos, nanos);
        }

        private static long add(long current, long nanos) {
            return current < 0 ? nanos : current + nanos;
        }

        private SearchTimings toTimings(long totalNanos) {
            return new SearchTimings(
                    (int) (totalNanos / 1_000_000),
                    millis(resolveNanos), millis(embeddingNanos), millis(luceneNanos),
                    millis(passageRerankNanos), millis(crossEncoderNanos),
                    millis(answerabilityNanos), cacheHit, coalesced, attempts);
        }

        private static Integer millis(long nanos) {
            return nanos < 0 ? null : (int) (nanos / 1_000_000);
        }
    }

    private record Execution(SearchResult result, Answerability.Verdict v1,
            Answerability.Verdict v2, Answerability.Verdict mixed,
            Answerability.Verdict strict,
            AnswerabilityFeatures features,
            Double calibratedProbability, String method,
            io.github.dkruempe.kb.domain.SearchStages stages) {
    }

    /**
     * One page plus every gate's independent verdict. {@code v2} and
     * {@code features} are null when the index could not supply statistics;
     * {@code v1} is always present.
     */
    public record SearchExplanation(SearchResult result, Answerability.Verdict v1,
            Answerability.Verdict v2, Answerability.Verdict mixed,
            Answerability.Verdict strict,
            AnswerabilityFeatures features,
            Double calibratedProbability, String method,
            io.github.dkruempe.kb.domain.SearchStages stages) {

        /** Compatibility constructor for callers that predate stage diagnostics. */
        public SearchExplanation(SearchResult result, Answerability.Verdict v1,
                Answerability.Verdict v2, Answerability.Verdict mixed,
                Answerability.Verdict strict, AnswerabilityFeatures features,
                Double calibratedProbability, String method) {
            this(result, v1, v2, mixed, strict, features, calibratedProbability, method,
                    io.github.dkruempe.kb.domain.SearchStages.EMPTY);
        }

        /** Explanations for callers that only have a result (tests, replay). */
        public static SearchExplanation of(SearchResult result) {
            Answerability.Verdict v1 = new Answerability.Verdict(result.answerable(),
                    result.confidence(), 0.0, 0.0, false, result.answerabilityReason());
            return new SearchExplanation(result, v1, null, null, null, null, null,
                    result.answerabilityMethod(), io.github.dkruempe.kb.domain.SearchStages.EMPTY);
        }
    }
}
