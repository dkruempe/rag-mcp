package org.example.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class HeadingTokenRerankTest {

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
}
