package io.github.dkruempe.kb.answer;

import java.util.List;

/** Pluggable answer generator. The deterministic retrieval path never depends on it. */
public interface AnswerProvider {

    String id();

    boolean available();

    AnswerDraft generate(AnswerRequest request);
}
