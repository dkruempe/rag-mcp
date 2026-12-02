package io.github.dkruempe.kb.ingest.connector;

/**
 * Connector failure that is worth retrying (HTTP 408/429/5xx, network I/O).
 * Permanent failures stay {@link ConnectorException}.
 */
public class TransientConnectorException extends ConnectorException {

    public TransientConnectorException(String message) {
        super(message);
    }

    public TransientConnectorException(String message, Throwable cause) {
        super(message, cause);
    }
}
