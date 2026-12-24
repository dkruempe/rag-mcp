package io.github.dkruempe.kb.search;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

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
    private final AnswerabilityGate answerabilityGate;
    private volatile RankingProfileResolver rankingProfiles;
    private final java.util.concurrent.atomic.AtomicLong rankingRevision =
            new java.util.concurrent.atomic.AtomicLong();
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
        this.answerabilityGate = new AnswerabilityGate(new Answerability(), properties);
        this.resultCache = new SearchResultCache(properties.getSearch().getResultCacheSize());
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRankingProfiles(RankingProfileResolver resolver) {
        this.rankingProfiles = resolver;
    }

    @org.springframework.context.event.EventListener
    void onRankingProfileChanged(RankingProfileChangedEvent event) {
        rankingRevision.incrementAndGet();
        resultCache.clear();
    }

    private EffectiveProductProfile effectiveProfile(String product) {
        return rankingProfiles == null ? null : rankingProfiles.resolve(product);
    }

    /** Test hook: replace the classpath model without touching search wiring. */
    void useCalibratedModel(AnswerabilityModel model) {
        this.answerabilityGate.useCalibratedModel(model);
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
        return execute(original, false, RunOptions.DEFAULT).result();
    }

    /**
     * Evaluation/optimizer entry point: explicit profile override, no query-log
     * write and no live metrics pollution.
     */
    public SearchResult search(SearchRequest original, EffectiveProductProfile override,
            boolean recordQuery, boolean recordMetrics) {
        return execute(original, false, new RunOptions(override, recordQuery, recordMetrics))
                .result();
    }

    /**
     * Same search path as {@link #search}, additionally returning every gate's
     * verdict and the calibrated feature row. Evaluation and calibration use
     * this so positives and negatives are measured by identical code.
     */
    public SearchExplanation explain(SearchRequest original) {
        return explain(original, null, true, true);
    }

    public SearchExplanation explain(SearchRequest original, EffectiveProductProfile override,
            boolean recordQuery, boolean recordMetrics) {
        Execution execution = execute(original, true,
                new RunOptions(override, recordQuery, recordMetrics));
        return new SearchExplanation(execution.result(), execution.v1(), execution.v2(),
                execution.mixed(), execution.strict(), execution.features(),
                execution.calibratedProbability(), execution.method(), execution.stages());
    }

    private record RunOptions(EffectiveProductProfile override, boolean recordQuery,
            boolean recordMetrics) {
        private static final RunOptions DEFAULT = new RunOptions(null, true, true);
    }

    private record ScopeResolution(SearchRequest request, String strategy, String reason) {
    }

    private void stage(RunOptions options, String stage, String mode, String requestedMode,
            long nanos) {
        if (options.recordMetrics()) {
            metrics.searchStage(stage, mode, requestedMode, nanos);
        }
    }

    private Execution execute(SearchRequest original, boolean explain, RunOptions options) {
        // auto is a caller-facing convenience, not an index mode: an exact
        // identifier wants BM25 (the identifier field is what makes it exact),
        // a natural-language question wants the hybrid branch. Resolving here
        // keeps the requested value in the response and the resolved one in
        // retrieval.
        TimingCollector timings = new TimingCollector();
        long resolveStart = System.nanoTime();
        ScopeResolution scope = resolveScope(original);
        SearchRequest scoped = scope.request();
        String scopeStrategy = scope.strategy();
        String scopeReason = scope.reason();
        EffectiveProductProfile profile = options.override != null
                ? options.override
                : effectiveProfile(scoped.product());
        TableIntent.Decision tableIntent = tableIntentDecision(scoped.query(), scoped.product(),
                profile);
        SearchRequest request = resolveAutoMode(scoped, tableIntent, profile);
        timings.resolveNanos = System.nanoTime() - resolveStart;
        stage(options, "resolve", request.mode(), original.mode(), timings.resolveNanos);
        long start = System.nanoTime();
        long expandStart = System.nanoTime();
        SearchRequest effective = expandedRequest(request, profile);
        timings.addExpand(System.nanoTime() - expandStart);
        stage(options, "expand", request.mode(), original.mode(), timings.expandNanos);
        boolean german = ZeroHitDiagnosis.looksGerman(request.query());
        boolean deep = isDeep(request.mode());
        Retrieval retrieval = retrieve(request, effective, german, start, deep, timings,
                original.mode(), tableIntent, profile, options);
        SearchOutcome outcome = retrieval.outcome();
        boolean passageReranked = retrieval.passageReranked();
        // Auto-scope is a guess. When the guessed product has no evidence at
        // all, fall back to the unscoped retrieval instead of returning an
        // empty page: a strong term such as SQLCODE must not hide a small
        // corpus that simply does not carry the guessed product.
        boolean autoScoped = (original.product() == null || original.product().isBlank())
                && request.product() != null && !request.product().isBlank()
                && options.override() == null;
        if (autoScoped && outcome.hits().isEmpty()) {
            SearchRequest fallback = new SearchRequest(original.query(), request.topK(),
                    request.mode(), null, original.lang(), original.licenseTag(),
                    original.maxSnippetTokens(), request.offset(), original.version(),
                    original.expand());
            EffectiveProductProfile fallbackProfile = effectiveProfile(null);
            TableIntent.Decision fallbackIntent = tableIntentDecision(fallback.query(), null,
                    fallbackProfile);
            SearchRequest fallbackRequest = resolveAutoMode(fallback, fallbackIntent,
                    fallbackProfile);
            SearchRequest fallbackEffective = expandedRequest(fallbackRequest, fallbackProfile);
            Retrieval fallbackRetrieval = retrieve(fallbackRequest, fallbackEffective, german,
                    start, deep, timings, original.mode(), fallbackIntent, fallbackProfile,
                    options);
            if (!fallbackRetrieval.outcome().hits().isEmpty()) {
                request = fallbackRequest;
                effective = fallbackEffective;
                tableIntent = fallbackIntent;
                profile = fallbackProfile;
                outcome = fallbackRetrieval.outcome();
                passageReranked = fallbackRetrieval.passageReranked();
                scopeStrategy = SearchResult.SCOPE_FALLBACK_UNSCOPED;
                scopeReason = "auto_scoped_no_hits_fallback";
            }
        }
        if (properties.getSearch().isAutoCorrect()
                && IdentifierExtractor.extractQuery(request.query()).isEmpty()
                && hasUnknownToken(request.query())) {
            Optional<QueryCorrector.Correction> corrected = correct(request.query());
            if (corrected.isPresent()) {
                ScopeResolution correctedScope = resolveScope(new SearchRequest(
                        corrected.get().query(), request.topK(),
                        request.mode(), original.product(), request.lang(), request.licenseTag(),
                        request.maxSnippetTokens(), request.offset(), request.version(),
                        request.expand()));
                SearchRequest correctedRequest = correctedScope.request();
                EffectiveProductProfile correctedProfile = options.override != null
                        ? options.override : effectiveProfile(correctedRequest.product());
                SearchRequest correctedEffective = expandedRequest(correctedRequest,
                        correctedProfile);
                TableIntent.Decision correctedIntent =
                        tableIntentDecision(correctedRequest.query(), correctedRequest.product(),
                                correctedProfile);
                Retrieval correctedRetrieval = retrieve(correctedRequest, correctedEffective,
                        ZeroHitDiagnosis.looksGerman(correctedRequest.query()), start, deep,
                        timings, correctedRequest.mode(), correctedIntent, correctedProfile,
                        options);
                if (correctionHelps(outcome, correctedRetrieval.outcome(),
                        corrected.get().terms())) {
                    log.info("Auto-corrected query to \"{}\"", corrected.get().query());
                    request = correctedRequest;
                    effective = correctedEffective;
                    german = ZeroHitDiagnosis.looksGerman(request.query());
                    outcome = correctedRetrieval.outcome();
                    passageReranked = correctedRetrieval.passageReranked();
                    scopeStrategy = correctedScope.strategy();
                    scopeReason = correctedScope.reason();
                    timings.attempts++;
                } else {
                    log.info("Rejected auto-correction to \"{}\": top hit did not improve",
                            corrected.get().query());
                }
            }
        }
        if (properties.getSearch().isMultiQueryEnabled()) {
            outcome = multiQuery(request, effective, outcome, start, deep, timings,
                    original.mode(), tableIntent, profile, options);
        }
        String expanded = effective.query();
        // Retrieval always fetches at least the fixed answerability head
        // (ten hits) in addition to the requested page, then paging slices the
        // requested offset/top_k view over the same reranked order. The verdict
        // therefore never depends on the caller's page size or offset, and
        // totalMatches remains the window-independent reachable count.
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

        long answerStart = System.nanoTime();
        AnswerabilityGate.Result gateResult = answerabilityGate.evaluate(
                new AnswerabilityGate.Input(request.query(), effective.query(), german, page,
                        ranked, evidence, stats, outcome.vectorScores(), answerabilityProduct,
                        explain));
        Answerability.Verdict verdict = gateResult.verdict();
        Answerability.Verdict v1 = gateResult.v1();
        Answerability.Verdict v2 = gateResult.v2();
        Answerability.Verdict mixed = gateResult.mixed();
        Answerability.Verdict strict = gateResult.strict();
        AnswerabilityFeatures features = gateResult.features();
        Double calibratedProbability = gateResult.calibratedProbability();
        String method = gateResult.method();
        double coverageV1 = gateResult.coverageV1();
        double reportedConfidence = gateResult.reportedConfidence();
        String confidenceBasis = gateResult.confidenceBasis();
        timings.addAnswerability(System.nanoTime() - answerStart);
        stage(options, "answerability", request.mode(), original.mode(),
                timings.answerabilityNanos);
        long elapsedNanos = System.nanoTime() - start;
        long latencyMs = elapsedNanos / 1_000_000;
        if (options.recordMetrics()) {
            metrics.search(outcome.mode(), "ok", elapsedNanos, returned);
        }
        Long topDocId = page.isEmpty() ? null : page.get(0).docId();
        Long topChunkId = page.isEmpty() ? null : page.get(0).chunkId();
        Double topScore = page.isEmpty() ? null : page.get(0).score();
        SearchTimings persistedTimings = timings.toTimings(elapsedNanos);
        long logStart = System.nanoTime();
        if (options.recordQuery()) {
            try {
                queryLog.log(new QueryLogEntry(request.query(), outcome.mode(), topDocId, returned,
                        (int) latencyMs, request.product(), verdict.answerable(),
                        reportedConfidence, method, topChunkId, effective.query(), topScore,
                        request.mode(), persistedTimings));
            } catch (RuntimeException e) {
                log.warn("Could not write query log: {}", e.getMessage());
            }
        }
        stage(options, "log_write", request.mode(), original.mode(),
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
                persistedTimings,
                gateResult.status(),
                request.product(),
                request.version(),
                scopeStrategy,
                scopeReason,
                gateResult.calibrationDegraded());
        stage(options, "result_build", request.mode(), original.mode(),
                System.nanoTime() - resultStart);
        return new Execution(result, v1, v2, mixed, strict, features,
                calibratedProbability, method, outcome.stages());
    }

    /**
     * Runs the planned query variants and fuses them with the original result.
     * Every variant goes through the same retrieval path (including profile,
     * table intent and rerank), so a variant can never use a different
     * ranking than the primary request. A failing variant is skipped: adding
     * evidence must never turn a working search into an error.
     */
    private SearchOutcome multiQuery(SearchRequest request, SearchRequest effective,
            SearchOutcome original, long start, boolean deep, TimingCollector timings,
            String requestedMode, TableIntent.Decision tableIntent,
            EffectiveProductProfile profile, RunOptions options) {
        QueryPlanner.Plan plan = QueryPlanner.plan(request.query());
        List<MultiQueryPlanner.Variant> variants = MultiQueryPlanner.variants(
                request.query(), plan, request.product(), request.mode(),
                properties.getSearch().getMultiQueryMaxVariants());
        if (variants.isEmpty()) {
            return original;
        }
        List<MultiQueryFusion.VariantResult> results = new java.util.ArrayList<>();
        results.add(new MultiQueryFusion.VariantResult(MultiQueryPlanner.ORIGINAL,
                original.hits(), MultiQueryFusion.ORIGINAL_WEIGHT));
        for (MultiQueryPlanner.Variant variant : variants) {
            try {
                SearchRequest variantRequest = new SearchRequest(
                        variant.query(), request.topK(),
                        variant.mode() == null ? request.mode() : variant.mode(),
                        variant.product() == null ? request.product() : variant.product(),
                        request.lang(), request.licenseTag(), request.maxSnippetTokens(), 0,
                        request.version(), request.expand());
                EffectiveProductProfile variantProfile = options.override() != null
                        ? options.override : effectiveProfile(variantRequest.product());
                TableIntent.Decision variantIntent = tableIntentDecision(
                        variantRequest.query(), variantRequest.product(), variantProfile);
                SearchRequest variantAuto = resolveAutoMode(variantRequest, variantIntent,
                        variantProfile);
                SearchRequest variantEffective = expandedRequest(variantAuto, variantProfile);
                Retrieval retrieval = retrieve(variantAuto, variantEffective,
                        ZeroHitDiagnosis.looksGerman(variantAuto.query()), start, false,
                        timings, requestedMode, variantIntent, variantProfile, options);
                results.add(new MultiQueryFusion.VariantResult(variant.id(),
                        retrieval.outcome().hits(),
                        MultiQueryFusion.weightFor(variant.id())));
                if (options.recordMetrics()) {
                    metrics.multiQueryVariant(variant.id());
                }
            } catch (RuntimeException e) {
                log.debug("Query variant '{}' failed, keeping the primary result: {}",
                        variant.id(), e.getMessage());
            }
        }
        int maxChunksPerDoc = profile != null
                && profile.profile() != null
                && profile.profile().getMaxChunksPerDoc() != null
                ? profile.profile().getMaxChunksPerDoc()
                : properties.getSearch().maxChunksPerDoc(request.product());
        MultiQueryFusion.Merged merged = MultiQueryFusion.fuse(results,
                properties.getSearch().getRrfK(), request.retrievalHeadSize(), maxChunksPerDoc);
        log.debug("Multi-query fused {} variants: {} unique candidates, {} duplicates, "
                        + "anchor_inserted={}", merged.variants(), merged.uniqueCandidates(),
                merged.duplicatesRemoved(), merged.anchorInserted());
        return new SearchOutcome(merged.hits(), merged.totalMatches(), merged.uniqueCandidates(),
                original.mode(), original.evidence(), original.vectorScores(),
                original.stages());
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
            TableIntent.Decision tableIntent, EffectiveProductProfile profile,
            RunOptions options) {
        long generation = index.generation();
        long rankingRevision = this.rankingRevision.get();
        long cacheEpoch = resultCache.epoch();
        if (options.override() != null) {
            // Candidate evaluation: never read or write the live cache/coalescer.
            return retrieveUncached(request, effective, german, start, deep, generation,
                    rankingRevision, cacheEpoch, timings, requestedMode, tableIntent, profile,
                    options);
        }
        // The key is the post-expansion request plus everything else that
        // changes retrieval output. The raw pre-expansion query is part of it
        // because the passage reranker scores with the caller's phrasing. The
        // generation is read once; a refresh during retrieval can only cause an
        // extra miss, never a stale hit.
        SearchResultCache.Key key = SearchResultCache.key(effective, request.query(), german,
                generation, rankingRevision);
        boolean cacheEnabled = resultCache.enabled();
        if (cacheEnabled) {
            SearchResultCache.Cached cached = resultCache.getEntry(key, generation);
            if (cached != null) {
                timings.cacheHit = true;
                cacheEvent(options, "hit");
                return new Retrieval(cached.outcome(), cached.passageReranked());
            }
            timings.cacheHit = false;
            cacheEvent(options, "miss");
        } else {
            // No cache read/write, but identical concurrent requests still
            // share one retrieval below.
            timings.cacheHit = null;
        }
        CompletableFuture<Retrieval> mine = new CompletableFuture<>();
        CompletableFuture<Retrieval> leader = inFlight.putIfAbsent(key, mine);
        if (leader != null) {
            coalescedSearches.increment();
            if (cacheEnabled) {
                timings.coalesced = true;
            }
            cacheEvent(options, "coalesced");
            return awaitOrCompute(leader,
                    () -> retrieveUncached(request, effective, german, start, deep, generation,
                            rankingRevision, cacheEpoch, timings, requestedMode, tableIntent,
                            profile, options),
                    properties.getSearch().getCoalesceTimeoutMillis(), timings, cacheEnabled,
                    options);
        }
        if (cacheEnabled) {
            timings.coalesced = false;
        }
        try {
            Retrieval computed =
                    retrieveUncached(request, effective, german, start, deep, generation,
                            rankingRevision, cacheEpoch, timings, requestedMode, tableIntent,
                            profile, options);
            mine.complete(computed);
            return computed;
        } catch (RuntimeException | Error e) {
            mine.completeExceptionally(e);
            throw e;
        } finally {
            inFlight.remove(key, mine);
        }
    }

    private void cacheEvent(RunOptions options, String event) {
        if (options.recordMetrics()) {
            metrics.searchCache(event);
        }
    }

    private static SearchOutcome withTableIntent(SearchOutcome outcome,
            TableIntent.Decision decision) {
        return new SearchOutcome(outcome.hits(), outcome.totalMatches(),
                outcome.candidateMatches(), outcome.mode(), outcome.evidence(),
                outcome.vectorScores(), outcome.stages().withTableIntent(
                        decision.prefilter(), decision.lookup(), decision.rarityEvaluated()));
    }

    /**
     * Waits for the coalesced leader and rethrows its failure unchanged. A
     * leader that stalls past {@code timeoutMillis} would otherwise pin every
     * follower, so the waiter stops waiting and computes its own retrieval
     * instead of hanging or failing. A zero timeout keeps the unbounded wait.
     */
    private Retrieval awaitOrCompute(CompletableFuture<Retrieval> leader,
            Supplier<Retrieval> fallback, long timeoutMillis, TimingCollector timings,
            boolean cacheEnabled, RunOptions options) {
        try {
            if (timeoutMillis <= 0) {
                return leader.join();
            }
            return leader.get(timeoutMillis, TimeUnit.MILLISECONDS);
        } catch (TimeoutException e) {
            log.warn("Coalesced search did not finish within {} ms; computing independently",
                    timeoutMillis);
            if (cacheEnabled) {
                timings.coalesced = false;
            }
            cacheEvent(options, "coalesce_timeout");
            return fallback.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new SearchException(SearchException.BACKEND_ERROR,
                    "Interrupted while waiting for a coalesced search", e);
        } catch (ExecutionException | CompletionException e) {
            throw failure(e.getCause() == null ? e : e.getCause());
        }
    }

    /** Rebuilds the unchecked exception a coalesced leader failed with. */
    private static RuntimeException failure(Throwable cause) {
        if (cause instanceof RuntimeException runtime) {
            return runtime;
        }
        if (cause instanceof Error error) {
            throw error;
        }
        if (cause instanceof IOException io) {
            return new SearchException(SearchException.BACKEND_ERROR,
                    "Search backend error: " + io.getMessage(), io);
        }
        return new IllegalStateException("Coalesced search failed", cause);
    }

    private Retrieval retrieveUncached(SearchRequest request, SearchRequest effective,
            boolean german, long start, boolean deep, long generation, long rankingRevision,
            long cacheEpoch, TimingCollector timings, String requestedMode,
            TableIntent.Decision tableIntent, EffectiveProductProfile profile,
            RunOptions options) {
        try {
            long embedStart = System.nanoTime();
            float[] queryVector = needsVector(request.mode())
                    ? embeddings.queryVector(effective.query()).orElse(null)
                    : null;
            long embedNanos = System.nanoTime() - embedStart;
            timings.addEmbedding(embedNanos);
            stage(options, "embed", request.mode(), requestedMode, embedNanos);
            long luceneStart = System.nanoTime();
            boolean tableActive = TableBranchPolicy.evaluate(request, tableIntent,
                    queryVector != null, properties, profile).active();
            // Feed the answerability gate a fixed head of at least ten reachable
            // hits even when the caller asked for a small page; pages are still
            // sliced from this outcome by request.offset/top_k below.
            SearchRequest fetch = effective.withAnswerabilityHead();
            SearchOutcome outcome = tableActive || options.override() != null
                    ? index.search(fetch, queryVector, tableIntent, options.override())
                    : index.search(fetch, queryVector);
            outcome = withTableIntent(outcome, tableIntent);
            long luceneNanos = System.nanoTime() - luceneStart;
            timings.addLucene(luceneNanos);
            stage(options, "lucene", request.mode(), requestedMode, luceneNanos);
            // Opt-in passage cascade. `deep` forces it for one request; the
            // product-wide flag, the product profile and its trigger keep it
            // off for everyone else. The harness that measured support@1 0.505
            // scores the caller's query, so the raw query is passed through
            // instead of the glossary-expanded one.
            boolean passageEnabled = profile != null
                    && profile.profile().getPassageRerankEnabled() != null
                    ? profile.profile().getPassageRerankEnabled()
                    : properties.getSearch().getPassageRerank().isEnabled();
            boolean passageReranked = false;
            if ("hybrid".equals(outcome.mode())
                    && (deep || (passageEnabled
                            && passageReranker.appliesTo(request.product(), profile)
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
                stage(options, "passage_rerank", request.mode(), requestedMode, passageNanos);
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
                List<io.github.dkruempe.kb.domain.SearchHit> rerankedHits = profile == null
                        ? reranker.rerank(effective.query(), request.product(), outcome.hits())
                        : reranker.rerank(effective.query(), request.product(), outcome.hits(),
                                profile);
                outcome = new SearchOutcome(
                        rerankedHits,
                        outcome.totalMatches(), outcome.candidateMatches(), outcome.mode(),
                        outcome.evidence(), outcome.vectorScores(), outcome.stages());
                long crossNanos = System.nanoTime() - crossStart;
                timings.addCrossEncoder(crossNanos);
                stage(options, "cross_encoder", request.mode(), requestedMode, crossNanos);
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
                // Store only when the index generation and ranking revision the
                // retrieval was keyed with are still current. A profile reload
                // during retrieval bumps the revision; storing under a fresh
                // revision (or the old one after clear) would poison the cache.
                if (options.override() == null
                        && resultCache.enabled()
                        && generation == index.generation()
                        && rankingRevision == this.rankingRevision.get()) {
                    resultCache.put(effective, request.query(), german, generation,
                            rankingRevision, cacheEpoch, outcome, passageReranked);
                }
                if (resultCache.enabled()) {
                    cacheEvent(options, "put");
                }
            }
            return new Retrieval(outcome, passageReranked);
        } catch (IOException e) {
            if (options.recordMetrics()) {
                metrics.search(request.mode(), "error", System.nanoTime() - start, 0);
            }
            if (e.getCause() instanceof org.apache.lucene.queryparser.classic.ParseException) {
                throw new SearchException(SearchException.INVALID_QUERY,
                        "The query could not be parsed as a search expression.", e);
            }
            throw new SearchException(SearchException.BACKEND_ERROR,
                    "Search backend error: " + e.getMessage(), e);
        }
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
        return expandedRequest(request, null);
    }

    private SearchRequest expandedRequest(SearchRequest request,
            EffectiveProductProfile profile) {
        String expanded = request.expand()
                ? profile == null
                        ? expander.expand(request.query(), request.product())
                        : expander.expand(request.query(), request.product(), profile)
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
        String correctedText = AnswerabilityGate.hitText(correctedTop);
        SearchHit originalTop = original.hits().isEmpty() ? null : original.hits().get(0);
        String originalText = originalTop == null ? "" : AnswerabilityGate.hitText(originalTop);
        for (String term : terms) {
            if (!correctedText.contains(term) || originalText.contains(term)) {
                return false;
            }
        }
        return true;
    }

    private boolean hasUnknownToken(String query) {
        if (!(index instanceof TermVocabulary vocabulary)) {
            return false;
        }
        return new QueryCorrector(vocabulary).hasUnknownToken(query);
    }

    private boolean needsStatistics() {
        return answerabilityGate.requiresStatistics();
    }

    /**
     * {@code auto} becomes {@code keyword} when the query names a technical
     * identifier (SQLCODE, message id, EXEC CICS command, dotted key) and
     * {@code hybrid} otherwise. Every explicit mode is passed through untouched.
     */
    private SearchRequest resolveAutoMode(SearchRequest request, TableIntent.Decision tableIntent) {
        return resolveAutoMode(request, tableIntent, null);
    }

    private SearchRequest resolveAutoMode(SearchRequest request, TableIntent.Decision tableIntent,
            EffectiveProductProfile profile) {
        String mode = request.mode();
        if (mode == null || !MODE_AUTO.equals(mode.strip().toLowerCase(Locale.ROOT))) {
            return request;
        }
        boolean tableActive = TableBranchPolicy.evaluate(request, tableIntent,
                embeddings.available(), properties,
                profile != null ? profile : effectiveProfile(request.product())).active();
        String resolved = tableActive || IdentifierExtractor.extractQuery(request.query()).isEmpty()
                ? "hybrid"
                : "keyword";
        return new SearchRequest(request.query(), request.topK(), resolved, request.product(),
                request.lang(), request.licenseTag(), request.maxSnippetTokens(), request.offset(),
                request.version(), request.expand());
    }

    private TableIntent.Decision tableIntentDecision(String query, String product) {
        return tableIntentDecision(query, product, null);
    }

    private TableIntent.Decision tableIntentDecision(String query, String product,
            EffectiveProductProfile override) {
        EffectiveProductProfile effective = override != null ? override : effectiveProfile(product);
        boolean enabled = effective != null
                && effective.profile().getTableBranchEnabled() != null
                ? effective.profile().getTableBranchEnabled()
                : properties.getSearch().isTableBranchEnabled();
        if (!enabled) {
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
    private ScopeResolution resolveScope(SearchRequest input) {
        String requested = ProductScope.normalize(input.product());
        // Canonicalize once so effective_product, cache keys, query log and
        // every downstream decision see the same trimmed/lower-case value.
        SearchRequest request = sameProduct(input.product(), requested)
                ? input : withProduct(input, requested);
        if (requested != null) {
            return new ScopeResolution(request, SearchResult.SCOPE_EXPLICIT,
                    "explicit_product");
        }
        if (!properties.getSearch().isAutoScope()) {
            return new ScopeResolution(request, SearchResult.SCOPE_UNSCOPED,
                    "auto_scope_disabled");
        }
        List<String> detected = ProductScope.detectProducts(request.query());
        if (detected.size() > 1) {
            return new ScopeResolution(request,
                    properties.getSearch().isMultiProductScopeEnabled()
                            ? SearchResult.SCOPE_MULTI_SCOPE : SearchResult.SCOPE_UNSCOPED,
                    "multiple_products_named");
        }
        String product = null;
        String strategy = SearchResult.SCOPE_UNSCOPED;
        String reason = "no_product_named";
        if (detected.size() == 1) {
            product = detected.get(0);
            strategy = SearchResult.SCOPE_NAMED_PRODUCT;
            reason = "single_product_named";
        } else if (properties.getSearch().isProductEvidenceEnabled()) {
            // No product named: only a clear statistical majority may scope.
            // Weak, ambiguous or conflicting evidence keeps the unscoped path.
            ProductEvidence.Decision decision = productEvidence(request.query(), null);
            if (decision.scoped()) {
                product = decision.product();
                strategy = SearchResult.SCOPE_EVIDENCE_PRODUCT;
                reason = "product_evidence_" + decision.reason();
            } else {
                reason = "product_evidence_" + decision.reason();
            }
        } else {
            reason = "product_evidence_disabled";
        }
        if (product == null) {
            return new ScopeResolution(request, strategy, reason);
        }
        log.debug("Auto-scoped search to product={} ({})", product, reason);
        SearchRequest scoped = new SearchRequest(request.query(), request.topK(), request.mode(),
                product, request.lang(), request.licenseTag(), request.maxSnippetTokens(),
                request.offset(), request.version(), request.expand());
        return new ScopeResolution(scoped, strategy, reason);
    }

    private static boolean sameProduct(String original, String normalized) {
        return original == null ? normalized == null : original.equals(normalized);
    }

    private static SearchRequest withProduct(SearchRequest request, String product) {
        return new SearchRequest(request.query(), request.topK(), request.mode(), product,
                request.lang(), request.licenseTag(), request.maxSnippetTokens(), request.offset(),
                request.version(), request.expand());
    }

    /**
     * Variants the multi-query layer would run for this request. Empty when
     * multi-query is disabled; the caller always runs the original query, so a
     * client additionally sees {@code original} in the response.
     */
    public List<MultiQueryPlanner.Variant> plannedVariants(String query, String product,
            String mode) {
        if (!properties.getSearch().isMultiQueryEnabled()) {
            return List.of();
        }
        return MultiQueryPlanner.variants(query, QueryPlanner.plan(query), product, mode,
                properties.getSearch().getMultiQueryMaxVariants());
    }

    /**
     * Per-product term statistics for a query, as a deterministic decision.
     * Index statistics are cached by generation inside the index; a failure
     * degrades to {@link ProductEvidence.Strength#NONE} and never fails the
     * search.
     */
    public ProductEvidence.Decision productEvidence(String query, String explicitProduct) {
        String evidenceQuery = query;
        try {
            String expanded = expander.expandForEvidence(query);
            if (expanded != null && !expanded.isBlank()) {
                evidenceQuery = expanded;
            }
        } catch (RuntimeException e) {
            log.debug("Evidence query expansion unavailable: {}", e.getMessage());
        }
        List<String> tokens = new java.util.ArrayList<>(Answerability.contentTokens(evidenceQuery));
        ProductEvidence.Config config = new ProductEvidence.Config(
                properties.getSearch().getProductEvidenceMinScore(),
                properties.getSearch().getProductEvidenceClearMargin(),
                properties.getSearch().getProductEvidenceAmbiguousMargin(),
                properties.getSearch().getProductEvidenceMinCoverage(),
                properties.getSearch().getProductEvidenceSmoothingDocs(),
                properties.getSearch().getProductEvidenceMaxDocFreqRatio());
        try {
            double headingWeight = properties.getSearch().getProductEvidenceHeadingWeight();
            SearchIndex.ProductTermStats stats = headingWeight > 0.0
                    ? index.productTermStats(tokens, true)
                    : index.productTermStats(tokens);
            return ProductEvidence.analyze(explicitProduct, tokens, stats, config, headingWeight);
        } catch (IOException | RuntimeException e) {
            log.debug("Product evidence unavailable: {}", e.getMessage());
            return new ProductEvidence.Decision(ProductEvidence.Strength.NONE, null, List.of(),
                    ProductScope.normalize(explicitProduct), "statistics_unavailable");
        }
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
