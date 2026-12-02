package io.github.dkruempe.kb.admin;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Locale;
import java.util.Map;

/**
 * In-memory throttling for failed admin logins, keyed by remote address and
 * username. The state lives only in this process: a restart clears all
 * lockouts, and a multi-instance deployment would throttle per instance.
 *
 * <p>Five failures inside one minute lock the key for fifteen minutes. The
 * sixth attempt is rejected before authentication runs. A successful login
 * clears the counter. The key is only an opaque bucket: neither the rejection
 * message nor the HTTP response reveals whether the username exists.</p>
 *
 * <p>All state transitions are guarded by the instance monitor. Admin login
 * traffic is tiny (one request per sign-in), so a single lock is cheaper and
 * easier to reason about than per-entry locking.</p>
 */
public class LoginRateLimiter {

    static final int MAX_FAILURES = 5;
    static final Duration FAILURE_WINDOW = Duration.ofMinutes(1);
    static final Duration LOCKOUT = Duration.ofMinutes(15);

    /** Bounds memory if an attacker rotates usernames or source addresses. */
    private static final int MAX_TRACKED_KEYS = 10_000;

    private final Clock clock;
    private final Map<String, Attempt> attempts = new HashMap<>();

    public LoginRateLimiter() {
        this(Clock.systemUTC());
    }

    LoginRateLimiter(Clock clock) {
        this.clock = clock;
    }

    /** True while the key is locked out; expired state is discarded lazily. */
    public synchronized boolean isLocked(String remoteAddress, String username) {
        String key = key(remoteAddress, username);
        Attempt attempt = attempts.get(key);
        if (attempt == null) {
            return false;
        }
        Instant now = clock.instant();
        if (expired(attempt, now)) {
            attempts.remove(key);
            return false;
        }
        return attempt.lockedUntil != null && now.isBefore(attempt.lockedUntil);
    }

    /** Remaining lockout time, or {@link Duration#ZERO} when not locked. */
    public synchronized Duration retryAfter(String remoteAddress, String username) {
        String key = key(remoteAddress, username);
        Attempt attempt = attempts.get(key);
        if (attempt == null) {
            return Duration.ZERO;
        }
        Instant now = clock.instant();
        if (expired(attempt, now)) {
            attempts.remove(key);
            return Duration.ZERO;
        }
        if (attempt.lockedUntil == null) {
            return Duration.ZERO;
        }
        return Duration.between(now, attempt.lockedUntil);
    }

    /** Counts one failed authentication and locks the key on the fifth failure. */
    public synchronized void recordFailure(String remoteAddress, String username) {
        if (attempts.size() >= MAX_TRACKED_KEYS) {
            pruneExpired(clock.instant());
        }
        String key = key(remoteAddress, username);
        Instant now = clock.instant();
        Attempt attempt = attempts.get(key);
        if (attempt == null || expired(attempt, now)) {
            attempt = new Attempt(now);
            attempts.put(key, attempt);
        }
        attempt.failures++;
        if (attempt.failures >= MAX_FAILURES) {
            attempt.lockedUntil = now.plus(LOCKOUT);
        }
    }

    /** Clears the counter after a successful login. */
    public synchronized void recordSuccess(String remoteAddress, String username) {
        attempts.remove(key(remoteAddress, username));
    }

    /** Drops all state; used by tests and by an operator-triggered reset. */
    synchronized void clear() {
        attempts.clear();
    }

    synchronized int trackedKeys() {
        return attempts.size();
    }

    private void pruneExpired(Instant now) {
        Iterator<Map.Entry<String, Attempt>> iterator = attempts.entrySet().iterator();
        while (iterator.hasNext()) {
            if (expired(iterator.next().getValue(), now)) {
                iterator.remove();
            }
        }
    }

    private static boolean expired(Attempt attempt, Instant now) {
        if (attempt.lockedUntil != null) {
            return !now.isBefore(attempt.lockedUntil);
        }
        return !now.isBefore(attempt.windowStart.plus(FAILURE_WINDOW));
    }

    private static String key(String remoteAddress, String username) {
        String remote = remoteAddress == null ? "" : remoteAddress.strip();
        // Usernames are matched case-insensitively so "Admin" cannot buy a
        // second bucket; authentication itself stays case-sensitive.
        String user = username == null ? "" : username.strip().toLowerCase(Locale.ROOT);
        return remote + "|" + user;
    }

    private static final class Attempt {
        private final Instant windowStart;
        private int failures;
        private Instant lockedUntil;

        private Attempt(Instant windowStart) {
            this.windowStart = windowStart;
        }
    }
}
