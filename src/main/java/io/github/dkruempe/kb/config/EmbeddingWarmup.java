package io.github.dkruempe.kb.config;

import jakarta.annotation.PostConstruct;

import io.github.dkruempe.kb.config.OnnxSelfTestState.Result;
import io.github.dkruempe.kb.embed.EmbeddingService;
import io.github.dkruempe.kb.rerank.CrossEncoderReranker;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.stereotype.Component;

/**
 * Loads the ONNX embedding model and tokenizer during bean initialization, so
 * the web server does not accept requests until the model is warm. Startup pays
 * the model load once; the first hybrid query is then already warm. The
 * optional cross-encoder reranker is warmed in the same phase. Can be disabled
 * with {@code kb.embedding.warmup=false}.
 */
@Component
@org.springframework.context.annotation.DependsOn("rankingProfileResolver")
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(prefix = "kb.embedding", name = "enabled", havingValue = "true",
        matchIfMissing = true)
public class EmbeddingWarmup {

    private static final Logger log = LoggerFactory.getLogger(EmbeddingWarmup.class);

    private final EmbeddingService embeddings;
    private final CrossEncoderReranker reranker;
    private final KbProperties properties;
    private final OnnxSelfTestState selfTest;
    private volatile io.github.dkruempe.kb.search.RankingProfileResolver rankingProfiles;

    public EmbeddingWarmup(EmbeddingService embeddings, CrossEncoderReranker reranker,
            KbProperties properties, OnnxSelfTestState selfTest) {
        this.embeddings = embeddings;
        this.reranker = reranker;
        this.properties = properties;
        this.selfTest = selfTest;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRankingProfiles(
            io.github.dkruempe.kb.search.RankingProfileResolver rankingProfiles) {
        this.rankingProfiles = rankingProfiles;
    }

    @PostConstruct
    public void warmUp() {
        if (!properties.getEmbedding().isWarmup()) {
            log.info("Embedding model warmup disabled (kb.embedding.warmup=false)");
            selfTest.recordEmbedding(Result.skipped("warmup disabled"));
            selfTest.recordRerank(Result.skipped("warmup disabled"));
            return;
        }
        if (!embeddings.available()) {
            selfTest.recordEmbedding(Result.skipped("embedding model unavailable"));
        } else {
            // Fixed short text, not a user query: this is the startup self-test.
            selfTest.recordEmbedding(embeddings.selfTest());
        }
        boolean profileNeedsRerank = rankingProfiles != null
                && rankingProfiles.needsRerankModel();
        boolean rerankWanted = properties.getRerank().isEnabled() || profileNeedsRerank;
        if (rerankWanted && properties.getRerank().isWarmup() && reranker.modelAvailable()) {
            selfTest.recordRerank(reranker.warmUp(
                    profileNeedsRerank && !properties.getRerank().isEnabled()));
        } else {
            selfTest.recordRerank(Result.skipped("rerank disabled, warmup disabled or model "
                    + "unavailable"));
        }
    }
}
