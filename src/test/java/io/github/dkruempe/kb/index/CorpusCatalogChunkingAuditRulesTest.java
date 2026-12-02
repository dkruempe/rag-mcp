package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dkruempe.kb.index.CorpusCatalogChunkingAuditTest.Chunk;
import org.junit.jupiter.api.Test;

/**
 * Focused tests for the audit rules in
 * {@link CorpusCatalogChunkingAuditTest}. They need no live index and pin the
 * edge cases the corpus-wide audit relies on.
 */
class CorpusCatalogChunkingAuditRulesTest {

    private static final String BREADCRUMB_TITLE = "-917 BIND PACKAGE FAILED";

    @Test
    void toleratesBreadcrumbTailAfterTitleBodyChunk() {
        Chunk entry = new Chunk(10, "prose",
                BREADCRUMB_TITLE
                        + "\nThe bind fails and the package is not created. SQLSTATE 08004.");
        Chunk tail = new Chunk(11, "prose",
                BREADCRUMB_TITLE + "\nSQLSTATE 23505 SQLCODE -803.");

        assertThat(CorpusCatalogChunkingAuditTest.isTitleOnlyFragment(tail, entry))
                .as("breadcrumb tail of a long entry is a continuation, not a split")
                .isFalse();
    }

    @Test
    void toleratesBreadcrumbTailWhenTheBodyIsJoinedOnTheSameLine() {
        Chunk entry = new Chunk(10, "prose",
                BREADCRUMB_TITLE
                        + " An object was specified as part of a statement. SQLSTATE 42809.");
        Chunk tail = new Chunk(11, "prose",
                BREADCRUMB_TITLE + " SQLSTATE 42809");

        assertThat(CorpusCatalogChunkingAuditTest.isTitleOnlyFragment(tail, entry))
                .as("body text after the title shares the joined first line")
                .isFalse();
    }

    @Test
    void previousCrossReferenceOrTocChunkDoesNotSuppressARealFragment() {
        Chunk tocTable = new Chunk(20, "table",
                "-100 -101 -917 Cross references\n-102 -103 -104 Related codes");
        Chunk tocProse = new Chunk(30, "prose",
                "-100 See -917 in the table of contents for details.");
        Chunk fragment = new Chunk(21, "table", "-917 BIND PACKAGE FAILED");
        Chunk proseMention = new Chunk(31, "prose",
                "-917 was returned by the server because the package was not found.");

        assertThat(CorpusCatalogChunkingAuditTest.isTitleOnlyFragment(fragment, tocTable))
                .as("a table/TOC chunk that merely names the code is not a continuation")
                .isTrue();
        assertThat(CorpusCatalogChunkingAuditTest.isTitleOnlyFragment(fragment, tocProse))
                .as("a prose cross-reference with a different first line is not a continuation")
                .isTrue();
        assertThat(CorpusCatalogChunkingAuditTest.isTitleOnlyFragment(fragment, proseMention))
                .as("a prose code mention with a different title is not a continuation")
                .isTrue();
    }

    @Test
    void numericMappingTableIsNotACatalogTitleFragment() {
        Chunk mapping = new Chunk(115, "table",
                "-19567 -1523 55039\n01234 56789 01234");

        assertThat(CorpusCatalogChunkingAuditTest.isTitleOnlyFragment(mapping, null))
                .as("first line has no letters, so it is not a catalogue title")
                .isFalse();
    }

    @Test
    void tableTitleFragmentWithoutBodyIsDetected() {
        Chunk fragment = new Chunk(85, "table", "-803 AN SQLSTATE OR SQLCODE IS RETURNED");

        assertThat(CorpusCatalogChunkingAuditTest.isTitleOnlyFragment(fragment, null))
                .as("structural table chunk that is only a bold title")
                .isTrue();
    }

    @Test
    void chainOfTitleOnlyChunksIsNotAContinuation() {
        Chunk firstTitle = new Chunk(40, "prose", "-803 AN SQLSTATE OR SQLCODE IS RETURNED");
        Chunk secondTitle = new Chunk(41, "prose", "-803 AN SQLSTATE OR SQLCODE IS RETURNED");

        assertThat(CorpusCatalogChunkingAuditTest.isTitleOnlyFragment(secondTitle, firstTitle))
                .as("the previous title-only chunk has no body words")
                .isTrue();
    }
}
