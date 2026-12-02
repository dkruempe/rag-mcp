package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import org.junit.jupiter.api.Test;

/**
 * Reference values are the published Wilson score interval for z = 1.96
 * (e.g. 10/10 → 0.7225, 50/100 → 0.4038..0.5962). The interval must not
 * collapse at 100 % or 0 %, which is exactly where a self-recall sample lands
 * on a healthy index.
 */
class WilsonScoreTest {

    @Test
    void perfectSampleKeepsAUsefulLowerBound() {
        WilsonScore.Interval interval = WilsonScore.of(10, 10);

        assertThat(interval.low()).isCloseTo(0.7225, within(0.0001));
        assertThat(interval.high()).isEqualTo(1.0);
    }

    @Test
    void halfSampleMatchesTheReferenceInterval() {
        WilsonScore.Interval interval = WilsonScore.of(50, 100);

        assertThat(interval.low()).isCloseTo(0.4038, within(0.0001));
        assertThat(interval.high()).isCloseTo(0.5962, within(0.0001));
    }

    @Test
    void emptySampleHasZeroUpperBound() {
        WilsonScore.Interval interval = WilsonScore.of(0, 10);

        assertThat(interval.low()).isEqualTo(0.0);
        assertThat(interval.high()).isCloseTo(0.2775, within(0.0001));
    }

    @Test
    void noTrialsAndOutOfRangeCountsStayInsideTheUnitInterval() {
        assertThat(WilsonScore.of(0, 0)).isEqualTo(new WilsonScore.Interval(0.0, 0.0));

        WilsonScore.Interval over = WilsonScore.of(12, 10);
        assertThat(over.high()).isEqualTo(1.0);
        assertThat(over.low()).isBetween(0.0, 1.0);

        assertThat(WilsonScore.of(-3, 10).low()).isEqualTo(0.0);
    }

    @Test
    void intervalNarrowsAsTheSampleGrows() {
        double small = WilsonScore.of(100, 100).low();
        double large = WilsonScore.of(1000, 1000).low();

        assertThat(large).isGreaterThan(small);
        assertThat(large).isLessThan(1.0);
    }
}
