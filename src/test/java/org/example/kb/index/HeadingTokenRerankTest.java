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
    void emptyHeadingOrQueryHasNoOverlap() {
        assertThat(HeadingTokenRerank.overlap("How do I lock a table?",
                "Db2 11.5 > Page 12")).isZero();
        assertThat(HeadingTokenRerank.overlap("How do I lock a table?", null)).isZero();
        assertThat(HeadingTokenRerank.overlap("the and how", "ANY HEADING")).isZero();
    }
}
