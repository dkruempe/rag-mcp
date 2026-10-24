package org.example.kb.config;

import org.example.kb.embed.EmbeddingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Loads the ONNX embedding model in the background once the serve process is
 * ready. The first hybrid query then does not pay the ~5 s model load; the
 * warmup itself is excluded from search latency and never blocks startup.
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "kb.embedding", name = "enabled", havingValue = "true",
        matchIfMissing = true)
public class EmbeddingWarmup {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingWarmup.class);

    private final EmbeddingService embeddings;

    public EmbeddingWarmup(EmbeddingService embeddings) {
        this.embeddings = embeddings;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void warmUpAsync() {
        if (!embeddings.available()) {
            return;
        }
        Thread.ofPlatform().name("kb-embedding-warmup").start(() -> {
            long start = System.nanoTime();
            try {
                embeddings.queryVector("warmup");
                long ms = (System.nanoTime() - start) / 1_000_000;
                log.info("Embedding model warmup completed in {} ms", ms);
            } catch (RuntimeException e) {
                log.warn("Embedding model warmup failed: {}", e.getMessage());
            }
        });
    }
}
