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
    void extractsCodesCatalogRowsWithoutTheSqlcodePrefix() {
        assertThat(IdentifierExtractor.extract(
                "Db2 12 for z/OS: Codes > Chapter 2. Error (-) SQL codes "
                        + "-803 AN INSERTED OR UPDATED VALUE IS INVALID"))
                .contains("sqlcode -803", "sqlcode 803");
    }

    @Test
    void ignoresPlainProse() {
        assertThat(IdentifierExtractor.extract("How do I return control from a program?"))
                .isEmpty();
    }
}
