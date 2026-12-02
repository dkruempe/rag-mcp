package io.github.dkruempe.kb.embed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.index.LuceneSearchIndex;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.rerank.CrossEncoderReranker;
import io.github.dkruempe.kb.rerank.PassageReranker;
import io.github.dkruempe.kb.search.QueryExpander;
import io.github.dkruempe.kb.search.SearchService;
import io.github.dkruempe.kb.store.EmbeddingRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EmbeddingServiceQueryCacheTest {

    @TempDir
    Path tempDir;

    @Test
    void repeatedQueryEmbedsOnceAndReturnsEqualVectors() {
        RecordingModel model = new RecordingModel();
        EmbeddingService service = service(model, 8);

        float[] first = service.queryVector("lock table").orElseThrow();
        float[] second = service.queryVector("lock table").orElseThrow();

        assertThat(second).containsExactly(first);
        assertThat(model.queryCalls).hasValue(1);
        assertThat(service.queryCacheStats())
                .isEqualTo(new EmbeddingService.QueryCacheStats(1, 1, 1, 8));
    }

    @Test
    void differentQueryEmbedsAgainAndLruEvictsTheOldestEntry() {
        RecordingModel model = new RecordingModel();
        EmbeddingService service = service(model, 2);

        service.queryVector("a").orElseThrow();
        service.queryVector("b").orElseThrow();
        service.queryVector("a").orElseThrow(); // hit, refreshes "a"
        service.queryVector("c").orElseThrow(); // evicts "b", keeps "a" + "c"
        assertThat(model.queryCalls).hasValue(3);

        service.queryVector("b").orElseThrow(); // miss again after eviction
        service.queryVector("c").orElseThrow(); // hit, still resident

        assertThat(model.queryCalls).hasValue(4);
        assertThat(service.queryCacheStats())
                .isEqualTo(new EmbeddingService.QueryCacheStats(2, 4, 2, 2));
    }

    @Test
    void zeroCapacityDisablesTheCache() {
        RecordingModel model = new RecordingModel();
        EmbeddingService service = service(model, 0);

        service.queryVector("same").orElseThrow();
        service.queryVector("same").orElseThrow();

        assertThat(model.queryCalls).hasValue(2);
        assertThat(service.queryCacheStats())
                .isEqualTo(new EmbeddingService.QueryCacheStats(0, 0, 0, 0));
    }

    @Test
    void readsCacheCapacityFromKbProperties() {
        KbProperties properties = new KbProperties();
        assertThat(properties.getSearch().getQueryCacheSize()).isEqualTo(256);

        RecordingModel model = new RecordingModel();
        properties.getSearch().setQueryCacheSize(0);
        EmbeddingService service = new EmbeddingService(model,
                mock(EmbeddingRepository.class), properties);

        service.queryVector("same").orElseThrow();
        service.queryVector("same").orElseThrow();

        assertThat(model.queryCalls).hasValue(2);
        assertThat(service.queryCacheStats().capacity()).isZero();
    }

    @Test
    void keyDistinguishesModelIdAndDimension() {
        RecordingModel model = new RecordingModel();
        EmbeddingService service = service(model, 8);

        service.queryVector("same").orElseThrow();
        service.queryVector("same").orElseThrow();

        model.setModelId("other-model");
        service.queryVector("same").orElseThrow();
        service.queryVector("same").orElseThrow();

        model.setDimension(4);
        service.queryVector("same").orElseThrow();
        service.queryVector("same").orElseThrow();

        assertThat(model.queryCalls).hasValue(3);
        assertThat(service.queryCacheStats())
                .isEqualTo(new EmbeddingService.QueryCacheStats(3, 3, 3, 8));
    }

    @Test
    void doesNotCacheFailuresOrEmptyVectors() {
        RecordingModel model = new RecordingModel();
        EmbeddingService service = service(model, 8);

        assertThat(service.queryVector("fail")).isEmpty();
        assertThat(service.queryVector("fail")).isEmpty();
        assertThat(service.queryVector("empty")).isEmpty();
        assertThat(service.queryVector("empty")).isEmpty();

        assertThat(model.queryCalls).hasValue(4);
        assertThat(service.queryCacheStats())
                .isEqualTo(new EmbeddingService.QueryCacheStats(0, 4, 0, 8));
    }

    @Test
    void concurrentQueriesDoNotCorruptTheCache() throws Exception {
        RecordingModel model = new RecordingModel();
        int capacity = 16;
        EmbeddingService service = service(model, capacity);
        int workers = 6;
        int iterations = 200;

        try (ExecutorService executor = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<?>> futures = new ArrayList<>();
            for (int worker = 0; worker < workers; worker++) {
                futures.add(executor.submit(() -> {
                    for (int i = 0; i < iterations; i++) {
                        String query = "query-" + (i % 64);
                        float[] vector = service.queryVector(query).orElseThrow();
                        float[] expected = expectedVector(query, 3);
                        assertThat(vector).containsExactly(expected);
                    }
                }));
            }
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        }

        EmbeddingService.QueryCacheStats stats = service.queryCacheStats();
        assertThat(stats.capacity()).isEqualTo(capacity);
        assertThat(stats.size()).isLessThanOrEqualTo(capacity);
        assertThat(stats.hits() + stats.misses()).isEqualTo((long) workers * iterations);
        assertThat(model.queryCalls.get()).isBetween(64, workers * iterations);
    }

    @Test
    void cachedQueryVectorProducesIdenticalHybridRanking() throws Exception {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene").toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setMmrLambda(0.7);
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getEmbedding().setDim(3);

        try (LuceneSearchIndex index = new LuceneSearchIndex(properties)) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "LOCK TABLE", "Manual > LOCK TABLE",
                            "LOCK TABLE acquires an exclusive lock", new float[] {1f, 0f, 0f}),
                    chunk(11L, 2L, "Table lock", "Manual > Locking",
                            "another page about locking tables", new float[] {0f, 1f, 0f}),
                    chunk(12L, 3L, "Email", "Manual > Email",
                            "configure the mail sender", new float[] {0f, 0f, 1f})));
            index.commitAndRefresh();

            RecordingModel model = new RecordingModel();
            EmbeddingService embeddings = service(model, 4);
            SearchService search = searchService(index, embeddings);
            SearchRequest request = new SearchRequest("lock table", 5, "hybrid", "db2-luw",
                    null, null, 200);

            SearchResult first = search.search(request);
            SearchResult second = search.search(request);

            assertThat(model.queryCalls).hasValue(1);
            assertThat(second.mode()).isEqualTo("hybrid");
            assertThat(second.hits()).extracting(SearchHit::chunkId)
                    .containsExactlyElementsOf(first.hits().stream()
                            .map(SearchHit::chunkId).toList());
            assertThat(second.hits()).extracting(SearchHit::score)
                    .containsExactlyElementsOf(first.hits().stream()
                            .map(SearchHit::score).toList());
            assertThat(embeddings.queryCacheStats().hits()).isEqualTo(1);
        }
    }

    private static EmbeddingService service(RecordingModel model, int capacity) {
        return new EmbeddingService(model, mock(EmbeddingRepository.class), false, capacity);
    }

    private static SearchService searchService(LuceneSearchIndex index,
            EmbeddingService embeddings) {
        QueryExpander expander = mock(QueryExpander.class);
        when(expander.expand(anyString(), any())).thenAnswer(
                invocation -> invocation.getArgument(0));
        CrossEncoderReranker reranker = mock(CrossEncoderReranker.class);
        when(reranker.rerank(anyString(), any(), anyList())).thenAnswer(
                invocation -> invocation.getArgument(2));
        KbProperties properties = new KbProperties();
        // This test targets the embedding query cache; keep the result cache
        // out of the path so the second search still reaches queryVector().
        properties.getSearch().setResultCacheSize(0);
        return new SearchService(index, embeddings, expander, reranker,
                mock(PassageReranker.class), mock(QueryLogRepository.class),
                mock(KbMetrics.class), properties);
    }

    private static IndexedChunk chunk(long chunkId, long docId, String title, String heading,
            String body, float[] vector) {
        return new IndexedChunk(chunkId, "hash-" + chunkId, docId,
                "https://example.test/" + docId, title, heading, body, "db2-luw", "11.5",
                "PUBLIC_WEB", "APACHE2", "en", 0, 1, 2, vector);
    }

    private static float[] expectedVector(String query, int dimension) {
        float[] vector = new float[dimension];
        vector[Math.floorMod(query.hashCode(), dimension)] = 1f;
        return vector;
    }

    private static final class RecordingModel implements EmbeddingModel {

        private volatile String modelId = "fake-e5";
        private volatile int dimension = 3;
        private final boolean available = true;
        private final AtomicInteger queryCalls = new AtomicInteger();

        @Override
        public String modelId() {
            return modelId;
        }

        void setModelId(String modelId) {
            this.modelId = modelId;
        }

        @Override
        public int dimension() {
            return dimension;
        }

        void setDimension(int dimension) {
            this.dimension = dimension;
        }

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public float[] embedQuery(String text) {
            queryCalls.incrementAndGet();
            if ("fail".equals(text)) {
                throw new IllegalStateException("model exploded");
            }
            if ("empty".equals(text)) {
                return new float[0];
            }
            return expectedVector(text, dimension);
        }

        @Override
        public List<float[]> embedPassages(List<String> texts) {
            return texts.stream().map(text -> expectedVector(text, dimension)).toList();
        }

        @Override
        public void close() {
        }
    }
}
