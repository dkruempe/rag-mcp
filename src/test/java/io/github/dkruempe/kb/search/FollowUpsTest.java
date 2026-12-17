package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class FollowUpsTest {

    @Test
    void duplicateWordingIsCollapsedCaseAndPunctuationInsensitively() {
        List<FollowUps.FollowUp> unified = FollowUps.unifyStrings(List.of(
                "Set product=db2.",
                "set product=db2",
                "Remove the product filter and search again."));

        assertThat(FollowUps.render(unified)).containsExactly(
                "Set product=db2.", "Remove the product filter and search again.");
    }

    @Test
    void aLongerWordingReplacesTheShorterOneForTheSameAction() {
        List<FollowUps.FollowUp> unified = FollowUps.unifyStrings(List.of(
                "Set product.",
                "Set product=db2-luw or db2-zos: the question mixes both platforms."));

        assertThat(unified).hasSize(1);
        assertThat(unified.get(0).text()).contains("mixes both platforms");
    }

    @Test
    void contradictoryProductHintsAreNotBothKept() {
        List<FollowUps.FollowUp> unified = FollowUps.unifyStrings(List.of(
                "Set product=cics.",
                "Set product=cics."));

        assertThat(FollowUps.render(unified)).containsExactly("Set product=cics.");
    }

    @Test
    void actionsAreClassifiedForClients() {
        assertThat(FollowUps.classify("Set product=cics.").action())
                .isEqualTo(FollowUps.ACTION_SET_PRODUCT);
        assertThat(FollowUps.classify("Verify the hit with kb_get_document.").action())
                .isEqualTo(FollowUps.ACTION_VERIFY);
        assertThat(FollowUps.classify("Retry with mode=keyword.").action())
                .isEqualTo(FollowUps.ACTION_SEARCH);
        assertThat(FollowUps.classify("Remove the product filter.").action())
                .isEqualTo(FollowUps.ACTION_NARROW);
    }

    @Test
    void explicitVerifyWordingWinsOverVersionAndPlatformNarrowing() {
        assertThat(FollowUps.classify("Verify the version with kb_get_document.").action())
                .isEqualTo(FollowUps.ACTION_VERIFY);
        assertThat(FollowUps.classify("Verify the Db2 platform in the manual.").action())
                .isEqualTo(FollowUps.ACTION_VERIFY);
        assertThat(FollowUps.classify("Narrow to version 12 and platform z/OS.").action())
                .isEqualTo(FollowUps.ACTION_NARROW);
    }

    @Test
    void sameTextWithDifferentActionsIsNotDroppedByDeduplication() {
        List<FollowUps.FollowUp> unified = FollowUps.unify(List.of(
                new FollowUps.FollowUp(FollowUps.ACTION_VERIFY, "Check the evidence."),
                new FollowUps.FollowUp(FollowUps.ACTION_SEARCH, "Check the evidence.")));

        assertThat(unified).hasSize(2);
        assertThat(unified).extracting(FollowUps.FollowUp::action)
                .containsExactlyInAnyOrder(FollowUps.ACTION_VERIFY, FollowUps.ACTION_SEARCH);
    }

    @Test
    void blankSuggestionsNeverReachTheCaller() {
        assertThat(FollowUps.unifyStrings(java.util.Arrays.asList(null, "  ", ""))).isEmpty();
    }

    @Test
    void productMismatchAndGenericProductHintsUseSetProduct() {
        String mismatch = "The top hit belongs to cics, but the question asks for db2; "
                + "change the product filter to db2 or remove it.";
        assertThat(FollowUps.classify(mismatch).action())
                .isEqualTo(FollowUps.ACTION_SET_PRODUCT);
        assertThat(FollowUps.classify("Add a product name such as db2, cics or zos.").action())
                .isEqualTo(FollowUps.ACTION_SET_PRODUCT);

        List<FollowUps.FollowUp> unified = FollowUps.unifyStrings(List.of(
                "Add a product name such as db2, cics, cobol, zos or spring-boot.",
                "No product named; table/lock vocabulary occurs in several products. "
                        + "Set product= when the evidence must be product-scoped."));
        assertThat(unified).hasSize(1);
        assertThat(unified.get(0).action()).isEqualTo(FollowUps.ACTION_SET_PRODUCT);
    }

    @Test
    void highValueMissingProductHintSurvivesTheSixItemCap() {
        List<FollowUps.FollowUp> unified = FollowUps.unify(java.util.List.of(
                FollowUps.classify("Retry with mode=keyword to force exact BM25 matching."),
                FollowUps.classify("Shorten the query to the essential terms."),
                FollowUps.classify("Remove the product filter and search again."),
                FollowUps.classify("Verify the hit with kb_get_document."),
                FollowUps.classify("The indexed manuals are English."),
                FollowUps.classify("Add product=db2 to scope the search."),
                FollowUps.classify("No answerable evidence for product=db2; provide more context.")));
        assertThat(unified).hasSizeLessThanOrEqualTo(6);
        assertThat(unified).anySatisfy(followUp ->
                assertThat(followUp.text()).contains("product=db2"));
    }
}
