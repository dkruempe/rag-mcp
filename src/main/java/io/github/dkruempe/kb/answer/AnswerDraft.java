package io.github.dkruempe.kb.answer;

/** Raw generator output. Verification decides whether any of it is shown. */
public record AnswerDraft(String text) {
    public AnswerDraft {
        text = text == null ? "" : text;
    }
}
