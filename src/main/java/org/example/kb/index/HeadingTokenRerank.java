package org.example.kb.index;

import java.util.LinkedHashSet;
import java.util.Set;

/**
 * IBM manuals put the section signal in the heading ("RETURN", "INITIALIZE",
 * "LOCK TABLE"), but RRF only sees ranks and can therefore rank a prose chunk
 * above the section that repeats the question words. This rerank lifts fused
 * candidates whose heading already contains the content tokens of the question.
 *
 * <p>It is deliberately product-scoped and never prunes: the score only grows,
 * so MMR and the per-document chunk cap keep working on the whole candidate
 * list.
 */
final class HeadingTokenRerank {

    /** 1.0 keeps the boost bounded: a full overlap at most doubles the score. */
    static final double OVERLAP_COEFFICIENT = 1.0;

    private HeadingTokenRerank() {
    }

    static boolean appliesTo(String product) {
        return LuceneQueryFactory.isIbmProduct(product);
    }

    /**
     * @return {@code |content ∩ heading| / |content|}, or 0 when either side is
     *         empty. Heading tokens are lowercase/NFKC word tokens; content
     *         tokens use the phrase extractor's stopword list.
     */
    static double overlap(String query, String headingPath) {
        Set<String> content = new LinkedHashSet<>(
                TechnicalPhraseExtractor.contentTokens(query));
        int contentSize = content.size();
        if (contentSize == 0) {
            return 0.0;
        }
        content.retainAll(new LinkedHashSet<>(
                TechnicalPhraseExtractor.tokens(headingPath)));
        return (double) content.size() / contentSize;
    }

    /**
     * @param fusedScore RRF score
     * @param product    product of the candidate document
     * @return {@code fusedScore * (1 + overlap)} for IBM products, otherwise
     *         the unchanged score
     */
    static double adjust(double fusedScore, String product, String query, String headingPath) {
        if (!appliesTo(product)) {
            return fusedScore;
        }
        double overlap = overlap(query, headingPath);
        return overlap <= 0.0
                ? fusedScore
                : fusedScore * (1.0 + OVERLAP_COEFFICIENT * overlap);
    }
}
