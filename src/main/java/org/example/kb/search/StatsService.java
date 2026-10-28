package org.example.kb.search;

import java.io.IOException;
import java.time.Instant;
import java.util.List;

import org.example.kb.domain.IndexState;
import org.example.kb.domain.SourceSummary;
import org.example.kb.embed.EmbeddingService;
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
    private final EmbeddingService embeddings;

    public StatsService(DocumentRepository documents, ChunkRepository chunks, SourceRepository sources,
            IndexStateRepository indexState, QueryLogRepository queryLog, SearchIndex index,
            EmbeddingService embeddings) {
        this.documents = documents;
        this.chunks = chunks;
        this.sources = sources;
        this.indexState = indexState;
        this.queryLog = queryLog;
        this.index = index;
        this.embeddings = embeddings;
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
                chunks.countActive(),
                indexedChunks,
                state.derbyRev(),
                state.luceneGen(),
                state.updatedAt(),
                Instant.now(),
                queryLog.count(),
                embeddings.available() ? embeddings.cachedCount() : 0,
                embeddings.modelId(),
                embeddings.available(),
                documents.attachVersions(sources.findAllSummaries()));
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
            long embeddedChunks,
            String embeddingModel,
            boolean embeddingAvailable,
            List<SourceSummary> sources) {
    }
}
