package io.github.dkruempe.kb.store;

/** Signals a stale {@code expectedRev} or a concurrent insert of a ranking profile. */
public class RankingProfileConflictException extends RuntimeException {

    public RankingProfileConflictException(String message) {
        super(message);
    }
}
