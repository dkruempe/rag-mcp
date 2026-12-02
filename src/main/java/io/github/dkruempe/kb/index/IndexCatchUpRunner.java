package io.github.dkruempe.kb.index;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.store.ChunkRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

/**
 * In serve mode the index must be reconciled with Derby before the first query;
 * otherwise a crash between the Derby commit and the Lucene commit silently
 * hides documents until the next scheduled ingest.
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class IndexCatchUpRunner implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(IndexCatchUpRunner.class);

    private final IndexMaintenanceService maintenance;
    private final KbProperties properties;
    private final ChunkRepository chunks;
    private final EmbeddingService embeddings;

    public IndexCatchUpRunner(IndexMaintenanceService maintenance, KbProperties properties,
            ChunkRepository chunks, EmbeddingService embeddings) {
        this.maintenance = maintenance;
        this.properties = properties;
        this.chunks = chunks;
        this.embeddings = embeddings;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (!"serve".equals(properties.getMode()) && !"stdio".equals(properties.getMode())) {
            return;
        }
        try {
            int indexed = maintenance.catchUp();
            log.info("Startup index reconciliation complete ({} chunks indexed)", indexed);
            if (embeddings.available() && chunks.count() > 0 && embeddings.cachedCount() == 0) {
                log.warn("Embedding model is available but no vectors are cached; "
                        + "run --kb.mode=rebuild-index to enable hybrid search");
            }
        } catch (Exception e) {
            log.error("Startup index reconciliation failed: {}", e.getMessage(), e);
        }
    }
}
