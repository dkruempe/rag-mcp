package org.example.kb.search;

import java.io.IOException;
import java.time.Instant;
import java.util.Locale;

import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.index.SearchIndex;
import org.example.kb.index.SearchOutcome;
import org.example.kb.store.QueryLogRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    private final SearchIndex index;
    private final EmbeddingService embeddings;
    private final QueryLogRepository queryLog;

    public SearchService(SearchIndex index, EmbeddingService embeddings, QueryLogRepository queryLog) {
        this.index = index;
        this.embeddings = embeddings;
        this.queryLog = queryLog;
    }

    public SearchResult search(SearchRequest request) {
        long start = System.nanoTime();
        SearchOutcome outcome;
        try {
            float[] queryVector = needsVector(request.mode())
                    ? embeddings.queryVector(request.query()).orElse(null)
                    : null;
            outcome = index.search(request, queryVector);
        } catch (IOException e) {
            throw new SearchException("Search failed: " + e.getMessage(), e);
        }
        long latencyMs = (System.nanoTime() - start) / 1_000_000;
        Long topDocId = outcome.hits().isEmpty() ? null : outcome.hits().get(0).docId();
        try {
            queryLog.log(request.query(), outcome.mode(), topDocId, outcome.hits().size(), (int) latencyMs);
        } catch (RuntimeException e) {
            log.warn("Could not write query log: {}", e.getMessage());
        }
        return new SearchResult(
                request.query(),
                outcome.hits(),
                outcome.totalMatches(),
                outcome.hits().size(),
                outcome.totalMatches() > outcome.hits().size(),
                outcome.mode(),
                Instant.now());
    }

    private static boolean needsVector(String mode) {
        if (mode == null) {
            return false;
        }
        String normalized = mode.strip().toLowerCase(Locale.ROOT);
        return "hybrid".equals(normalized) || "vector".equals(normalized);
    }
}
