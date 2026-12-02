package io.github.dkruempe.kb.eval;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Root of an evaluation file. {@code version} is reserved for future format
 * changes; loader assigns missing question ids.
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record EvalQuestionSet(Integer version, List<EvalQuestion> questions) {

    public EvalQuestionSet {
        if (questions == null || questions.isEmpty()) {
            throw new IllegalArgumentException("questions must not be empty");
        }
        questions = List.copyOf(questions);
    }
}
