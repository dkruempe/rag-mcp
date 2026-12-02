package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.index.SearchIndex;
import io.github.dkruempe.kb.index.SearchOutcome;
import io.github.dkruempe.kb.ops.KbMetrics;
import io.github.dkruempe.kb.rerank.CrossEncoderModel;
import io.github.dkruempe.kb.rerank.CrossEncoderReranker;
import io.github.dkruempe.kb.rerank.PassageReranker;
import io.github.dkruempe.kb.store.ChunkRepository;
import io.github.dkruempe.kb.store.QueryLogRepository;
import org.junit.jupiter.api.Test;

class PassageRerankSearchTest {

    private final SearchIndex index = mock(SearchIndex.class);
    private final ChunkRepository chunks = mock(ChunkRepository.class);
    private final CrossEncoderModel model = mock(CrossEncoderModel.class);

    @Test
    void disabledFlagLeavesTheRetrievalOrderUntouched() throws Exception {
        List<SearchHit> hits = List.of(hit(1L, "first snippet"), hit(2L, "second snippet"));
        stubIndex(hits);
        PassageReranker passageReranker = mock(PassageReranker.class);
        KbProperties properties = new KbProperties();
        // Default is off; the mock must never be asked to rerank.
        SearchService service = service(properties, passageReranker);

        SearchResult result = service.search(hybridRequest(null));

        verify(passageReranker, never()).rerank(anyString(), anyList(), anyInt());
        assertThat(result.hits()).containsExactlyElementsOf(hits);
        assertThat(result.hits()).extracting(SearchHit::snippet)
                .containsExactly("first snippet", "second snippet");
    }

    @Test
    void enabledFlagOrdersByPassageScoreAndUsesTheBestPassageAsSnippet() throws Exception {
        List<SearchHit> hits = List.of(hit(1L, "first snippet"), hit(2L, "second snippet"));
        stubIndex(hits);
        when(chunks.findById(1L)).thenReturn(Optional.of(chunk(1L,
                "Filler one. Filler two. Filler three. Answer alpha.")));
        when(chunks.findById(2L)).thenReturn(Optional.of(chunk(2L, "Answer beta.")));
        when(model.available()).thenReturn(true);
        when(model.score(eq("alpha question"), anyList())).thenAnswer(invocation -> {
            List<String> passages = invocation.getArgument(1);
            return passages.stream()
                    .mapToDouble(passage -> passage.contains("beta") ? 5.0
                            : passage.contains("alpha") ? 0.2 : 0.1)
                    .toArray();
        });
        KbProperties properties = enabledProperties();
        SearchService service = service(properties, new PassageReranker(chunks, model, properties));

        SearchResult result = service.search(hybridRequest(null));

        assertThat(result.hits()).extracting(SearchHit::chunkId).containsExactly(2L, 1L);
        assertThat(result.hits().get(0).snippet()).isEqualTo("Answer beta.");
        assertThat(result.hits().get(0).score()).isGreaterThan(0.9);
        assertThat(result.hits().get(1).snippet()).isEqualTo("Answer alpha.");
        verify(model).score(eq("alpha question"), anyList());
    }

    @Test
    void prefilterKeepsOnlyTheConfiguredPassagesPerChunk() throws Exception {
        List<SearchHit> hits = List.of(hit(1L, "first snippet"));
        stubIndex(hits);
        when(chunks.findById(1L)).thenReturn(Optional.of(chunk(1L,
                "Filler a. Filler b. Filler c. Filler d. Filler e. Filler f. Answer alpha.")));
        when(model.available()).thenReturn(true);
        List<List<String>> calls = new ArrayList<>();
        when(model.score(eq("alpha question"), anyList())).thenAnswer(invocation -> {
            List<String> passages = invocation.getArgument(1);
            calls.add(new ArrayList<>(passages));
            return passages.stream().mapToDouble(passage -> 0.5).toArray();
        });
        KbProperties properties = enabledProperties();
        SearchService service = service(properties, new PassageReranker(chunks, model, properties));

        service.search(hybridRequest(null));

        // Three split passages, two survive the lexical prefilter; the answer
        // passage scores highest and comes first.
        assertThat(calls).hasSize(1);
        assertThat(calls.get(0)).hasSize(2);
        assertThat(calls.get(0).get(0)).contains("Answer alpha.");
    }

    @Test
    void missingModelKeepsTheOriginalOrder() throws Exception {
        List<SearchHit> hits = List.of(hit(1L, "first snippet"), hit(2L, "second snippet"));
        stubIndex(hits);
        when(model.available()).thenReturn(false);
        KbProperties properties = enabledProperties();
        SearchService service = service(properties, new PassageReranker(chunks, model, properties));

        SearchResult result = service.search(hybridRequest(null));

        assertThat(result.hits()).containsExactlyElementsOf(hits);
        verify(model, never()).score(anyString(), anyList());
    }

    @Test
    void confidentRetrievalSkipsTheCascade() throws Exception {
        // Scores 0.9 and 0.8 give a relative margin of 0.111 > 0.05.
        List<SearchHit> hits = List.of(hit(1L, "first snippet"), hit(2L, "second snippet"));
        stubIndex(hits);
        when(model.available()).thenReturn(true);
        KbProperties properties = enabledProperties();
        properties.getSearch().getPassageRerank().setTriggerMargin(0.05);
        SearchService service = service(properties, new PassageReranker(chunks, model, properties));

        SearchResult result = service.search(hybridRequest(null));

        assertThat(result.hits()).containsExactlyElementsOf(hits);
        verify(model, never()).score(anyString(), anyList());
    }

    @Test
    void productFilterSkipsUnconfiguredProducts() throws Exception {
        List<SearchHit> hits = List.of(hit(1L, "first snippet"), hit(2L, "second snippet"));
        stubIndex(hits);
        when(model.available()).thenReturn(true);
        KbProperties properties = enabledProperties();
        properties.getSearch().getPassageRerank().setProducts(List.of("db2"));
        SearchService service = service(properties, new PassageReranker(chunks, model, properties));

        SearchResult result = service.search(hybridRequest("cics"));

        assertThat(result.hits()).containsExactlyElementsOf(hits);
        verify(model, never()).score(anyString(), anyList());
    }

    private SearchService service(KbProperties properties, PassageReranker passageReranker) {
        QueryExpander expander = mock(QueryExpander.class);
        when(expander.expand(anyString(), any())).thenAnswer(
                invocation -> invocation.getArgument(0));
        CrossEncoderReranker reranker = mock(CrossEncoderReranker.class);
        when(reranker.rerank(anyString(), any(), anyList())).thenAnswer(
                invocation -> invocation.getArgument(2));
        return new SearchService(index, mock(EmbeddingService.class), expander, reranker,
                passageReranker, mock(QueryLogRepository.class), mock(KbMetrics.class),
                properties);
    }

    private void stubIndex(List<SearchHit> hits) throws Exception {
        when(index.search(any(SearchRequest.class), any())).thenReturn(
                new SearchOutcome(hits, hits.size(), hits.size(), "hybrid"));
    }

    private static KbProperties enabledProperties() {
        KbProperties properties = new KbProperties();
        properties.getSearch().getPassageRerank().setEnabled(true);
        return properties;
    }

    private static SearchRequest hybridRequest(String product) {
        return new SearchRequest("alpha question", 5, "hybrid", product, null, null, 200);
    }

    private static SearchHit hit(long chunkId, String snippet) {
        return new SearchHit(chunkId, chunkId * 10, "Documentation", "uri", "db2", "11.5",
                "PUBLIC_WEB", "APACHE2", "en", "Manual > Documentation", 1.0 - chunkId / 10.0,
                snippet, 1, 2);
    }

    private static ChunkRecord chunk(long id, String text) {
        return new ChunkRecord(id, id * 10, null, 1, text, 10, "hash-" + id, ChunkKind.PROSE,
                1, 2);
    }
}
