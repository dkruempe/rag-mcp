package org.example.kb.search;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import org.example.kb.domain.IndexState;
import org.example.kb.domain.SourceSummary;
import org.example.kb.index.SearchIndex;
import org.example.kb.store.ChunkRepository;
import org.example.kb.store.DocumentRepository;
import org.example.kb.store.IndexStateRepository;
import org.example.kb.store.QueryLogRepository;
import org.example.kb.store.SourceRepository;
import org.springframework.stereotype.Service;

@Service
public class StatsService {

    private final DocumentRepository documents;
    private final ChunkRepository chunks;
    private final SourceRepository sources;
    private final IndexStateRepository indexState;
    private final QueryLogRepository queryLog;
    private final SearchIndex index;

    public StatsService(DocumentRepository documents, ChunkRepository chunks, SourceRepository sources,
            IndexStateRepository indexState, QueryLogRepository queryLog, SearchIndex index) {
        this.documents = documents;
        this.chunks = chunks;
        this.sources = sources;
        this.indexState = indexState;
        this.queryLog = queryLog;
        this.index = index;
    }

    public KbStats stats() {
        IndexState state = indexState.load();
        long indexedChunks;
        try {
            indexedChunks = index.stats().chunkCount();
        } catch (IOException e) {
            indexedChunks = -1;
        }
        return new KbStats(
                documents.count(),
                chunks.count(),
                indexedChunks,
                state.derbyRev(),
                state.luceneGen(),
                state.updatedAt(),
                Instant.now(),
                queryLog.count(),
                sources.findAllSummaries());
    }

    public record KbStats(
            long documents,
            long chunks,
            long indexedChunks,
            long derbyRev,
            long luceneGen,
            Instant indexedAt,
            Instant retrievedAt,
            long queryCount,
            List<SourceSummary> sources) {
    }
}
