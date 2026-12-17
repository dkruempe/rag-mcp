package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import java.util.Optional;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchRequest;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.search.QueryExpander;
import io.github.dkruempe.kb.search.SearchService;
import org.junit.jupiter.api.Test;

class LoadTestRunnerTest {

    private static final int WARMUP_QUERIES = 5;
    private static final int MEASURED_SEARCHES = 2;

    @Test
    void keywordModeNeverPreEmbedsAndNeverWritesQueryLogOrMetrics() throws Exception {
        Fixture fixture = fixture("keyword");
        when(fixture.embeddings.available()).thenReturn(true);

        LoadTestReport report = fixture.runner.run();

        assertThat(report.errors()).isZero();
        assertThat(report.samples()).hasSize(MEASURED_SEARCHES);
        verify(fixture.embeddings, never()).queryVector(anyString());
        verifyNoInteractions(fixture.expander);
        verify(fixture.searchService, times(WARMUP_QUERIES + MEASURED_SEARCHES))
                .search(any(SearchRequest.class), isNull(), eq(false), eq(false));
        verifyNoMoreInteractions(fixture.searchService);
    }

    @Test
    void autoModeSkipsPreEmbeddingBecauseItMayResolveToKeyword() throws Exception {
        Fixture fixture = fixture("auto");
        when(fixture.embeddings.available()).thenReturn(true);

        fixture.runner.run();

        verify(fixture.embeddings, never()).queryVector(anyString());
        verifyNoInteractions(fixture.expander);
        verify(fixture.searchService, times(WARMUP_QUERIES + MEASURED_SEARCHES))
                .search(any(SearchRequest.class), isNull(), eq(false), eq(false));
    }

    @Test
    void hybridModePreEmbedsMeasuredCallsAndStillSuppressesLoggingAndMetrics() throws Exception {
        Fixture fixture = fixture("hybrid");
        when(fixture.embeddings.available()).thenReturn(true);
        when(fixture.embeddings.queryVector(anyString()))
                .thenReturn(Optional.of(new float[] {1.0f}));
        when(fixture.expander.expand(anyString(), any()))
                .thenAnswer(invocation -> invocation.getArgument(0));

        LoadTestReport report = fixture.runner.run();

        assertThat(report.errors()).isZero();
        assertThat(report.samples()).hasSize(MEASURED_SEARCHES);
        verify(fixture.embeddings, times(MEASURED_SEARCHES)).queryVector(anyString());
        verify(fixture.searchService, times(WARMUP_QUERIES + MEASURED_SEARCHES))
                .search(any(SearchRequest.class), isNull(), eq(false), eq(false));
        verifyNoMoreInteractions(fixture.searchService);
    }

    private static Fixture fixture(String mode) {
        KbProperties properties = new KbProperties();
        properties.getLoad().setClients(1);
        properties.getLoad().setQueries(MEASURED_SEARCHES);
        properties.getLoad().setMode(mode);
        SearchService searchService = mock(SearchService.class);
        EmbeddingService embeddings = mock(EmbeddingService.class);
        QueryExpander expander = mock(QueryExpander.class);
        LoadTestRunner runner = new LoadTestRunner(searchService, embeddings, expander,
                properties);
        return new Fixture(runner, searchService, embeddings, expander);
    }

    private record Fixture(LoadTestRunner runner, SearchService searchService,
            EmbeddingService embeddings, QueryExpander expander) {
    }
}
