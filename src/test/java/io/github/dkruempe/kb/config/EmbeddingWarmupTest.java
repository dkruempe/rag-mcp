package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.rerank.CrossEncoderReranker;
import org.junit.jupiter.api.Test;

class EmbeddingWarmupTest {

    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final CrossEncoderReranker reranker = mock(CrossEncoderReranker.class);
    private final KbProperties properties = new KbProperties();
    private final OnnxSelfTestState selfTest = new OnnxSelfTestState();

    @Test
    void runsTheEmbeddingSelfTestAndRecordsTheResult() {
        when(embeddings.available()).thenReturn(true);
        when(embeddings.selfTest()).thenReturn(OnnxSelfTestState.Result.passed(5L));
        when(reranker.available()).thenReturn(false);

        new EmbeddingWarmup(embeddings, reranker, properties, selfTest).warmUp();

        verify(embeddings, times(1)).selfTest();
        assertThat(selfTest.embedding().status()).isEqualTo(OnnxSelfTestState.PASSED);
        verify(reranker, never()).warmUp();
        assertThat(selfTest.rerank().status()).isEqualTo(OnnxSelfTestState.SKIPPED);
    }

    @Test
    void recordsAFailedEmbeddingSelfTestWithoutFailingStartup() {
        when(embeddings.available()).thenReturn(true);
        when(embeddings.selfTest()).thenReturn(
                OnnxSelfTestState.Result.failed("Cannot load embedding model", 9L));

        new EmbeddingWarmup(embeddings, reranker, properties, selfTest).warmUp();

        assertThat(selfTest.embedding().status()).isEqualTo(OnnxSelfTestState.FAILED);
        assertThat(selfTest.embedding().detail()).isEqualTo("Cannot load embedding model");
    }

    @Test
    void warmsTheRerankerWhenAvailable() {
        when(embeddings.available()).thenReturn(true);
        when(embeddings.selfTest()).thenReturn(OnnxSelfTestState.Result.passed(2L));
        when(reranker.available()).thenReturn(true);
        when(reranker.modelAvailable()).thenReturn(true);
        when(reranker.warmUp(false)).thenReturn(OnnxSelfTestState.Result.passed(3L));
        properties.getRerank().setEnabled(true);

        new EmbeddingWarmup(embeddings, reranker, properties, selfTest).warmUp();

        verify(reranker, times(1)).warmUp(false);
        assertThat(selfTest.rerank().status()).isEqualTo(OnnxSelfTestState.PASSED);
    }

    @Test
    void doesNothingWhenTheModelIsMissing() {
        when(embeddings.available()).thenReturn(false);
        when(reranker.available()).thenReturn(false);

        new EmbeddingWarmup(embeddings, reranker, properties, selfTest).warmUp();

        verify(embeddings, never()).selfTest();
        verify(reranker, never()).warmUp();
        assertThat(selfTest.embedding().status()).isEqualTo(OnnxSelfTestState.SKIPPED);
    }

    @Test
    void doesNothingWhenWarmupIsDisabled() {
        when(embeddings.available()).thenReturn(true);
        when(reranker.available()).thenReturn(true);
        properties.getEmbedding().setWarmup(false);

        new EmbeddingWarmup(embeddings, reranker, properties, selfTest).warmUp();

        verify(embeddings, never()).selfTest();
        verify(reranker, never()).warmUp();
        assertThat(selfTest.embedding().status()).isEqualTo(OnnxSelfTestState.SKIPPED);
    }
}
