package org.example.kb.config;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import org.example.kb.embed.EmbeddingService;
import org.junit.jupiter.api.Test;

class EmbeddingWarmupTest {

    private final EmbeddingService embeddings = mock(EmbeddingService.class);

    @Test
    void warmsTheModelAsynchronouslyWhenAvailable() {
        when(embeddings.available()).thenReturn(true);

        new EmbeddingWarmup(embeddings).warmUpAsync();

        verify(embeddings, timeout(2000)).queryVector("warmup");
    }

    @Test
    void doesNothingWhenTheModelIsMissing() {
        when(embeddings.available()).thenReturn(false);

        new EmbeddingWarmup(embeddings).warmUpAsync();

        verify(embeddings, never()).queryVector("warmup");
    }
}
