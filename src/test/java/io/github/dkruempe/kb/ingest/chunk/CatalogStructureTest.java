package io.github.dkruempe.kb.ingest.chunk;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormSection;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CatalogStructureTest {

    @Test
    void recognisesCatalogueEntryTitles() {
        assertThat(CatalogStructure.startsCatalogEntry("-803  A duplicate key value")).isTrue();
        assertThat(CatalogStructure.startsCatalogEntry("−204  An arithmetic error")).isTrue();
        assertThat(CatalogStructure.startsCatalogEntry("-8 short")).isFalse();
        assertThat(CatalogStructure.startsCatalogEntry("SQLCODE -803")).isFalse();
    }

    @Test
    void classifiesBoilerplateOnlyForIbmProducts() {
        NormSection section = new NormSection(1, "Notices", null, null, null, List.of(), null, null);
        assertThat(CatalogStructure.isBoilerplate("db2", section, "Manual > Notices")).isTrue();
        assertThat(CatalogStructure.isBoilerplate("spring-boot", section, "Manual > Notices"))
                .isFalse();
    }

    @Test
    void filtersThePrefaceMatterThatUsedToReachComparisonTopFive() {
        for (String heading : List.of("About this information", "Glossary",
                "Related publications", "How to send your comments", "Safety notices")) {
            NormSection section = new NormSection(1, heading, null, null, null,
                    List.of(), null, null);
            assertThat(CatalogStructure.isBoilerplate("db2", section, "Manual > " + heading))
                    .as(heading).isTrue();
        }
    }

    @Test
    void detectsTableOfContentsSectionsWithoutASpecialHeading() {
        NormSection section = new NormSection(1, "Overview", null, null, null, List.of(
                new NormBlock.Prose(". Intro ........ 1"),
                new NormBlock.Prose(". Setup ........ 4"),
                new NormBlock.Prose(". Usage ........ 9"),
                new NormBlock.Prose(". Limits ....... 12")), null, null);

        assertThat(CatalogStructure.isBoilerplate("zos", section, "Manual > Overview")).isTrue();
    }

    @Test
    void treatsAShortTwoLineTableAsACatalogueFragment() {
        assertThat(CatalogStructure.isCatalogTableFragment("KEY WORD\nVALUE ONE", 6)).isTrue();
        assertThat(CatalogStructure.isCatalogTableFragment("KEY\nVALUE", 40)).isFalse();
    }

    @Test
    void normalisesHeadingsForDuplicateDetection() {
        NormSection section = new NormSection(1, "ROUNDED phrase", null, null, null, List.of(), null, null);

        assertThat(CatalogStructure.isSectionHeading(section, "  rounded   phrase ")).isTrue();
        assertThat(CatalogStructure.isSectionHeading(section, "ROUNDED phrase: details")).isTrue();
        assertThat(CatalogStructure.isSectionHeading(section, "Different heading")).isFalse();
    }
}
