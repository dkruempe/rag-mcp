package org.example.kb.config;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.example.kb.embed.EmbeddingService;
import org.example.kb.rerank.CrossEncoderReranker;
import org.junit.jupiter.api.Test;

class EmbeddingWarmupTest {

    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final CrossEncoderReranker reranker = mock(CrossEncoderReranker.class);
    private final KbProperties properties = new KbProperties();

    @Test
    void warmsTheModelSynchronouslyWhenAvailable() {
        when(embeddings.available()).thenReturn(true);
        when(reranker.available()).thenReturn(false);

        new EmbeddingWarmup(embeddings, reranker, properties).warmUp();

        verify(embeddings, times(1)).queryVector("warmup");
        verify(reranker, never()).warmUp();
    }

    @Test
    void warmsTheRerankerWhenAvailable() {
        when(embeddings.available()).thenReturn(true);
        when(reranker.available()).thenReturn(true);
        properties.getRerank().setEnabled(true);

        new EmbeddingWarmup(embeddings, reranker, properties).warmUp();

        verify(reranker, times(1)).warmUp();
    }

    @Test
    void doesNothingWhenTheModelIsMissing() {
        when(embeddings.available()).thenReturn(false);
        when(reranker.available()).thenReturn(false);

        new EmbeddingWarmup(embeddings, reranker, properties).warmUp();

        verify(embeddings, never()).queryVector("warmup");
        verify(reranker, never()).warmUp();
    }

    @Test
    void doesNothingWhenWarmupIsDisabled() {
        when(embeddings.available()).thenReturn(true);
        when(reranker.available()).thenReturn(true);
        properties.getEmbedding().setWarmup(false);

        new EmbeddingWarmup(embeddings, reranker, properties).warmUp();

        verify(embeddings, never()).queryVector("warmup");
        verify(reranker, never()).warmUp();
    }
}
