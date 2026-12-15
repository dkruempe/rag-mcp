package io.github.dkruempe.kb.store;

/** Optimistic-concurrency conflict on an optimizer policy or run. */
public class OptimizerConflictException extends RuntimeException {

    public OptimizerConflictException(String message) {
        super(message);
    }
}
