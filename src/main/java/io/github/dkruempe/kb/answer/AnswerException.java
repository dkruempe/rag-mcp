package io.github.dkruempe.kb.answer;

/** Provider failure that must fall back to evidence, never to a guessed answer. */
public class AnswerException extends RuntimeException {
    public AnswerException(String message) {
        super(message);
    }

    public AnswerException(String message, Throwable cause) {
        super(message, cause);
    }
}
