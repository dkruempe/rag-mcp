package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.index.TermVocabulary;
import org.junit.jupiter.api.Test;

class QueryCorrectorTest {

    @Test
    void correctsATransposedToken() {
        QueryCorrector corrector = corrector(Map.of("savepiont", List.of("savepoint")));

        assertThat(corrector.correct("savepiont")).contains("savepoint");
    }

    @Test
    void correctsOnlyTheMisspelledTokenOfAPhrase() {
        QueryCorrector corrector = corrector(Map.of("exteranl", List.of("external")));

        assertThat(corrector.correct("exteranl configuration"))
                .contains("external configuration");
    }

    @Test
    void leavesAValidQueryUnchanged() {
        QueryCorrector corrector = corrector(Map.of("savepoint", List.of("savepoint")));

        assertThat(corrector.correct("savepoint")).isEmpty();
    }

    @Test
    void refusesToGuessBetweenTwoEquallyGoodCandidates() {
        QueryCorrector corrector = corrector(Map.of("colum", List.of("column", "colums")));

        assertThat(corrector.correct("colum")).isEmpty();
    }

    @Test
    void usesTheMoreFrequentCandidateWhenDistancesTie() {
        QueryCorrector corrector = new QueryCorrector(new TermVocabulary() {
            @Override
            public List<String> suggest(List<String> tokens) {
                return List.of("column", "colums");
            }

            @Override
            public int docFreq(String term) {
                return "column".equals(term) ? 20 : 5;
            }
        });

        assertThat(corrector.correct("colum")).contains("column");
    }

    @Test
    void ignoresTokensShorterThanFourCharacters() {
        TermVocabulary vocabulary = tokens -> {
            throw new AssertionError("short tokens must not reach the vocabulary");
        };
        QueryCorrector corrector = new QueryCorrector(vocabulary);

        assertThat(corrector.correct("db2")).isEmpty();
    }

    @Test
    void detectsUnknownTokensIndependentlyOfHits() {
        TermVocabulary vocabulary = new TermVocabulary() {
            @Override
            public List<String> suggest(List<String> tokens) {
                return List.of();
            }

            @Override
            public boolean knows(String term) {
                return !"profle".equals(term);
            }
        };
        QueryCorrector corrector = new QueryCorrector(vocabulary);

        assertThat(corrector.hasUnknownToken("profle")).isTrue();
        assertThat(corrector.hasUnknownToken("profile")).isFalse();
    }

    @Test
    void ignoresShortAndNumericTokensWhenDetectingUnknowns() {
        TermVocabulary vocabulary = new TermVocabulary() {
            @Override
            public List<String> suggest(List<String> tokens) {
                return List.of();
            }

            @Override
            public boolean knows(String term) {
                throw new AssertionError("short and numeric tokens must not be looked up");
            }
        };

        assertThat(new QueryCorrector(vocabulary).hasUnknownToken("db2 12345")).isFalse();
    }

    private static QueryCorrector corrector(Map<String, List<String>> candidates) {
        return new QueryCorrector(tokens -> tokens.stream()
                .flatMap(token -> candidates.getOrDefault(token, List.of()).stream())
                .toList());
    }
}
