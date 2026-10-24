package org.example.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class MmrDiversifierTest {

    private static MmrDiversifier.Candidate candidate(long chunkId, long docId, double relevance,
            String text) {
        return new MmrDiversifier.Candidate(chunkId, docId, relevance, text);
    }

    @Test
    void downRanksNearDuplicatesBelowDiverseCandidates() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "LOCK TABLE acquires an exclusive table lock"),
                candidate(2L, 2L, 0.95, "LOCK TABLE acquires an exclusive table lock"),
                candidate(3L, 3L, 0.9, "configure the mail sender host and port"),
                candidate(4L, 4L, 0.1, "unrelated release notes"));

        List<Long> selected = MmrDiversifier.select(candidates, 0.7, 2, 4);

        assertThat(selected).containsExactly(1L, 3L, 2L, 4L);
    }

    @Test
    void lambdaOneKeepsTheFusedOrder() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "LOCK TABLE acquires an exclusive table lock"),
                candidate(2L, 2L, 0.95, "LOCK TABLE acquires an exclusive table lock"),
                candidate(3L, 3L, 0.9, "configure the mail sender host and port"),
                candidate(4L, 4L, 0.1, "unrelated release notes"));

        assertThat(MmrDiversifier.select(candidates, 1.0, 2, 4))
                .containsExactly(1L, 2L, 3L, 4L);
    }

    @Test
    void equalScoresFallBackToInputOrderAtLambdaOne() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(9L, 1L, 0.5, "alpha beta"),
                candidate(4L, 2L, 0.5, "gamma delta"),
                candidate(7L, 3L, 0.5, "epsilon zeta"));

        assertThat(MmrDiversifier.select(candidates, 1.0, 2, 3))
                .containsExactly(9L, 4L, 7L);
    }

    @Test
    void keepsThePerDocumentCapAsHardLimit() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "LOCK TABLE acquires an exclusive table lock"),
                candidate(2L, 1L, 0.99, "LOCK TABLE acquires an exclusive table lock"),
                candidate(3L, 2L, 0.8, "configure the mail sender host and port"));

        assertThat(MmrDiversifier.select(candidates, 1.0, 1, 3))
                .containsExactly(1L, 3L);
    }

    @Test
    void respectsTopKAndHandlesEmptyInput() {
        List<MmrDiversifier.Candidate> candidates = List.of(
                candidate(1L, 1L, 1.0, "alpha beta"),
                candidate(2L, 2L, 0.9, "gamma delta"));

        assertThat(MmrDiversifier.select(candidates, 0.7, 2, 1)).containsExactly(1L);
        assertThat(MmrDiversifier.select(List.of(), 0.7, 2, 5)).isEmpty();
        assertThat(MmrDiversifier.select(candidates, 0.7, 2, 0)).isEmpty();
    }
}
