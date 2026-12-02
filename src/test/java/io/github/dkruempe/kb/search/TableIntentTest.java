package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Map;

import io.github.dkruempe.kb.index.SearchIndex;
import org.junit.jupiter.api.Test;

class TableIntentTest {

    private static SearchIndex.TermStats stats() {
        return new SearchIndex.TermStats(1000, Map.of(
                "intercom", 2,
                "adapter", 3,
                "sqlf_ktn_cpuspeed", 2,
                "mon_get_cf", 3,
                "explain_operator", 4,
                "evaluate", 900,
                "perform", 800));
    }

    private static boolean lookup(String query) {
        return TableIntent.lookup(TableIntent.prefilter(query), stats(), 0.002);
    }

    @Test
    void activatesShortCellLookups() {
        assertThat(lookup("What is INTERCOM?")).isTrue();
        assertThat(lookup("What is SQLF_KTN_CPUSPEED?")).isTrue();
        assertThat(lookup("What is MON_GET_CF?")).isTrue();
    }

    @Test
    void activatesLookupWordAndIdentifierShapes() {
        assertThat(lookup("Which value is documented for Adapter?")).isTrue();
        assertThat(lookup("Which columns are in the EXPLAIN_OPERATOR table?")).isTrue();
        assertThat(lookup("Which property activates spring.profiles.active?")).isTrue();
    }

    @Test
    void keepsOrdinaryQuestionsOnTheNormalPath() {
        assertThat(lookup("How does CICS handle abends in an application program?")).isFalse();
        assertThat(lookup("What is a transaction?")).isFalse();
        assertThat(lookup("How do I lock a table explicitly?")).isFalse();
        assertThat(lookup("What does SQLCODE -803 mean?")).isFalse();
        assertThat(lookup("What does the DISP parameter on a DD statement control?")).isFalse();
    }

    @Test
    void rareCommonCommandWordsDoNotActivate() {
        assertThat(lookup("What is EVALUATE?")).isFalse();
        assertThat(lookup("What is PERFORM?")).isFalse();
    }

    @Test
    void punctuationOnlyTokensDoNotActivateWithoutIndexEvidence() {
        assertThat(lookup("What is X'C5'?")).isFalse();
        assertThat(lookup("What is DL/I?")).isFalse();
        assertThat(lookup("What is 8 PB?")).isFalse();
    }

    @Test
    void missingStatisticsFallsBackToCheapRules() {
        assertThat(TableIntent.lookup(TableIntent.prefilter("Which value is documented for Adapter?"),
                SearchIndex.TermStats.UNAVAILABLE, 0.002)).isTrue();
        assertThat(TableIntent.lookup(TableIntent.prefilter("What is INTERCOM?"),
                SearchIndex.TermStats.UNAVAILABLE, 0.002)).isFalse();
    }
}
