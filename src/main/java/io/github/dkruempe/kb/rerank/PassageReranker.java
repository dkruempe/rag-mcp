package io.github.dkruempe.kb.rerank;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.ChunkRecord;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.eval.PassageSplitter;
import io.github.dkruempe.kb.eval.PassageSplitter.Passage;
import io.github.dkruempe.kb.store.ChunkRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Passage-level rerank cascade, opt-in behind {@code
 * kb.search.passage-rerank.enabled}. The top candidate chunks are split into
 * passages, only the lexically best passages per chunk reach the cross-encoder,
 * and the chunks are ranked by their best passage.
 *
 * <p>Only the selected prefix is reordered: every field of a hit except
 * {@code score} and {@code snippet} is preserved, and hits beyond the candidate
 * window keep their retrieval order. A missing model, a score-count mismatch or
 * a scoring failure returns the input untouched, so the cascade can never fail
 * a search.
 */
@Service
public class PassageReranker {

    private static final Logger log = LoggerFactory.getLogger(PassageReranker.class);

    public static final String TRIGGER_MARGIN = "margin";
    public static final String TRIGGER_DISAGREEMENT = "disagreement";
    public static final String TRIGGER_ALWAYS = "always";
    private static final int OVERLAP_WINDOW = 5;
    private static final int DEFAULT_RANK_GAP = 5;
    private static final int DEFAULT_MIN_OVERLAP = 3;

    private final ChunkRepository chunks;
    private final CrossEncoderModel model;
    private final KbProperties.Search.PassageRerank config;

    public PassageReranker(ChunkRepository chunks, CrossEncoderModel model,
            KbProperties properties) {
        this.chunks = chunks;
        this.model = model;
        this.config = properties.getSearch().getPassageRerank();
    }

    /** False when the configured product scope does not include {@code product}. */
    public boolean appliesTo(String product) {
        return appliesToScope(product);
    }

    /**
     * Effective scope for one request: a product profile can enable or disable
     * the cascade without touching the global products/enabled flags.
     */
    public boolean appliesTo(String product,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        if (effective != null && effective.profile().getPassageRerankEnabled() != null) {
            return effective.profile().getPassageRerankEnabled();
        }
        return appliesTo(product);
    }

    private boolean appliesToScope(String product) {
        List<String> products = config.getProducts();
        boolean scoped = false;
        for (String configured : products == null ? List.<String>of() : products) {
            if (configured != null && !configured.isBlank()) {
                scoped = true;
                break;
            }
        }
        if (!scoped) {
            return true;
        }
        if (product == null || product.isBlank()) {
            return false;
        }
        String value = product.strip().toLowerCase(Locale.ROOT);
        for (String configured : products) {
            if (configured == null || configured.isBlank()) {
                continue;
            }
            String scope = configured.strip().toLowerCase(Locale.ROOT);
            if (scope.equals(value) || ("db2".equals(scope) && value.startsWith("db2-"))) {
                return true;
            }
        }
        return false;
    }

    /**
     * True when the cascade should run. {@code always} reranks every query;
     * {@code margin} (default) uses the relative top-1/top-2 score margin;
     * {@code disagreement} reranks when the BM25 and vector branches disagree
     * about the top-1 or the top-5 overlap is too thin. Fewer than
     * {@code min-hits} results always trigger.
     */
    public boolean shouldRerank(List<SearchHit> hits) {
        return shouldRerank(hits, config.getTriggerMode(), config.getTriggerMargin(),
                config.getMinHits(), config.getDisagreementRankGap(),
                config.getDisagreementMinOverlap());
    }

    /** W21 margin trigger, kept for callers that predate the trigger mode. */
    public static boolean shouldRerank(List<SearchHit> hits, double triggerMargin, int minHits) {
        return shouldRerank(hits, TRIGGER_MARGIN, triggerMargin, minHits,
                DEFAULT_RANK_GAP, DEFAULT_MIN_OVERLAP);
    }

    /** Shared trigger used by the production path and the offline harness. */
    public static boolean shouldRerank(List<SearchHit> hits, String triggerMode,
            double triggerMargin, int minHits, int rankGap, int minOverlap) {
        String mode = triggerMode == null || triggerMode.isBlank()
                ? TRIGGER_MARGIN : triggerMode.strip().toLowerCase(Locale.ROOT);
        if (TRIGGER_ALWAYS.equals(mode)) {
            return true;
        }
        if (TRIGGER_DISAGREEMENT.equals(mode)) {
            int minimum = Math.max(1, minHits);
            if (hits == null || hits.size() < minimum || hits.size() < 2) {
                return true;
            }
            return disagrees(hits, Math.max(1, rankGap), Math.max(1, minOverlap));
        }
        if (triggerMargin <= 0.0) {
            return true;
        }
        int minimum = Math.max(1, minHits);
        if (hits == null || hits.size() < minimum || hits.size() < 2) {
            return true;
        }
        double top1 = hits.get(0).score();
        double top2 = hits.get(1).score();
        // Zero or non-finite top-1 scores carry no usable relative margin.
        if (!(top1 > 0.0)) {
            return true;
        }
        double margin = (top1 - top2) / top1;
        return margin <= triggerMargin;
    }

    /**
     * Branch disagreement: the top-1 is missing from one branch, its keyword
     * and vector ranks are far apart, or fewer than {@code minOverlap} of the
     * top-5 hits carry both ranks.
     */
    private static boolean disagrees(List<SearchHit> hits, int rankGap, int minOverlap) {
        SearchHit top = hits.get(0);
        if (top.keywordRank() == null || top.vectorRank() == null) {
            return true;
        }
        if (Math.abs(top.keywordRank() - top.vectorRank()) >= rankGap) {
            return true;
        }
        return rankOverlap(hits) < minOverlap;
    }

    /** Hits in the top-5 that both the BM25 and the vector branch returned. */
    public static int rankOverlap(List<SearchHit> hits) {
        if (hits == null) {
            return 0;
        }
        int overlap = 0;
        for (int index = 0; index < Math.min(OVERLAP_WINDOW, hits.size()); index++) {
            SearchHit hit = hits.get(index);
            if (hit.keywordRank() != null && hit.vectorRank() != null) {
                overlap++;
            }
        }
        return overlap;
    }

    /**
     * Returns the same hits with the candidate prefix reordered by the best
     * passage score. Hits without a passage keep their original position after
     * the scored ones; hits beyond {@code candidates} are appended unchanged.
     */
    public List<SearchHit> rerank(String query, List<SearchHit> hits, int maxSnippetTokens) {
        if (hits.isEmpty()) {
            return hits;
        }
        if (!model.available()) {
            log.debug("Passage rerank skipped: cross-encoder '{}' unavailable", model.modelId());
            return hits;
        }
        int candidates = Math.min(config.getCandidates(), hits.size());
        int maxPerChunk = config.getMaxPassagesPerChunk();

        List<ChunkPassages> prepared = new ArrayList<>(candidates);
        List<SearchHit> unscored = new ArrayList<>();
        List<String> inputs = new ArrayList<>();
        for (int i = 0; i < candidates; i++) {
            SearchHit hit = hits.get(i);
            String body = chunks.findById(hit.chunkId())
                    .map(ChunkRecord::text)
                    .orElse(hit.snippet());
            List<Passage> passages = selectPassages(query, hit.headingPath(),
                    PassageSplitter.split(body), maxPerChunk);
            if (passages.isEmpty()) {
                unscored.add(hit);
                continue;
            }
            prepared.add(new ChunkPassages(hit, passages));
            for (Passage passage : passages) {
                inputs.add(input(hit.headingPath(), passage.text()));
            }
        }

        double[] scores;
        try {
            scores = inputs.isEmpty() ? new double[0] : model.score(query, inputs);
        } catch (RuntimeException e) {
            log.debug("Passage rerank failed; keeping retrieval order: {}", e.getMessage());
            return hits;
        }
        if (scores.length != inputs.size()) {
            log.debug("Passage rerank returned {} scores for {} passages; "
                    + "keeping retrieval order", scores.length, inputs.size());
            return hits;
        }

        List<ScoredChunk> ranked = new ArrayList<>(prepared.size());
        int index = 0;
        for (ChunkPassages chunk : prepared) {
            Passage best = null;
            double bestScore = Double.NEGATIVE_INFINITY;
            for (Passage passage : chunk.passages()) {
                double score = scores[index++];
                if (best == null || score > bestScore) {
                    best = passage;
                    bestScore = score;
                }
            }
            ranked.add(new ScoredChunk(chunk.hit(), best, bestScore));
        }
        // Stable sort: equal scores keep the un-reranked retrieval order.
        ranked.sort(Comparator.comparingDouble(ScoredChunk::score).reversed());

        List<SearchHit> reranked = new ArrayList<>(hits.size());
        for (ScoredChunk chunk : ranked) {
            reranked.add(withPassage(chunk.hit(), chunk.passage(), sigmoid(chunk.score()),
                    maxSnippetTokens));
        }
        reranked.addAll(unscored);
        reranked.addAll(hits.subList(candidates, hits.size()));
        return List.copyOf(reranked);
    }

    /** Keeps the lexically best passages when a chunk produced more than the cap. */
    private static List<Passage> selectPassages(String query, String heading,
            List<Passage> passages, int maxPerChunk) {
        if (passages.size() <= maxPerChunk) {
            return passages;
        }
        List<ScoredPassage> scored = new ArrayList<>(passages.size());
        for (Passage passage : passages) {
            scored.add(new ScoredPassage(passage,
                    PassageLexicalScorer.score(query, heading, passage.text())));
        }
        // Stable sort: equal lexical scores keep the splitter order.
        scored.sort(Comparator.comparingDouble(ScoredPassage::lexicalScore).reversed());
        List<Passage> selected = new ArrayList<>(maxPerChunk);
        for (ScoredPassage passage : scored.subList(0, maxPerChunk)) {
            selected.add(passage.passage());
        }
        return selected;
    }

    /** Model input: heading path, then the passage body. */
    private static String input(String heading, String passage) {
        if (heading == null || heading.isBlank()) {
            return passage;
        }
        return heading.strip() + "\n" + passage;
    }

    private static SearchHit withPassage(SearchHit hit, Passage passage, double score,
            int maxSnippetTokens) {
        return new SearchHit(hit.chunkId(), hit.docId(), hit.title(), hit.uri(), hit.product(),
                hit.productVersion(), hit.sourceKind(), hit.licenseTag(), hit.lang(),
                hit.headingPath(), score, truncate(passage.text(), maxSnippetTokens),
                hit.lineStart(), hit.lineEnd(), hit.pageFrom(), hit.pageTo(),
                hit.keywordRank(), hit.vectorRank(), hit.chunkKind(), hit.sectionOrdinal(),
                hit.rawScore(), hit.scoreBoost(), hit.sourceLineStart(), hit.sourceLineEnd(),
                hit.tableRank());
    }

    /** Cuts at a word boundary; the splitter already bounds a passage near 120 tokens. */
    static String truncate(String text, int maxTokens) {
        if (text == null || maxTokens <= 0) {
            return text;
        }
        int tokens = 0;
        boolean inWord = false;
        for (int index = 0; index < text.length(); index++) {
            if (Character.isWhitespace(text.charAt(index))) {
                inWord = false;
            } else if (!inWord) {
                inWord = true;
                tokens++;
                if (tokens > maxTokens) {
                    return text.substring(0, index).stripTrailing() + " ...";
                }
            }
        }
        return text;
    }

    /** Bounded display score; ordering uses the raw logit. */
    private static double sigmoid(double logit) {
        if (logit >= 0) {
            return 1.0 / (1.0 + Math.exp(-logit));
        }
        double exp = Math.exp(logit);
        return exp / (1.0 + exp);
    }

    private record ChunkPassages(SearchHit hit, List<Passage> passages) {
    }

    private record ScoredPassage(Passage passage, double lexicalScore) {
    }

    private record ScoredChunk(SearchHit hit, Passage passage, double score) {
    }
}
