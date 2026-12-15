package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.lucene.analysis.CharArraySet;
import org.apache.lucene.analysis.TokenStream;
import org.apache.lucene.analysis.en.EnglishAnalyzer;
import org.apache.lucene.analysis.tokenattributes.CharTermAttribute;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class HeadingTokenRerankTest {

    /** Independent copy of the pre-cache implementation, used as the oracle. */
    private static final EnglishAnalyzer REFERENCE_STEMMER =
            new EnglishAnalyzer(CharArraySet.EMPTY_SET);

    @AfterEach
    void clearCache() {
        HeadingTokenRerank.clearHeadingCache();
    }

    @Test
    void headingWithQueryTokensLiftsAnIbmCandidate() {
        String query = "How do I return control from a CICS program?";
        double expected = HeadingTokenRerank.overlap(query,
                "CICS > Developing CICS Applications > RETURN");
        double wrong = HeadingTokenRerank.overlap(query,
                "CICS > Handling conditions > RESP options");

        assertThat(expected).isGreaterThan(wrong);
        assertThat(HeadingTokenRerank.adjust(0.5, "cics", query,
                "CICS > Developing CICS Applications > RETURN"))
                .isGreaterThan(HeadingTokenRerank.adjust(0.5, "cics", query,
                        "CICS > Handling conditions > RESP options"))
                .isGreaterThan(0.5);
    }

    @Test
    void fullOverlapDoublesTheFusedScore() {
        String heading = "COBOL > Language Reference > INITIALIZE statement";
        assertThat(HeadingTokenRerank.overlap("How do I initialize?", heading))
                .isEqualTo(1.0);
        assertThat(HeadingTokenRerank.adjust(0.25, "cobol", "How do I initialize?", heading))
                .isEqualTo(0.5);
    }

    @Test
    void springProductsAreNotAdjusted() {
        String query = "How do profiles work?";
        String heading = "Spring Boot > Profiles";

        assertThat(HeadingTokenRerank.adjust(0.5, "spring-boot", query, heading))
                .isEqualTo(0.5);
        assertThat(HeadingTokenRerank.adjust(0.5, null, query, heading)).isEqualTo(0.5);
    }

    @Test
    void stemsInflectedQuestionWordsBeforeComparing() {
        assertThat(HeadingTokenRerank.overlap(
                "How are data items moved to another field?",
                "COBOL > MOVE statement"))
                .isGreaterThan(0.0);
        assertThat(HeadingTokenRerank.overlap(
                "How do I pass data between programs?",
                "CICS > Passing data to other programs"))
                .isGreaterThan(0.0);
    }

    @Test
    void germanQuestionWithGlossaryTermsStillOverlaps() {
        String heading = "CICS > Passing data to other programs > COMMAREA";

        assertThat(HeadingTokenRerank.overlap(
                "Wie übergebe ich Daten mit einer COMMAREA zwischen CICS-Programmen passing data",
                heading)).isGreaterThan(0.0);
    }

    @Test
    void identifierQueriesAreNotReranked() {
        String query = "What does SQLCODE -803 mean?";
        String heading = "Db2 > SQL Reference > SQLCODE";

        assertThat(HeadingTokenRerank.adjust(0.5, "db2", query, heading))
                .isEqualTo(0.5);
        assertThat(HeadingTokenRerank.adjust(0.5, "db2", query, heading, false))
                .isGreaterThan(0.5);
    }

    @Test
    void emptyHeadingOrQueryHasNoOverlap() {
        assertThat(HeadingTokenRerank.overlap("How do I lock a table?",
                "Db2 11.5 > Page 12")).isZero();
        assertThat(HeadingTokenRerank.overlap("How do I lock a table?", null)).isZero();
        assertThat(HeadingTokenRerank.overlap("the and how", "ANY HEADING")).isZero();
    }

    @Test
    void preparedContextKeepsTheReferenceOverlapAndAdjustForRepresentativeCases() {
        String[][] cases = {
                {"How do I return control from a CICS program?",
                        "CICS > Developing CICS Applications > RETURN"},
                {"How are data items moved to another field?", "COBOL > MOVE statement"},
                {"How do I pass data between programs?",
                        "CICS > Passing data to other programs"},
                {"What does SQLCODE -803 mean?", "Db2 > SQL Reference > SQLCODE"},
                {"How do I lock a table?", "Db2 11.5 > Page 12"},
                {"How do I initialize?", "COBOL > INITIALIZE statement"},
                {"the and how", "ANY HEADING"},
        };
        for (String[] testCase : cases) {
            String query = testCase[0];
            String heading = testCase[1];
            HeadingTokenRerank.QueryContext context = HeadingTokenRerank.prepareQuery(query);
            assertThat(HeadingTokenRerank.overlap(context, heading))
                    .as("overlap for %s / %s", query, heading)
                    .isEqualTo(referenceOverlap(query, heading));
            for (boolean identifierBoost : new boolean[] {true, false}) {
                assertThat(HeadingTokenRerank.adjust(0.37, "cics", context, heading, identifierBoost))
                        .as("adjust for %s / %s", query, heading)
                        .isEqualTo(referenceAdjust(0.37, "cics", query, heading, identifierBoost));
            }
        }
    }

    @Test
    void preparedContextMatchesTheReferenceForRandomQueriesAndHeadings() {
        Random random = new Random(20261028L);
        String[] words = {
                "return", "returns", "returning", "lock", "locking", "locked",
                "table", "tables", "pass", "passing", "passed", "move", "moved",
                "data", "program", "programs", "initialize", "initialized",
                "cics", "db2", "sqlcode", "DFH1234", "-803", "the", "how",
                "and", "with", "control", "option", "options", "statement",
        };
        for (int i = 0; i < 500; i++) {
            String query = randomWords(random, words, 1 + random.nextInt(6));
            String heading = randomHeading(random, words);
            HeadingTokenRerank.QueryContext context = HeadingTokenRerank.prepareQuery(query);

            assertThat(HeadingTokenRerank.overlap(context, heading))
                    .as("overlap for %s / %s", query, heading)
                    .isEqualTo(referenceOverlap(query, heading));
            assertThat(HeadingTokenRerank.overlap(context, heading))
                    .as("cached overlap for %s / %s", query, heading)
                    .isEqualTo(referenceOverlap(query, heading));
            for (boolean identifierBoost : new boolean[] {true, false}) {
                assertThat(HeadingTokenRerank.adjust(0.13, "db2", context, heading, identifierBoost))
                        .as("adjust for %s / %s", query, heading)
                        .isEqualTo(referenceAdjust(0.13, "db2", query, heading, identifierBoost));
                assertThat(HeadingTokenRerank.adjust(0.13, "spring-boot", context, heading,
                        identifierBoost)).isEqualTo(0.13);
            }
        }
    }

    @Test
    void identifierFlagFromPrepareQueryKeepsTheReferenceSkip() {
        String query = "What does SQLCODE -803 mean?";
        assertThat(HeadingTokenRerank.prepareQuery(query, true).isIdentifierQuery()).isTrue();
        assertThat(HeadingTokenRerank.prepareQuery(query, false).isIdentifierQuery()).isFalse();
        assertThat(HeadingTokenRerank.adjust(0.5, "db2",
                HeadingTokenRerank.prepareQuery(query, true), "Db2 > SQLCODE", true))
                .isEqualTo(0.5);
        assertThat(HeadingTokenRerank.adjust(0.5, "db2",
                HeadingTokenRerank.prepareQuery(query, false), "Db2 > SQLCODE", true))
                .isGreaterThan(0.5);
    }

    @Test
    void headingStemCacheReturnsTheSameSetForRepeatedPaths() {
        HeadingTokenRerank.clearHeadingCache();
        String heading = "CICS > Developing CICS Applications > RETURN";

        Set<String> first = HeadingTokenRerank.headingStems(heading);
        Set<String> second = HeadingTokenRerank.headingStems(heading);

        assertThat(second).isSameAs(first);
        assertThat(second).isEqualTo(referenceStemSet(TechnicalPhraseExtractor.tokens(heading)));
        assertThat(HeadingTokenRerank.headingCacheSize()).isEqualTo(1);
    }

    @Test
    void headingStemCacheIsBounded() {
        HeadingTokenRerank.clearHeadingCache();
        Set<String> oldest = HeadingTokenRerank.headingStems("Db2 > Section 0");
        Set<String> newest = oldest;
        for (int i = 1; i < HeadingTokenRerank.HEADING_CACHE_LIMIT + 50; i++) {
            newest = HeadingTokenRerank.headingStems("Db2 > Section " + i);
        }

        assertThat(HeadingTokenRerank.headingCacheSize())
                .isEqualTo(HeadingTokenRerank.HEADING_CACHE_LIMIT);
        // The most recent path is still cached; the oldest one was evicted.
        assertThat(HeadingTokenRerank.headingStems("Db2 > Section "
                + (HeadingTokenRerank.HEADING_CACHE_LIMIT + 49))).isSameAs(newest);
        assertThat(HeadingTokenRerank.headingStems("Db2 > Section 0")).isNotSameAs(oldest);
        assertThat(HeadingTokenRerank.headingCacheSize())
                .isEqualTo(HeadingTokenRerank.HEADING_CACHE_LIMIT);
    }

    @Test
    void headingStemCacheIsThreadSafe() throws Exception {
        HeadingTokenRerank.clearHeadingCache();
        int threads = 6;
        int perThread = 100;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            List<Callable<Boolean>> tasks = new ArrayList<>();
            for (int t = 0; t < threads; t++) {
                int offset = t;
                tasks.add(() -> {
                    for (int i = 0; i < perThread; i++) {
                        String heading = "CICS > Shared section";
                        Set<String> stems = HeadingTokenRerank.headingStems(heading);
                        if (!stems.equals(referenceStemSet(
                                TechnicalPhraseExtractor.tokens(heading)))) {
                            return false;
                        }
                        HeadingTokenRerank.headingStems("CICS > Thread " + (offset % 3)
                                + " > Section " + i);
                    }
                    return true;
                });
            }
            for (Future<Boolean> result : pool.invokeAll(tasks)) {
                assertThat(result.get()).isTrue();
            }
        } finally {
            pool.shutdownNow();
            assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();
        }
        assertThat(HeadingTokenRerank.headingCacheSize())
                .isLessThanOrEqualTo(HeadingTokenRerank.HEADING_CACHE_LIMIT);
    }

    private static String randomWords(Random random, String[] words, int count) {
        List<String> picked = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            picked.add(words[random.nextInt(words.length)]);
        }
        return String.join(" ", picked);
    }

    private static String randomHeading(Random random, String[] words) {
        if (random.nextInt(10) == 0) {
            return random.nextBoolean() ? null : "   ";
        }
        int segments = 1 + random.nextInt(4);
        List<String> parts = new ArrayList<>(segments);
        for (int i = 0; i < segments; i++) {
            parts.add(randomWords(random, words, 1 + random.nextInt(3)));
        }
        return String.join(" > ", parts);
    }

    private static double referenceOverlap(String query, String headingPath) {
        Set<String> content = new LinkedHashSet<>(
                referenceStem(TechnicalPhraseExtractor.contentTokens(query)));
        int contentSize = content.size();
        if (contentSize == 0) {
            return 0.0;
        }
        content.retainAll(new LinkedHashSet<>(
                referenceStem(TechnicalPhraseExtractor.tokens(headingPath))));
        return (double) content.size() / contentSize;
    }

    @Test
    void leafOnlyModeComparesTheClosestHeadingSegment() {
        HeadingTokenRerank.QueryContext context =
                HeadingTokenRerank.prepareQuery("How do I initialize?");
        String leafMatch = "COBOL Guide > Data > INITIALIZE";
        String ancestorOnly = "INITIALIZE Guide > Data > OTHER";

        assertThat(HeadingTokenRerank.leafHeading(leafMatch)).isEqualTo("INITIALIZE");
        assertThat(HeadingTokenRerank.adjust(0.5, "cobol", context, leafMatch, true, 1.0, true))
                .isGreaterThan(0.5);
        assertThat(HeadingTokenRerank.adjust(0.5, "cobol", context, ancestorOnly, true, 1.0, true))
                .isEqualTo(0.5);
        assertThat(HeadingTokenRerank.adjust(0.5, "cobol", context, leafMatch, true, 0.0, true))
                .isEqualTo(0.5);
    }

    private static double referenceAdjust(double fusedScore, String product, String query,
            String headingPath, boolean identifierBoost) {
        if (!HeadingTokenRerank.appliesTo(product)
                || (identifierBoost && !IdentifierExtractor.extractQuery(query).isEmpty())) {
            return fusedScore;
        }
        double overlap = referenceOverlap(query, headingPath);
        return overlap <= 0.0 ? fusedScore : fusedScore * (1.0 + overlap);
    }

    private static Set<String> referenceStemSet(Iterable<String> tokens) {
        return new LinkedHashSet<>(referenceStem(tokens));
    }

    private static Set<String> referenceStem(Iterable<String> tokens) {
        Set<String> stems = new LinkedHashSet<>();
        for (String token : tokens) {
            String stemmed = referenceStem(token);
            if (!stemmed.isEmpty()) {
                stems.add(stemmed);
            }
        }
        return stems;
    }

    private static String referenceStem(String token) {
        try (TokenStream stream = REFERENCE_STEMMER.tokenStream("heading", token)) {
            CharTermAttribute term = stream.addAttribute(CharTermAttribute.class);
            stream.reset();
            if (stream.incrementToken()) {
                return term.toString();
            }
        } catch (IOException e) {
            return token;
        }
        return token;
    }
}
