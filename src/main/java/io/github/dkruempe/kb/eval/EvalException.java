package io.github.dkruempe.kb.eval;

/** Invalid or unreadable evaluation input. */
public class EvalException extends RuntimeException {

    public EvalException(String message) {
        super(message);
    }

    public EvalException(String message, Throwable cause) {
        super(message, cause);
    }
}
