package io.github.dkruempe.kb.ingest;

/**
 * Signals that a discovery run has nothing to ingest (no enabled sources or no
 * candidates). The batch job must end FAILED instead of a green COMPLETED with an
 * empty index.
 */
public class NoWorkException extends RuntimeException {

    public NoWorkException(String message) {
        super(message);
    }
}
