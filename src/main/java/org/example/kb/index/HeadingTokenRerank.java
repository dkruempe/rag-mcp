package org.example.kb.index;

import java.util.LinkedHashSet;
import java.util.Set;

import org.apache.lucene.analysis.CharArraySet;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;

/**
 * IBM manuals put the section signal in the heading ("RETURN", "INITIALIZE",
 * "LOCK TABLE"), but RRF only sees ranks and can therefore rank a prose chunk
 * above the section that repeats the question words. This rerank lifts fused
 * candidates whose heading already contains the content tokens of the question.
 *
 * <p>Both sides are English-stemmed before comparison, so inflected question
 * wording ("moved", "locking", "passing") still matches the manual's heading
 * form ("MOVE", "lock", "pass"). German query words are removed as stopwords by
 * {@link TechnicalPhraseExtractor}; the glossary adds the English equivalents.
 *
 * <p>It is deliberately product-scoped and never prunes: the score only grows,
 * so MMR and the per-document chunk cap keep working on the whole candidate
 * list.
 */
final class HeadingTokenRerank {

    /** 1.0 keeps the boost bounded: a full overlap at most doubles the score. */
    static final double OVERLAP_COEFFICIENT = 1.0;

    /** English stemmer without stopword removal: technical terms must survive. */
    private static final EnglishAnalyzer STEMMER = new EnglishAnalyzer(CharArraySet.EMPTY_SET);

    private HeadingTokenRerank() {
    }

    static boolean appliesTo(String product) {
        return LuceneQueryFactory.isIbmProduct(product);
    }

    /**
     * @return {@code |content ∩ heading| / |content|}, or 0 when either side is
     *         empty. Heading tokens are stemmed lowercase word tokens; content
     *         tokens use the phrase extractor's stopword list.
     */
    static double overlap(String query, String headingPath) {
        Set<String> content = new LinkedHashSet<>(
                stem(TechnicalPhraseExtractor.contentTokens(query)));
        int contentSize = content.size();
        if (contentSize == 0) {
            return 0.0;
        }
        content.retainAll(new LinkedHashSet<>(
                stem(TechnicalPhraseExtractor.tokens(headingPath))));
        return (double) content.size() / contentSize;
    }

    private static Set<String> stem(Iterable<String> tokens) {
        Set<String> stems = new LinkedHashSet<>();
        for (String token : tokens) {
            String stemmed = stem(token);
            if (!stemmed.isEmpty()) {
                stems.add(stemmed);
            }
        }
        return stems;
    }

    private static String stem(String token) {
        try (TokenStream stream = STEMMER.tokenStream("heading", token)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            if (stream.incrementToken()) {
                return term.toString();
            }
        } catch (java.io.IOException e) {
            return token;
        }
        return token;
    }

    static double adjust(double fusedScore, String product, String query, String headingPath) {
        return adjust(fusedScore, product, query, headingPath, true);
    }

    /**
     * @param fusedScore      RRF score
     * @param product         product of the candidate document
     * @param identifierBoost whether identifier queries are anchored by the
     *                        exact-match field; when {@code false} heading
     *                        overlap still applies
     * @return {@code fusedScore * (1 + overlap)} for IBM products, otherwise
     *         the unchanged score
     */
    static double adjust(double fusedScore, String product, String query, String headingPath,
            boolean identifierBoost) {
        if (!appliesTo(product)
                || (identifierBoost && !IdentifierExtractor.extractQuery(query).isEmpty())) {
            // Identifier queries are already anchored by the exact-match field;
            // heading overlap must not reshuffle them.
            return fusedScore;
        }
        double overlap = overlap(query, headingPath);
        return overlap <= 0.0
                ? fusedScore
                : fusedScore * (1.0 + OVERLAP_COEFFICIENT * overlap);
    }
}
