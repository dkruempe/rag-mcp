package org.example.kb.search;

import java.io.IOException;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.index.IdentifierExtractor;
import org.example.kb.index.SearchIndex;
import org.example.kb.index.SearchIndex.TermStats;
import org.example.kb.index.SearchOutcome;
import org.example.kb.ops.KbMetrics;
import org.example.kb.rerank.CrossEncoderReranker;
import org.example.kb.store.QueryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    /**
     * Corpus statistics for every token of the query variants, or
     * {@link TermStats#UNAVAILABLE} when v2 is off, the index cannot answer, or
     * the call fails. A statistics failure must never fail the search.
     */
    private TermStats termStats(String... queries) {
        if (!properties.getSearch().isAnswerabilityV2()) {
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
            return index.termStats(tokens);
        } catch (IOException e) {
            log.debug("Term statistics unavailable, keeping answerability v1: {}", e.getMessage());
            return TermStats.UNAVAILABLE;
        }
    }

    /** Caller-facing mode that picks keyword for identifiers and hybrid otherwise. */
    public static final String MODE_AUTO = "auto";

    private final SearchIndex index;
    private final EmbeddingService embeddings;
    private final QueryExpander expander;
    private final CrossEncoderReranker reranker;
    private final QueryLogRepository queryLog;
    private final KbMetrics metrics;
    private final KbProperties properties;
    private final Answerability answerability = new Answerability();

    public SearchService(SearchIndex index, EmbeddingService embeddings, QueryExpander expander,
            CrossEncoderReranker reranker, QueryLogRepository queryLog, KbMetrics metrics,
            KbProperties properties) {
        this.index = index;
        this.embeddings = embeddings;
        this.expander = expander;
        this.reranker = reranker;
        this.queryLog = queryLog;
        this.metrics = metrics;
        this.properties = properties;
    }

    public SearchResult search(SearchRequest original) {
        // auto is a caller-facing convenience, not an index mode: an exact
        // identifier wants BM25 (the identifier field is what makes it exact),
        // a natural-language question wants the hybrid branch. Resolving here
        // keeps the requested value in the response and the resolved one in
        // retrieval.
        SearchRequest request = resolveAutoMode(original);
        long start = System.nanoTime();
        String expanded = request.expand()
                ? expander.expand(request.query(), request.product())
                : request.query();
        SearchRequest effective = expanded.equals(request.query())
                ? request
                : new SearchRequest(expanded, request.topK(), request.mode(), request.product(),
                        request.lang(), request.licenseTag(), request.maxSnippetTokens(),
                        request.offset(), request.version(), request.expand());
        SearchOutcome outcome;
        try {
            float[] queryVector = needsVector(request.mode())
                    ? embeddings.queryVector(effective.query()).orElse(null)
                    : null;
            outcome = index.search(effective, queryVector);
            if ("hybrid".equals(outcome.mode())) {
                outcome = new SearchOutcome(
                        reranker.rerank(effective.query(), request.product(), outcome.hits()),
                        outcome.totalMatches(), outcome.candidateMatches(), outcome.mode(),
                        outcome.evidence());
            }
        } catch (IOException e) {
            metrics.search(request.mode(), "error", System.nanoTime() - start, 0);
            if (e.getCause() instanceof org.apache.lucene.queryparser.classic.ParseException) {
                throw new SearchException(SearchException.INVALID_QUERY,
                        "The query could not be parsed as a search expression.", e);
            }
            throw new SearchException(SearchException.BACKEND_ERROR,
                    "Search backend error: " + e.getMessage(), e);
        }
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
        // The verdict is a property of the page the caller receives. Only the
        // first page can reuse the full-text evidence (which always describes
        // ranked hits 1-5); deeper pages fall back to their own snippets.
        SearchOutcome.Evidence evidence = from == 0 ? outcome.evidence() : null;
        Answerability.Verdict verdict;
        if (page.isEmpty() && !ranked.isEmpty()) {
            // The query has hits, but this offset is past the last one. That is
            // not an answerability problem: say so instead of blaming filters.
            verdict = Answerability.offsetExhausted();
        } else {
            String topHit = evidence == null ? null : evidence.topHit();
            String window = evidence == null ? null : evidence.window();
            TermStats stats = termStats(request.query(), effective.query());
            if (properties.getSearch().isAnswerabilityV2() && stats.available()) {
                verdict = answerability.evaluateRanked(request.query(), page, topHit, window, stats);
            } else {
                verdict = answerability.evaluate(request.query(), page, topHit, window);
            }
            // German questions are expanded to English before retrieval. When
            // the expansion produced new terms, score them too and keep the
            // better supported verdict: the evidence is English, the question
            // is not.
            if (!expanded.equals(request.query())) {
                double expandedThreshold = ZeroHitDiagnosis.looksGerman(request.query())
                        ? Answerability.DEFAULT_THRESHOLD_GERMAN
                        : answerability.threshold();
                Answerability.Verdict expandedVerdict = properties.getSearch().isAnswerabilityV2()
                        && stats.available()
                                ? answerability.evaluateRanked(effective.query(), page, topHit,
                                        window, expandedThreshold, stats)
                                : answerability.evaluate(effective.query(), page, topHit, window,
                                        expandedThreshold);
                if (expandedVerdict.confidence() > verdict.confidence()) {
                    verdict = expandedVerdict;
                }
            }
        }
        long elapsedNanos = System.nanoTime() - start;
        long latencyMs = elapsedNanos / 1_000_000;
        metrics.search(outcome.mode(), "ok", elapsedNanos, returned);
        Long topDocId = page.isEmpty() ? null : page.get(0).docId();
        try {
            queryLog.log(request.query(), outcome.mode(), topDocId, returned, (int) latencyMs);
        } catch (RuntimeException e) {
            log.warn("Could not write query log: {}", e.getMessage());
        }
        return new SearchResult(
                request.query(),
                effective.query(),
                page,
                outcome.totalMatches(),
                returned,
                truncated,
                request.offset(),
                outcome.mode(),
                Instant.now(),
                outcome.candidateMatches(),
                verdict.confidence(),
                verdict.answerable(),
                verdict.reason());
    }

    /**
     * {@code auto} becomes {@code keyword} when the query names a technical
     * identifier (SQLCODE, message id, EXEC CICS command, dotted key) and
     * {@code hybrid} otherwise. Every explicit mode is passed through untouched.
     */
    private static SearchRequest resolveAutoMode(SearchRequest request) {
        String mode = request.mode();
        if (mode == null || !MODE_AUTO.equals(mode.strip().toLowerCase(Locale.ROOT))) {
            return request;
        }
        String resolved = IdentifierExtractor.extractQuery(request.query()).isEmpty()
                ? "hybrid"
                : "keyword";
        return new SearchRequest(request.query(), request.topK(), resolved, request.product(),
                request.lang(), request.licenseTag(), request.maxSnippetTokens(), request.offset(),
                request.version(), request.expand());
    }

    private static boolean needsVector(String mode) {
        if (mode == null) {
            return false;
        }
        String normalized = mode.strip().toLowerCase(Locale.ROOT);
        return "hybrid".equals(normalized) || "vector".equals(normalized);
    }
}
