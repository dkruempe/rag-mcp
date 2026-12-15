package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;

import org.junit.jupiter.api.Test;

class EvalRunnerNegativeCountsTest {

    @Test
    void strictFalsePositiveRateUsesTheStrictSample() {
        EvalRunner.NegativeCounts counts = new EvalRunner.NegativeCounts(10, 6, 8,
                List.of("fp-1", "fp-2", "fp-3", "fp-4"));

        assertThat(counts.falsePositiveRate()).isEqualTo(0.4);
        assertThat(counts.strictFalsePositiveRate()).isEqualTo(0.2);
    }

    @Test
    void strictFalsePositiveRateIsZeroWithoutProbes() {
        EvalRunner.NegativeCounts counts = new EvalRunner.NegativeCounts(0, 0, 0, List.of());

        assertThat(counts.strictFalsePositiveRate()).isZero();
    }
}
