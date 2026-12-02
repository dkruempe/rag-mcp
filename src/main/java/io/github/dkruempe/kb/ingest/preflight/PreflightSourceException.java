package io.github.dkruempe.kb.ingest.preflight;

/**
 * The requested source cannot be preflighted: it is unknown, disabled, or no
 * enabled source exists at all. This is a caller/configuration error (exit 2),
 * not a connector failure.
 */
public class PreflightSourceException extends RuntimeException {

    public PreflightSourceException(String message) {
        super(message);
    }
}
