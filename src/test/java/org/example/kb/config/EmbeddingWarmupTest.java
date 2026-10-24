package org.example.kb.config;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.example.kb.embed.EmbeddingService;
import org.junit.jupiter.api.Test;

class EmbeddingWarmupTest {

    private final EmbeddingService embeddings = mock(EmbeddingService.class);
    private final KbProperties properties = new KbProperties();

    @Test
    void warmsTheModelSynchronouslyWhenAvailable() {
        when(embeddings.available()).thenReturn(true);

        new EmbeddingWarmup(embeddings, properties).warmUp();

        verify(embeddings, times(1)).queryVector("warmup");
    }

    @Test
    void doesNothingWhenTheModelIsMissing() {
        when(embeddings.available()).thenReturn(false);

        new EmbeddingWarmup(embeddings, properties).warmUp();

        verify(embeddings, never()).queryVector("warmup");
    }

    @Test
    void doesNothingWhenWarmupIsDisabled() {
        when(embeddings.available()).thenReturn(true);
        properties.getEmbedding().setWarmup(false);

        new EmbeddingWarmup(embeddings, properties).warmUp();

        verify(embeddings, never()).queryVector("warmup");
    }
}
