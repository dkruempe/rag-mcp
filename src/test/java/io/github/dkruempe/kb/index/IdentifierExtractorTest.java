package io.github.dkruempe.kb.index;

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
        // Query-side extraction also carries the bare code, because the code
        // catalog prints "-803" without the word SQLCODE in the table cell.
        assertThat(IdentifierExtractor.extractQuery("What does SQLCODE -803 mean?"))
                .containsExactly("sqlcode -803", "sqlcode 803", "-803");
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
    void extractsRowAnchoredCatalogRowsWithoutAnySqlCodesContext() {
        assertThat(IdentifierExtractor.extract(
                "Db2 12 for z/OS: Codes > Part 2. Messages and reason codes\n"
                        + "-917 BIND PACKAGE FAILED BECAUSE THE PACKAGE NAME IS NOT VALID"))
                .contains("sqlcode -917", "sqlcode 917");
    }

    @Test
    void extractsRowsThatStartWithALowerCasePlaceholder() {
        assertThat(IdentifierExtractor.extract(
                "-204 name IS AN UNDEFINED NAME. The object is not defined in the Db2 subsystem."))
                .contains("sqlcode -204", "sqlcode 204");
        assertThat(IdentifierExtractor.extract(
                "-205 column-name IS NOT A COLUMN OF TABLE table-name"))
                .contains("sqlcode -205", "sqlcode 205");
    }

    @Test
    void bareQueryCodeIsRecognizedOnlyOnTheQuerySide() {
        assertThat(IdentifierExtractor.extractQuery("-917"))
                .containsExactly("sqlcode -917", "sqlcode 917", "-917");
        assertThat(IdentifierExtractor.extractQuery("  -917 "))
                .containsExactly("sqlcode -917", "sqlcode 917", "-917");
        assertThat(IdentifierExtractor.extractQuery("What does the code -917 mean?"))
                .contains("sqlcode -917", "sqlcode 917");

        // Indexing must not treat a bare negative number in prose as a code.
        assertThat(IdentifierExtractor.extract("-917")).isEmpty();
        assertThat(IdentifierExtractor.extract("-917 was returned by Db2")).isEmpty();
    }

    @Test
    void sqlCodePhraseKeepsItsExistingBehaviour() {
        assertThat(IdentifierExtractor.extractQuery("sql code -917"))
                .contains("sqlcode -917", "sqlcode 917");
        assertThat(IdentifierExtractor.extract("sql code -917"))
                .contains("sqlcode -917", "sqlcode 917");
    }

    @Test
    void doesNotTurnDateRangesOrHyphenatedNumbersIntoCodeIdentifiers() {
        assertThat(IdentifierExtractor.extractQuery("releases 2020-2024"))
                .noneMatch(identifier -> identifier.startsWith("sqlcode"));
        assertThat(IdentifierExtractor.extractQuery("release 11-2024"))
                .noneMatch(identifier -> identifier.startsWith("sqlcode"));
        assertThat(IdentifierExtractor.extract("published 2020-2024"))
                .noneMatch(identifier -> identifier.startsWith("sqlcode"));
    }

    @Test
    void ignoresPlainProse() {
        assertThat(IdentifierExtractor.extract("How do I return control from a program?"))
                .isEmpty();
    }
}
