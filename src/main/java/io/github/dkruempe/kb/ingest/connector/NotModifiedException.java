package io.github.dkruempe.kb.ingest.connector;

/**
 * Signals that a conditional fetch received HTTP 304. The document is
 * unchanged; the processor turns this into {@code UnchangedDocument} without
 * parsing or writing content.
 */
public class NotModifiedException extends ConnectorException {

    public NotModifiedException(String message) {
        super(message);
    }
}
