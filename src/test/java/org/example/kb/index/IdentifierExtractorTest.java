package org.example.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class IdentifierExtractorTest {

    @Test
    void extractsCicsCommandWithoutItsOptions() {
        assertThat(IdentifierExtractor.extract(
                "What is the EXEC CICS GETMAIN SHARED command for?"))
                .containsExactly("exec cics getmain");
    }

    @Test
    void extractsSqlMessageIdentifiers() {
        assertThat(IdentifierExtractor.extract("What does SQLCODE -803 mean?"))
                .containsExactly("sqlcode -803");
        assertThat(IdentifierExtractor.extract("What does SQLSTATE 23505 mean?"))
                .containsExactly("sqlstate 23505");
    }

    @Test
    void ignoresPlainProse() {
        assertThat(IdentifierExtractor.extract("How do I return control from a program?"))
                .isEmpty();
    }
}
