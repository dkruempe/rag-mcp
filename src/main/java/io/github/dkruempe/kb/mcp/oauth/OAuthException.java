package io.github.dkruempe.kb.mcp.oauth;

/**
 * OAuth error as defined by RFC 6749 section 5.2. The {@code error} value is the
 * machine-readable code the client expects; the description is intentionally
 * generic and never contains request data or secrets.
 */
public class OAuthException extends RuntimeException {

    private final String error;
    private final int status;

    public OAuthException(String error, String description) {
        this(error, description, 400);
    }

    public OAuthException(String error, String description, int status) {
        super(description);
        this.error = error;
        this.status = status;
    }

    public String error() {
        return error;
    }

    public int status() {
        return status;
    }

    public static OAuthException invalidRequest(String description) {
        return new OAuthException("invalid_request", description);
    }

    public static OAuthException invalidClient(String description) {
        return new OAuthException("invalid_client", description, 401);
    }

    public static OAuthException invalidGrant(String description) {
        return new OAuthException("invalid_grant", description);
    }

    public static OAuthException unsupportedGrantType() {
        return new OAuthException("unsupported_grant_type",
                "Only authorization_code and refresh_token are supported");
    }

    public static OAuthException invalidRedirectUri(String description) {
        return new OAuthException("invalid_redirect_uri", description);
    }

    public static OAuthException invalidClientMetadata(String description) {
        return new OAuthException("invalid_client_metadata", description);
    }
}
