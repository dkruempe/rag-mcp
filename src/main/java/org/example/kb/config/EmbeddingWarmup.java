package org.example.kb.config;

import jakarta.annotation.PostConstruct;

import org.example.kb.embed.EmbeddingService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

/**
 * Loads the ONNX embedding model and tokenizer during bean initialization, so
 * the web server does not accept requests until the model is warm. Startup pays
 * the ~5 s model load once; the first hybrid query is then already warm. Can be
 * disabled with {@code kb.embedding.warmup=false}.
 */
@Component
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "kb.embedding", name = "enabled", havingValue = "true",
        matchIfMissing = true)
public class EmbeddingWarmup {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingWarmup.class);

    private final EmbeddingService embeddings;
    private final KbProperties properties;

    public EmbeddingWarmup(EmbeddingService embeddings, KbProperties properties) {
        this.embeddings = embeddings;
        this.properties = properties;
    }

    @PostConstruct
    public void warmUp() {
        if (!properties.getEmbedding().isWarmup()) {
            log.info("Embedding model warmup disabled (kb.embedding.warmup=false)");
            return;
        }
        if (!embeddings.available()) {
            return;
        }
        long start = System.nanoTime();
        try {
            embeddings.queryVector("warmup");
            long ms = (System.nanoTime() - start) / 1_000_000;
            log.info("Embedding model warmup completed in {} ms", ms);
        } catch (RuntimeException e) {
            log.warn("Embedding model warmup failed: {}", e.getMessage());
        }
    }
}
