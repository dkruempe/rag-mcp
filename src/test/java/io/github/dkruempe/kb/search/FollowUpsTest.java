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
    void blankSuggestionsNeverReachTheCaller() {
        assertThat(FollowUps.unifyStrings(java.util.Arrays.asList(null, "  ", ""))).isEmpty();
    }
}
