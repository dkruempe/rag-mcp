package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class PairedBootstrapTest {

    @Test
    void identicalSamplesGiveAZeroInterval() {
        double[] sample = {1.0, 0.5, 0.0, 0.25};

        PairedBootstrap.Interval interval = PairedBootstrap.meanDifference(sample, sample);

        assertThat(interval.mean()).isZero();
        assertThat(interval.low()).isZero();
        assertThat(interval.high()).isZero();
        assertThat(interval.excludesZero()).isFalse();
    }

    @Test
    void aConstantShiftIsDetectedWithoutSpread() {
        double[] candidate = {1.0, 1.0, 1.0, 1.0};
        double[] baseline = {0.5, 0.5, 0.5, 0.5};

        PairedBootstrap.Interval interval = PairedBootstrap.meanDifference(candidate, baseline);

        assertThat(interval.mean()).isEqualTo(0.5);
        assertThat(interval.low()).isEqualTo(0.5);
        assertThat(interval.high()).isEqualTo(0.5);
        assertThat(interval.excludesZero()).isTrue();
    }

    @Test
    void intervalBracketsTheObservedMean() {
        double[] candidate = {1.0, 0.0, 1.0, 0.0, 1.0, 0.0, 0.0, 1.0};
        double[] baseline = {0.0, 0.0, 1.0, 0.0, 0.0, 0.0, 1.0, 0.0};

        PairedBootstrap.Interval interval = PairedBootstrap.meanDifference(
                candidate, baseline, 2_000, 7L);

        assertThat(interval.mean()).isEqualTo(0.25);
        assertThat(interval.low()).isLessThanOrEqualTo(interval.mean());
        assertThat(interval.high()).isGreaterThanOrEqualTo(interval.mean());
    }

    @Test
    void emptySamplesGiveAZeroInterval() {
        PairedBootstrap.Interval interval = PairedBootstrap.meanDifference(
                new double[0], new double[0]);

        assertThat(interval.mean()).isZero();
        assertThat(interval.excludesZero()).isFalse();
    }

    @Test
    void unpairedLengthsAreRejected() {
        assertThatThrownBy(() -> PairedBootstrap.meanDifference(
                new double[] {1.0}, new double[] {1.0, 0.0}))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
