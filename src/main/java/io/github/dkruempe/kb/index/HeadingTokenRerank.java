package io.github.dkruempe.kb.index;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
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
 *
 * <p>The query side is prepared once per search ({@link QueryContext}); the
 * heading side is cached per heading path because many chunks share the same
 * section. Both only avoid repeated work, the score stays exactly
 * {@code fusedScore * (1 + |content ∩ heading| / |content|)}.
 */
final class HeadingTokenRerank {

    /** 1.0 keeps the boost bounded: a full overlap at most doubles the score. */
    static final double OVERLAP_COEFFICIENT = 1.0;

    /**
     * Heading paths repeat across chunks of the same section. 4096 paths cover
     * the IBM manuals' active sections while keeping the cache small.
     */
    static final int HEADING_CACHE_LIMIT = 4096;

    /** English stemmer without stopword removal: technical terms must survive. */
    private static final EnglishAnalyzer STEMMER = new EnglishAnalyzer(CharArraySet.EMPTY_SET);

    private static final Map<String, Set<String>> HEADING_STEM_CACHE =
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, Set<String>> eldest) {
                    return size() > HEADING_CACHE_LIMIT;
                }
            };

    private HeadingTokenRerank() {
    }

    /**
     * Everything the per-candidate rerank needs from the query. Prepared once
     * per search so neither tokenisation, stemming nor identifier extraction
     * runs again for every fused candidate.
     */
    static final class QueryContext {
        private final Set<String> contentStems;
        private final boolean identifierQuery;

        private QueryContext(Set<String> contentStems, boolean identifierQuery) {
            this.contentStems = contentStems;
            this.identifierQuery = identifierQuery;
        }

        boolean isIdentifierQuery() {
            return identifierQuery;
        }
    }

    static boolean appliesTo(String product) {
        return LuceneQueryFactory.isIbmProduct(product);
    }

    static boolean appliesTo(String product, boolean includePostgres) {
        return appliesTo(product, includePostgres, true);
    }

    static boolean appliesTo(String product, boolean includePostgres, boolean includeIbm) {
        return (includeIbm && appliesTo(product)) || (includePostgres
                && LuceneQueryFactory.isPostgres(product));
    }

    /**
     * Prepares the query side and detects identifier queries on its own. Search
     * code that already extracted identifiers should use
     * {@link #prepareQuery(String, boolean)} to avoid the regex work.
     */
    static QueryContext prepareQuery(String query) {
        return prepareQuery(query, !IdentifierExtractor.extractQuery(query).isEmpty());
    }

    /**
     * @param identifierQuery whether {@link IdentifierExtractor#extractQuery}
     *                        found an identifier in {@code query}
     */
    static QueryContext prepareQuery(String query, boolean identifierQuery) {
        Set<String> contentStems = Set.copyOf(
                stem(TechnicalPhraseExtractor.contentTokens(query)));
        return new QueryContext(contentStems, identifierQuery);
    }

    /**
     * @return {@code |content ∩ heading| / |content|}, or 0 when either side is
     *         empty. Heading tokens are stemmed lowercase word tokens; content
     *         tokens use the phrase extractor's stopword list.
     */
    static double overlap(QueryContext context, String headingPath) {
        int contentSize = context.contentStems.size();
        if (contentSize == 0) {
            return 0.0;
        }
        Set<String> heading = headingStems(headingPath);
        if (heading.isEmpty()) {
            return 0.0;
        }
        int matched = 0;
        for (String stem : context.contentStems) {
            if (heading.contains(stem)) {
                matched++;
            }
        }
        return (double) matched / contentSize;
    }

    /** Convenience overload for callers/tests that only have a query string. */
    static double overlap(String query, String headingPath) {
        return overlap(prepareQuery(query), headingPath);
    }

    /**
     * Stemmed tokens of a heading path, memoised because consecutive chunks of
     * the same section repeat the path. The returned set is immutable and never
     * mutated by callers.
     */
    static Set<String> headingStems(String headingPath) {
        if (headingPath == null || headingPath.isBlank()) {
            return Set.of();
        }
        synchronized (HEADING_STEM_CACHE) {
            Set<String> cached = HEADING_STEM_CACHE.get(headingPath);
            if (cached != null) {
                return cached;
            }
        }
        Set<String> stems = Set.copyOf(stem(TechnicalPhraseExtractor.tokens(headingPath)));
        synchronized (HEADING_STEM_CACHE) {
            Set<String> existing = HEADING_STEM_CACHE.get(headingPath);
            if (existing != null) {
                return existing;
            }
            HEADING_STEM_CACHE.put(headingPath, stems);
            return stems;
        }
    }

    static int headingCacheSize() {
        synchronized (HEADING_STEM_CACHE) {
            return HEADING_STEM_CACHE.size();
        }
    }

    static void clearHeadingCache() {
        synchronized (HEADING_STEM_CACHE) {
            HEADING_STEM_CACHE.clear();
        }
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

    static double adjust(double fusedScore, String product, String query, String headingPath,
            boolean identifierBoost) {
        return adjust(fusedScore, product, prepareQuery(query), headingPath, identifierBoost);
    }

    /**
     * @param fusedScore      RRF score
     * @param product         product of the candidate document
     * @param context         query side prepared once for the search
     * @param identifierBoost whether identifier queries are anchored by the
     *                        exact-match field; when {@code false} heading
     *                        overlap still applies
     * @return {@code fusedScore * (1 + overlap)} for IBM products, otherwise
     *         the unchanged score
     */
    static double adjust(double fusedScore, String product, QueryContext context,
            String headingPath, boolean identifierBoost) {
        return adjust(fusedScore, product, context, headingPath, identifierBoost,
                OVERLAP_COEFFICIENT, false);
    }

    /**
     * @param coefficient boost coefficient; {@code 1.0} is the historical
     *                    {@code 1 + overlap} formula, {@code <= 0} disables it
     * @param leafOnly    when true, only the closest (last) heading segment is
     *                    compared, ignoring manual title and ancestor sections
     */
    static double adjust(double fusedScore, String product, QueryContext context,
            String headingPath, boolean identifierBoost, double coefficient, boolean leafOnly) {
        return adjust(fusedScore, product, context, headingPath, identifierBoost, coefficient,
                leafOnly, false);
    }

    static double adjust(double fusedScore, String product, QueryContext context,
            String headingPath, boolean identifierBoost, double coefficient, boolean leafOnly,
            boolean includePostgres) {
        return adjust(fusedScore, product, context, headingPath, identifierBoost, coefficient,
                leafOnly, includePostgres, false);
    }

    static double adjust(double fusedScore, String product, QueryContext context,
            String headingPath, boolean identifierBoost, double coefficient, boolean leafOnly,
            boolean includePostgres, boolean allowCicsIdentifierHeading) {
        return adjust(fusedScore, product, context, headingPath, identifierBoost, coefficient,
                leafOnly, includePostgres, allowCicsIdentifierHeading, true);
    }

    static double adjust(double fusedScore, String product, QueryContext context,
            String headingPath, boolean identifierBoost, double coefficient, boolean leafOnly,
            boolean includePostgres, boolean allowCicsIdentifierHeading, boolean includeIbm) {
        boolean softCicsIdentifier = allowCicsIdentifierHeading
                && "cics".equals(io.github.dkruempe.kb.search.ProductScope.normalize(product));
        if (!appliesTo(product, includePostgres, includeIbm)
                || (identifierBoost && context.identifierQuery && !softCicsIdentifier)
                || !(coefficient > 0.0)) {
            // Identifier queries are already anchored by the exact-match field;
            // heading overlap must not reshuffle them.
            return fusedScore;
        }
        double overlap = overlap(context, leafOnly ? leafHeading(headingPath) : headingPath);
        return overlap <= 0.0
                ? fusedScore
                : fusedScore * (1.0 + coefficient * overlap);
    }

    static String leafHeading(String headingPath) {
        if (headingPath == null) {
            return null;
        }
        int separator = headingPath.lastIndexOf(" > ");
        return separator < 0 ? headingPath : headingPath.substring(separator + 3).strip();
    }
}
