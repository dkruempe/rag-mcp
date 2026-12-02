package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import org.junit.jupiter.api.Test;

class EvalSplitTest {

    private final List<EvalQuestion> questions = questions(40);

    @Test
    void tuneAndValidateAreDisjointAndCoverEveryQuestion() {
        List<String> tune = ids(EvalSplit.filter(questions, "tune", 42L));
        List<String> validate = ids(EvalSplit.filter(questions, "validate", 42L));

        assertThat(tune).isNotEmpty();
        assertThat(validate).isNotEmpty();
        Set<String> combined = new HashSet<>(tune);
        combined.addAll(validate);
        assertThat(combined).containsExactlyInAnyOrderElementsOf(ids(questions));
        assertThat(tune).doesNotContainAnyElementsOf(validate);
    }

    @Test
    void sameSeedAlwaysAssignsTheSameHalf() {
        assertThat(ids(EvalSplit.filter(questions, "tune", 42L)))
                .containsExactlyElementsOf(ids(EvalSplit.filter(questions, "tune", 42L)));
        assertThat(ids(EvalSplit.filter(questions, "validate", 42L)))
                .containsExactlyElementsOf(ids(EvalSplit.filter(questions, "validate", 42L)));
    }

    @Test
    void otherSeedsStayDeterministic() {
        // A different seed may or may not move a question; only determinism is required.
        assertThat(ids(EvalSplit.filter(questions, "tune", 7L)))
                .containsExactlyElementsOf(ids(EvalSplit.filter(questions, "tune", 7L)));
        assertThat(ids(EvalSplit.filter(questions, "tune", 7L)))
                .doesNotContainAnyElementsOf(ids(EvalSplit.filter(questions, "validate", 7L)));
    }

    @Test
    void offKeepsEveryQuestion() {
        assertThat(ids(EvalSplit.filter(questions, "off", 42L)))
                .containsExactlyElementsOf(ids(questions));
        assertThat(ids(EvalSplit.filter(questions, null, 42L)))
                .containsExactlyElementsOf(ids(questions));
    }

    @Test
    void rejectsUnknownValue() {
        assertThatThrownBy(() -> EvalSplit.filter(questions, "half", 42L))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("kb.eval.split")
                .hasMessageContaining("half")
                .hasMessageContaining("tune");
    }

    private static List<String> ids(List<EvalQuestion> questions) {
        return questions.stream().map(EvalQuestion::id).toList();
    }

    private static List<EvalQuestion> questions(int count) {
        List<EvalQuestion> questions = new ArrayList<>(count);
        for (int index = 1; index <= count; index++) {
            String id = String.format("q-%02d", index);
            questions.add(new EvalQuestion(id, "question " + index,
                    EvalQuestion.Category.NATURAL_EN, "docs", null, id + ".adoc",
                    null, null, List.of()));
        }
        return questions;
    }
}
