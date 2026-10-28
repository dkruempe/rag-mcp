package org.example.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.nio.file.Path;
import java.util.List;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.IndexedChunk;
import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchRequest;
import org.example.kb.domain.SearchResult;
import org.example.kb.embed.EmbeddingService;
import org.example.kb.index.LuceneSearchIndex;
import org.example.kb.index.SearchIndex;
import org.example.kb.index.SearchOutcome;
import org.example.kb.ops.KbMetrics;
import org.example.kb.rerank.CrossEncoderReranker;
import org.example.kb.store.QueryLogRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.mockito.ArgumentCaptor;

class SearchServiceTest {

    private static final int DIM = 3;

    @TempDir
    Path tempDir;

    @Test
    void paginatesRankedHitsAndReportsTruncation() throws Exception {
        LuceneSearchIndex index = new LuceneSearchIndex(properties());
        try (index) {
            index.indexChunks(List.of(
                    chunk(10L, 1L, "alpha one", 1, 2),
                    chunk(11L, 2L, "alpha two", 3, 4),
                    chunk(12L, 3L, "alpha three", 5, 6),
                    chunk(13L, 4L, "alpha four", 7, 8),
                    chunk(14L, 5L, "alpha five", 9, 10)));
            index.commitAndRefresh();
            SearchService service = service(index);

            SearchResult first = service.search(request("alpha", 2, 0, null));
            SearchResult second = service.search(request("alpha", 2, 2, null));

            assertThat(first.hits()).extracting(SearchHit::chunkId).hasSize(2);
            assertThat(first.returned()).isEqualTo(2);
            assertThat(first.offset()).isZero();
            assertThat(first.truncated()).isTrue();

            assertThat(second.hits()).extracting(SearchHit::chunkId).hasSize(2);
            assertThat(second.returned()).isEqualTo(2);
            assertThat(second.offset()).isEqualTo(2);
            assertThat(second.truncated()).isTrue();

            List<Long> firstPage = first.hits().stream().map(SearchHit::chunkId).toList();
            List<Long> secondPage = second.hits().stream().map(SearchHit::chunkId).toList();
            assertThat(firstPage).doesNotContainAnyElementsOf(secondPage);

            SearchResult last = service.search(request("alpha", 2, 4, null));
            assertThat(last.hits()).extracting(SearchHit::chunkId).hasSize(1);
            assertThat(last.truncated()).isFalse();
        }
    }

    @Test
    void keepsOffsetAndVersionWhenBuildingTheExpandedRequest() throws Exception {
        SearchIndex index = mock(SearchIndex.class);
        QueryExpander expander = mock(QueryExpander.class);
        when(expander.expand(anyString(), any())).thenReturn("lock table");
        when(index.search(any(SearchRequest.class), any())).thenReturn(new SearchOutcome(
                List.of(hit(101L, 42L, 1, 2)), 1, "keyword"));
        SearchService service = service(index, expander);

        SearchResult result = service.search(request("lock", 5, 3, "11.5"));

        ArgumentCaptor<SearchRequest> captured = ArgumentCaptor.forClass(SearchRequest.class);
        verify(index).search(captured.capture(), any());
        SearchRequest effective = captured.getValue();
        assertThat(effective.query()).isEqualTo("lock table");
        assertThat(effective.offset()).isEqualTo(3);
        assertThat(effective.version()).isEqualTo("11.5");
        assertThat(effective.retrievalSize()).isEqualTo(8);

        assertThat(result.hits()).isEmpty();
        assertThat(result.offset()).isEqualTo(3);
        assertThat(result.totalMatches()).isEqualTo(1);
        // Offset past the only hit: no page left, so nothing is truncated.
        assertThat(result.truncated()).isFalse();
    }

    private SearchService service(LuceneSearchIndex index) {
        return service(index, expander());
    }

    private SearchService service(SearchIndex index, QueryExpander expander) {
        return new SearchService(index, mock(EmbeddingService.class), expander,
                mock(CrossEncoderReranker.class), mock(QueryLogRepository.class),
                mock(KbMetrics.class));
    }

    private static QueryExpander expander() {
        QueryExpander expander = mock(QueryExpander.class);
        when(expander.expand(anyString(), any())).thenAnswer(
                invocation -> invocation.getArgument(0));
        return expander;
    }

    private static SearchRequest request(String query, int topK, int offset, String version) {
        return new SearchRequest(query, topK, "keyword", null, null, null, 200, offset, version);
    }

    private KbProperties properties() {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene").toString());
        properties.getIndex().setCommitIntervalDocs(100);
        properties.getSearch().setBm25TopK(50);
        properties.getSearch().setVectorTopK(50);
        properties.getSearch().setMmrLambda(0.7);
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getEmbedding().setDim(DIM);
        return properties;
    }

    private static IndexedChunk chunk(long chunkId, long docId, String body, int lineStart,
            int lineEnd) {
        return new IndexedChunk(chunkId, "hash-" + chunkId, docId,
                "https://example.test/" + docId, body, "Manual > " + body, body, "demo", "1.0",
                "PUBLIC_WEB", "APACHE2", "en", 0, lineStart, lineEnd, null);
    }

    private static SearchHit hit(long chunkId, long docId, int lineStart, int lineEnd) {
        return new SearchHit(chunkId, docId, "Title", "uri", "demo", "1.0", "PUBLIC_WEB",
                "APACHE2", "en", "Manual > Title", 1.0, "snippet", lineStart, lineEnd);
    }
}
