package io.github.dkruempe.kb.answer;

import java.util.List;

/** Question plus the exact evidence bundle the model may use. */
public record AnswerRequest(String question, List<Evidence> evidence, int maxTokens) {

    public AnswerRequest {
        evidence = evidence == null ? List.of() : List.copyOf(evidence);
    }
}
