package io.github.dkruempe.kb.search;

/**
 * Search failure with a machine-readable code so MCP clients can react without
 * parsing the human message.
 */
public class SearchException extends RuntimeException {

    /** The user text could not be interpreted as a search expression. */
    public static final String INVALID_QUERY = "invalid_query";
    /** The index or embedding backend failed (not the caller's input). */
    public static final String BACKEND_ERROR = "search_backend_error";

    private final String code;

    public SearchException(String message, Throwable cause) {
        this(BACKEND_ERROR, message, cause);
    }

    public SearchException(String code, String message, Throwable cause) {
        super(message, cause);
        this.code = code == null || code.isBlank() ? BACKEND_ERROR : code;
    }

    public SearchException(String code, String message) {
        this(code, message, null);
    }

    public String code() {
        return code;
    }
}
