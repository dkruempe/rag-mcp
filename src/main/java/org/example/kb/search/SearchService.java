package org.example.kb.search;

import java.io.IOException;
import java.time.Instant;
import java.util.List;
import java.util.Locale;

import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.index.SearchIndex;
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

    private final SearchIndex index;
    private final EmbeddingService embeddings;
    private final QueryExpander expander;
    private final CrossEncoderReranker reranker;
    private final QueryLogRepository queryLog;
    private final KbMetrics metrics;
    private final Answerability answerability = new Answerability();

    public SearchService(SearchIndex index, EmbeddingService embeddings, QueryExpander expander,
            CrossEncoderReranker reranker, QueryLogRepository queryLog, KbMetrics metrics) {
        this.index = index;
        this.embeddings = embeddings;
        this.expander = expander;
        this.reranker = reranker;
        this.queryLog = queryLog;
        this.metrics = metrics;
    }

    public SearchResult search(SearchRequest request) {
        long start = System.nanoTime();
        String expanded = expander.expand(request.query(), request.product());
        SearchRequest effective = expanded.equals(request.query())
                ? request
                : new SearchRequest(expanded, request.topK(), request.mode(), request.product(),
                        request.lang(), request.licenseTag(), request.maxSnippetTokens(),
                        request.offset(), request.version());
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
            throw new SearchException("Search failed: " + e.getMessage(), e);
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
        // One verdict per response. A page without hits (offset past the last
        // ranked hit) still has to be explained, so fall back to the full list.
        SearchOutcome.Evidence evidence = outcome.evidence();
        Answerability.Verdict verdict = answerability.evaluate(request.query(),
                page.isEmpty() ? ranked : page,
                evidence == null ? null : evidence.topHit(),
                evidence == null ? null : evidence.window());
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

    private static boolean needsVector(String mode) {
        if (mode == null) {
            return false;
        }
        String normalized = mode.strip().toLowerCase(Locale.ROOT);
        return "hybrid".equals(normalized) || "vector".equals(normalized);
    }
}
