package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

/**
 * The opt-in probe verifier must not certify an anchor inside a longer word.
 * "REPLACE KEEP" was reported present because the passage said "REPLACE
 * KEEPD"; that made a valid near-miss look stale.
 */
class AnswerabilityProbeVerificationContainsTest {

    @Test
    void plainWordRequiresWholeWordBoundaries() {
        assertThat(AnswerabilityProbeVerificationTest.contains(
                "the type 5120 record is documented", "type 512")).isFalse();
        assertThat(AnswerabilityProbeVerificationTest.contains(
                "the type 512 record is documented", "type 512")).isTrue();
    }

    @Test
    void multiWordAnchorRequiresBoundaries() {
        assertThat(AnswerabilityProbeVerificationTest.contains(
                "LOAD ... REPLACE KEEPD is invalid", "REPLACE KEEP")).isFalse();
        assertThat(AnswerabilityProbeVerificationTest.contains(
                "LOAD ... REPLACE KEEP is invalid", "REPLACE KEEP")).isTrue();
    }

    @Test
    void separatorVariantsStillMatch() {
        assertThat(AnswerabilityProbeVerificationTest.contains(
                "set spring.mvc.view.prefix in the configuration",
                "mvc.view.prefix")).isTrue();
        assertThat(AnswerabilityProbeVerificationTest.contains(
                "set spring mvc view prefix in the configuration",
                "mvc.view.prefix")).isTrue();
    }
}
