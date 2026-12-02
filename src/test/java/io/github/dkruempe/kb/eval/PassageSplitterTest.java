package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class PassageSplitterTest {

    @Test
    void splitsProseAtSentenceTerminators() {
        List<PassageSplitter.Passage> sentences = PassageSplitter.sentences(
                "First sentence. Second one! Third question? No terminator");

        assertThat(sentences).extracting(PassageSplitter.Passage::text).containsExactly(
                "First sentence.", "Second one!", "Third question?", "No terminator");
    }

    @Test
    void doesNotSplitAtAbbreviationsOrDecimals() {
        List<PassageSplitter.Passage> sentences = PassageSplitter.sentences(
                "Use e.g. the SYSTABLES view. The value is 3.5 seconds.");

        assertThat(sentences).extracting(PassageSplitter.Passage::text).containsExactly(
                "Use e.g. the SYSTABLES view.", "The value is 3.5 seconds.");
    }

    @Test
    void windowsStayInsideTheTokenBudgetAndThePassageCap() {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 30; index++) {
            text.append("Sentence ").append(index)
                    .append(" carries several words that fill the window. ");
        }

        List<PassageSplitter.Passage> passages = PassageSplitter.split(text.toString());

        assertThat(passages).isNotEmpty().hasSizeLessThanOrEqualTo(8);
        for (PassageSplitter.Passage passage : passages) {
            assertThat(PassageSplitter.tokens(passage.text()))
                    .isLessThanOrEqualTo(PassageSplitter.MAX_WINDOW_TOKENS);
        }
    }

    @Test
    void cutsAnOverlongSentenceAtWordBoundaries() {
        StringBuilder text = new StringBuilder();
        for (int index = 0; index < 300; index++) {
            text.append("word").append(index).append(' ');
        }

        List<PassageSplitter.Passage> passages = PassageSplitter.split(text.toString());

        assertThat(passages).hasSize(3);
        assertThat(PassageSplitter.tokens(passages.get(0).text()))
                .isEqualTo(PassageSplitter.MAX_WINDOW_TOKENS);
        assertThat(PassageSplitter.tokens(passages.get(2).text())).isEqualTo(60);
        for (PassageSplitter.Passage passage : passages) {
            assertThat(passage.text()).startsWith("word").doesNotStartWith("ord");
        }
    }

    @Test
    void offsetsAddressTheOriginalTextExactly() {
        String text = "First sentence. Second one!\n\nThird paragraph follows here. "
                + "And a final line without punctuation";

        List<PassageSplitter.Passage> passages = PassageSplitter.split(text);

        assertThat(passages).isNotEmpty();
        for (PassageSplitter.Passage passage : passages) {
            assertThat(text.substring(passage.charStart(), passage.charEnd()))
                    .isEqualTo(passage.text());
            assertThat(passage.text()).isEqualTo(passage.text().strip());
        }
    }

    @Test
    void codeAndTableLinesBecomeTheirOwnBlocks() {
        String text = "The catalog stores rows here.\n"
                + "    SELECT NAME FROM SYSIBM.SYSTABLES;\n"
                + "| NAME | TYPE |\n"
                + "Prose continues after the table.";

        List<PassageSplitter.Passage> passages = PassageSplitter.split(text);

        assertThat(passages).extracting(PassageSplitter.Passage::text)
                .contains("SELECT NAME FROM SYSIBM.SYSTABLES;", "| NAME | TYPE |");
        for (PassageSplitter.Passage passage : passages) {
            if (passage.text().contains("SELECT")) {
                assertThat(passage.text()).doesNotContain("catalog stores");
            }
            if (passage.text().contains("TYPE")) {
                assertThat(passage.text()).doesNotContain("Prose continues");
            }
        }
    }

    @Test
    void emptyAndBlankTextYieldNoPassages() {
        assertThat(PassageSplitter.split(null)).isEmpty();
        assertThat(PassageSplitter.split("")).isEmpty();
        assertThat(PassageSplitter.split("  \n\t \n")).isEmpty();
        assertThat(PassageSplitter.sentences(" \n ")).isEmpty();
    }
}
