package io.github.dkruempe.kb.mcp;

/**
 * Safe failure of an admin ingest launch. The message is shown to the MCP client,
 * so it never contains exception details, paths or secrets.
 */
public class AdminIngestException extends RuntimeException {

    public AdminIngestException(String message) {
        super(message);
    }

    public AdminIngestException(String message, Throwable cause) {
        super(message, cause);
    }
}
