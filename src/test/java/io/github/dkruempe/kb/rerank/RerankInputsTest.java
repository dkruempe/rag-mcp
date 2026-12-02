package io.github.dkruempe.kb.rerank;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class RerankInputsTest {

    @Test
    void productionKeepsTitleThenHeading() {
        assertThat(RerankInputs.production("SQL Reference", "Data types > LOB"))
                .isEqualTo("SQL Reference. Data types > LOB");
        assertThat(RerankInputs.production(null, "Data types")).isEqualTo("Data types");
        assertThat(RerankInputs.production("Title", null)).isEqualTo("Title. ");
        assertThat(RerankInputs.production(" ", " ")).isEmpty();
    }

    @Test
    void firstTokensCapsAtTheWordLimit() {
        String body = "one two three four five six seven eight";

        assertThat(RerankInputs.firstTokens(body, 3)).isEqualTo("one two three");
        assertThat(RerankInputs.firstTokens(body, 200)).isEqualTo(body);
        assertThat(RerankInputs.firstTokens(null, 3)).isEmpty();
        assertThat(RerankInputs.firstTokens("body", 0)).isEmpty();
    }

    @Test
    void headingThenTokensPrefixesTheHeading() {
        assertThat(RerankInputs.headingThenTokens("LOCK TABLE", "acquires a lock", 10))
                .isEqualTo("LOCK TABLE. acquires a lock");
        assertThat(RerankInputs.headingThenTokens(null, "acquires a lock", 10))
                .isEqualTo("acquires a lock");
        assertThat(RerankInputs.headingThenTokens("LOCK TABLE", null, 10))
                .isEqualTo("LOCK TABLE");
    }

    @Test
    void bestWindowFindsThePassageThatCoversTheQuery() {
        String body = "prelude " + filler(700) + " hyperdrive calibration routine "
                + filler(300) + " epilogue";

        String window = RerankInputs.bestWindow(body, "How do I run a hyperdrive calibration?",
                200, 50);

        assertThat(window).contains("hyperdrive calibration routine");
        assertThat(window).doesNotContain("prelude");
        assertThat(RerankInputs.words(window)).hasSize(200);
    }

    @Test
    void bestWindowScoresTheUnalignedTail() {
        String body = filler(600) + " deferred segment recovery";

        String window = RerankInputs.bestWindow(body, "deferred segment recovery", 200, 50);

        assertThat(window).contains("deferred segment recovery");
    }

    @Test
    void bestWindowReturnsShortBodiesWhole() {
        assertThat(RerankInputs.bestWindow("short body", "body", 200, 50))
                .isEqualTo("short body");
        assertThat(RerankInputs.bestWindow(null, "body", 200, 50)).isEmpty();
    }

    @Test
    void bestWindowFallsBackToTheHeadWithoutContentTerms() {
        String body = filler(500);

        assertThat(RerankInputs.words(
                RerankInputs.bestWindow(body, "how do I use the", 200, 50))).hasSize(200);
    }

    @Test
    void queryTermsDropStopwordsAndShortTokens() {
        Set<String> terms = RerankInputs.queryTerms("How do I use a DFHCOMMAREA in CICS?");

        assertThat(terms).containsExactly("dfhcommarea", "cics");
    }

    @Test
    void wordsSplitsOnAnyWhitespace() {
        assertThat(RerankInputs.words("  one\ttwo\nthree  ")).containsExactly("one", "two", "three");
        assertThat(RerankInputs.words("")).isEmpty();
    }

    private static String filler(int count) {
        return String.join(" ", java.util.Collections.nCopies(count, "filler"));
    }
}
