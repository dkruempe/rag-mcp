package io.github.dkruempe.kb.admin;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class LoginRateLimiterTest {

    private final MutableClock clock = new MutableClock(Instant.parse("2026-11-02T10:00:00Z"));
    private final LoginRateLimiter limiter = new LoginRateLimiter(clock);

    @Test
    void locksAfterFiveFailuresAndReportsTheRetryDelay() {
        for (int i = 0; i < LoginRateLimiter.MAX_FAILURES - 1; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
            assertThat(limiter.isLocked("127.0.0.1", "admin")).isFalse();
        }

        limiter.recordFailure("127.0.0.1", "admin");

        assertThat(limiter.isLocked("127.0.0.1", "admin")).isTrue();
        assertThat(limiter.retryAfter("127.0.0.1", "admin"))
                .isBetween(Duration.ofMinutes(14).plusSeconds(59), Duration.ofMinutes(15));
    }

    @Test
    void successfulLoginClearsTheCounter() {
        for (int i = 0; i < LoginRateLimiter.MAX_FAILURES - 1; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        limiter.recordSuccess("127.0.0.1", "admin");

        assertThat(limiter.isLocked("127.0.0.1", "admin")).isFalse();
        assertThat(limiter.trackedKeys()).isZero();
        // A fresh series of four failures still must not lock.
        for (int i = 0; i < LoginRateLimiter.MAX_FAILURES - 1; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }
        assertThat(limiter.isLocked("127.0.0.1", "admin")).isFalse();
    }

    @Test
    void failuresOutsideTheOneMinuteWindowDoNotAccumulate() {
        for (int i = 0; i < LoginRateLimiter.MAX_FAILURES - 1; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }

        clock.advance(LoginRateLimiter.FAILURE_WINDOW.plusSeconds(1));
        limiter.recordFailure("127.0.0.1", "admin");

        assertThat(limiter.isLocked("127.0.0.1", "admin")).isFalse();
        assertThat(limiter.trackedKeys()).isEqualTo(1);
    }

    @Test
    void lockoutExpiresAndStartsWithACleanCounter() {
        for (int i = 0; i < LoginRateLimiter.MAX_FAILURES; i++) {
            limiter.recordFailure("127.0.0.1", "admin");
        }
        assertThat(limiter.isLocked("127.0.0.1", "admin")).isTrue();

        clock.advance(LoginRateLimiter.LOCKOUT.plusSeconds(1));

        assertThat(limiter.isLocked("127.0.0.1", "admin")).isFalse();
        assertThat(limiter.retryAfter("127.0.0.1", "admin")).isZero();
        limiter.recordFailure("127.0.0.1", "admin");
        assertThat(limiter.isLocked("127.0.0.1", "admin")).isFalse();
    }

    @Test
    void keysAreScopedByRemoteAddressAndCaseInsensitiveUsername() {
        for (int i = 0; i < LoginRateLimiter.MAX_FAILURES; i++) {
            limiter.recordFailure("192.0.2.10", "Admin");
        }

        assertThat(limiter.isLocked("192.0.2.10", "admin")).isTrue();
        assertThat(limiter.isLocked("192.0.2.11", "admin")).isFalse();
        assertThat(limiter.isLocked("192.0.2.10", "other")).isFalse();
    }

    @Test
    void handlesNullAndBlankKeysWithoutThrowing() {
        for (int i = 0; i < LoginRateLimiter.MAX_FAILURES; i++) {
            limiter.recordFailure(null, null);
        }

        assertThat(limiter.isLocked("", " ")).isTrue();
        limiter.recordSuccess(null, " ");
        assertThat(limiter.isLocked("", "")).isFalse();
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
