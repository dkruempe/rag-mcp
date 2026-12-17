package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

class EvalQuestionTest {

    @Test
    void rejectsBlankMustContainTerms() {
        assertThatThrownBy(() -> question(List.of(" ")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must_contain_terms");
        assertThatThrownBy(() -> question(Arrays.asList("exclusive", null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must_contain_terms");
    }

    @Test
    void stripsMustContainTermsAndKeepsOtherValidation() {
        EvalQuestion question = question(List.of("  exclusive "));
        assertThat(question.mustContainTerms()).containsExactly("exclusive");

        assertThatThrownBy(() -> new EvalQuestion("id", " ", EvalQuestion.Category.NATURAL_EN,
                "docs", null, "a.adoc", null, null, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("question");
        assertThatThrownBy(() -> new EvalQuestion("id", "q", EvalQuestion.Category.NATURAL_EN,
                " ", null, "a.adoc", null, null, List.of()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("source");
    }

    private static EvalQuestion question(List<String> terms) {
        return new EvalQuestion("id", "How do I lock a table?",
                EvalQuestion.Category.NATURAL_EN, "docs", null, "a.adoc", null, "LOCK TABLE",
                terms);
    }
}
