package io.github.dkruempe.kb.config;

import java.nio.file.Path;

/**
 * Signals that another kb process already owns the lock for the same home.
 */
public class KbInstanceLockException extends IllegalStateException {

    private final Path home;

    public KbInstanceLockException(Path home) {
        super("Another kb instance is running for this home: " + home
                + ". Stop it or use another KB_HOME.");
        this.home = home;
    }

    public KbInstanceLockException(Path home, Throwable cause) {
        super("Another kb instance is running for this home: " + home
                + ". Stop it or use another KB_HOME.", cause);
        this.home = home;
    }

    public Path home() {
        return home;
    }
}
