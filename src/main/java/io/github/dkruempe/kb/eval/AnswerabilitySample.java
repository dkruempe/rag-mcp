package io.github.dkruempe.kb.eval;

import io.github.dkruempe.kb.search.Answerability;
import io.github.dkruempe.kb.search.AnswerabilityFeatures;

/**
 * One labelled row for answerability calibration: a gold question whose
 * expected passage was found in the top 10 (positive), or a verified negative
 * probe (negative).
 *
 * <p>{@code v2} is null when the index could not supply term statistics;
 * {@code strict} is null when the run did not request explanations. Rows
 * without {@code features} cannot train the fitted gate and are reported as
 * skipped instead of silently dropped.
 */
public record AnswerabilitySample(
        String id,
        boolean positive,
        Answerability.Verdict v1,
        Answerability.Verdict v2,
        Answerability.Verdict mixed,
        Answerability.Verdict strict,
        AnswerabilityFeatures features) {

    public boolean hasFeatures() {
        return features != null;
    }

    public boolean v1Answerable() {
        return v1 != null && v1.answerable();
    }

    public boolean v2Answerable() {
        return v2 != null ? v2.answerable() : v1Answerable();
    }

    public boolean mixedAnswerable() {
        return mixed != null ? mixed.answerable() : v1Answerable();
    }

    public boolean strictAnswerable() {
        return strict != null ? strict.answerable() : mixedAnswerable();
    }

    /** Score used to rank this row for the mixed gate. */
    public double mixedScore() {
        return mixed != null ? mixed.confidence() : v1Score();
    }

    /** Score used to rank this row for the strict gate. */
    public double strictScore() {
        return strict != null ? strict.confidence() : mixedScore();
    }

    private double v1Score() {
        return v1 == null ? 0.0 : v1.confidence();
    }
}
