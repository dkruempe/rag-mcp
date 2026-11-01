package org.example.kb.index;

import java.util.List;

/**
 * Optional vocabulary access for query correction. Search implementations that
 * can enumerate their title and heading terms implement this in addition to
 * {@link SearchIndex}; callers must check {@code instanceof} so existing fakes
 * and alternative indexes keep working unchanged.
 */
public interface TermVocabulary {

    /**
     * Candidate terms from the indexed title and heading vocabulary for the
     * given tokens. Implementations may return more than the caller uses; the
     * corrector bounds and ranks them.
     */
    List<String> suggest(List<String> tokens);

    /**
     * Document frequency of a term across the vocabulary fields. The default 0
     * keeps the interface usable as a functional test double; a tie then counts
     * as ambiguous, which is the safe outcome.
     */
    default int docFreq(String term) {
        return 0;
    }
}
