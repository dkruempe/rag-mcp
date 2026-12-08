package io.github.dkruempe.kb.mcp.oauth;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * In-memory OAuth state for the optional resource-server mode: registered
 * clients, single-use authorization codes, access tokens and refresh tokens.
 *
 * <p>Only hashes of client secrets and tokens are stored, so a heap dump or a
 * debug log cannot replay them. All state is process-local and disappears on
 * restart; a restart therefore also invalidates issued tokens, which is the
 * safe default for a single-process, local-first server.</p>
 */
public class OAuthStore {

    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int MAX_REDIRECT_URIS = 10;

    private final Clock clock;
    private final List<String> supportedScopes;
    private final Duration codeTtl;
    private final Duration accessTtl;
    private final Duration refreshTtl;

    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final Map<String, CodeGrant> codes = new ConcurrentHashMap<>();
    private final Map<String, AccessGrant> accessTokens = new ConcurrentHashMap<>();
    private final Map<String, RefreshGrant> refreshTokens = new ConcurrentHashMap<>();

    public OAuthStore(List<String> supportedScopes, int codeSeconds, int accessSeconds,
            int refreshSeconds) {
        this(Clock.systemUTC(), supportedScopes, codeSeconds, accessSeconds, refreshSeconds);
    }

    OAuthStore(Clock clock, List<String> supportedScopes, int codeSeconds, int accessSeconds,
            int refreshSeconds) {
        this.clock = clock;
        this.supportedScopes = supportedScopes == null || supportedScopes.isEmpty()
                ? List.of("mcp:read") : List.copyOf(supportedScopes);
        this.codeTtl = Duration.ofSeconds(Math.max(10, codeSeconds));
        this.accessTtl = Duration.ofSeconds(Math.max(60, accessSeconds));
        this.refreshTtl = Duration.ofSeconds(Math.max(60, refreshSeconds));
    }

    /** A registered client. {@code secretHash} is {@code null} for public clients. */
    public record Client(String clientId, String clientName, List<String> redirectUris,
            String secretHash, String tokenEndpointAuthMethod, Instant createdAt) {
    }

    /** Client registration result; the secret is returned exactly once. */
    public record Registered(Client client, String clientSecret) {
    }

    /** Fresh token pair; both values are shown exactly once. */
    public record TokenPair(String accessToken, String refreshToken, long expiresIn,
            String scope) {
    }

    /** Validated access token. */
    public record AccessGrant(String clientId, String scope, Instant expiresAt) {
    }

    private record CodeGrant(String clientId, String redirectUri, String challenge, String scope,
            Instant expiresAt) {
    }

    private record RefreshGrant(String clientId, String scope, Instant expiresAt) {
    }

    public List<String> supportedScopes() {
        return supportedScopes;
    }

    /**
     * Registers a client. Redirect URIs must be HTTPS or HTTP on a loopback host
     * (the loopback exception keeps local MCP clients usable without TLS).
     */
    public Registered register(String name, List<String> redirectUris, String authMethod) {
        if (redirectUris == null || redirectUris.isEmpty()) {
            throw OAuthException.invalidRedirectUri("redirect_uris is required");
        }
        if (redirectUris.size() > MAX_REDIRECT_URIS) {
            throw OAuthException.invalidClientMetadata(
                    "At most " + MAX_REDIRECT_URIS + " redirect URIs are accepted");
        }
        List<String> normalized = new ArrayList<>();
        for (String uri : redirectUris) {
            if (!isValidRedirectUri(uri)) {
                throw OAuthException.invalidRedirectUri("redirect_uri must be HTTPS or a "
                        + "loopback HTTP URL without a fragment: " + safeUri(uri));
            }
            normalized.add(uri.strip());
        }
        String method = authMethod == null || authMethod.isBlank()
                ? "client_secret_post" : authMethod.strip().toLowerCase(Locale.ROOT);
        String secret;
        String secretHash;
        if ("none".equals(method)) {
            secret = null;
            secretHash = null;
        } else if ("client_secret_post".equals(method) || "client_secret_basic".equals(method)) {
            secret = randomToken(32);
            secretHash = hash(secret);
        } else {
            throw OAuthException.invalidClientMetadata(
                    "Unsupported token_endpoint_auth_method: " + method);
        }
        String clientId = randomToken(16);
        Client client = new Client(clientId,
                name == null || name.isBlank() ? "MCP client" : name.strip(),
                List.copyOf(normalized), secretHash, method, clock.instant());
        clients.put(clientId, client);
        return new Registered(client, secret);
    }

    public Client client(String clientId) {
        return clientId == null ? null : clients.get(clientId);
    }

    /** Constant-time comparison against the stored secret hash. */
    public boolean verifySecret(Client client, String secret) {
        if (client == null) {
            return false;
        }
        if (client.secretHash() == null) {
            return secret == null || secret.isBlank();
        }
        if (secret == null || secret.isBlank()) {
            return false;
        }
        return MessageDigest.isEqual(client.secretHash().getBytes(StandardCharsets.US_ASCII),
                hash(secret).getBytes(StandardCharsets.US_ASCII));
    }

    /** Creates a single-use authorization code for a validated request. */
    public String issueCode(String clientId, String redirectUri, String challenge, String scope) {
        prune();
        String code = randomToken(24);
        codes.put(code, new CodeGrant(clientId, redirectUri, challenge, scope,
                clock.instant().plus(codeTtl)));
        return code;
    }

    /**
     * Consumes an authorization code and verifies client binding, redirect URI
     * and the PKCE verifier. A code is removed before validation, so a replayed
     * code fails even when the first exchange was rejected.
     *
     * @return the scope granted with the code
     */
    public String consumeCode(String code, String clientId, String redirectUri, String verifier) {
        CodeGrant grant = code == null ? null : codes.remove(code);
        if (grant == null) {
            throw OAuthException.invalidGrant("Authorization code is unknown or already used");
        }
        if (!clock.instant().isBefore(grant.expiresAt())) {
            throw OAuthException.invalidGrant("Authorization code has expired");
        }
        if (!grant.clientId().equals(clientId) || !grant.redirectUri().equals(redirectUri)) {
            throw OAuthException.invalidGrant("Authorization code was not issued to this client");
        }
        if (!verifyChallenge(verifier, grant.challenge())) {
            throw OAuthException.invalidGrant("PKCE verification failed");
        }
        return grant.scope();
    }

    public TokenPair issueTokens(String clientId, String scope) {
        prune();
        String access = randomToken(32);
        String refresh = randomToken(32);
        Instant now = clock.instant();
        accessTokens.put(hash(access), new AccessGrant(clientId, scope, now.plus(accessTtl)));
        refreshTokens.put(hash(refresh), new RefreshGrant(clientId, scope, now.plus(refreshTtl)));
        return new TokenPair(access, refresh, accessTtl.toSeconds(), scope);
    }

    /** Returns the grant for a live access token, or {@code null}. */
    public AccessGrant validateAccess(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        String key = hash(token.strip());
        AccessGrant grant = accessTokens.get(key);
        if (grant == null) {
            return null;
        }
        if (!clock.instant().isBefore(grant.expiresAt())) {
            accessTokens.remove(key);
            return null;
        }
        return grant;
    }

    /** Rotates a refresh token: the presented token is invalidated immediately. */
    public TokenPair refresh(String refreshToken, String clientId) {
        RefreshGrant grant = refreshToken == null ? null
                : refreshTokens.remove(hash(refreshToken.strip()));
        if (grant == null) {
            throw OAuthException.invalidGrant("Refresh token is unknown or already used");
        }
        if (!clock.instant().isBefore(grant.expiresAt())) {
            throw OAuthException.invalidGrant("Refresh token has expired");
        }
        if (!grant.clientId().equals(clientId)) {
            throw OAuthException.invalidGrant("Refresh token was not issued to this client");
        }
        return issueTokens(grant.clientId(), grant.scope());
    }

    public boolean supportsScope(String scope) {
        if (scope == null || scope.isBlank()) {
            return false;
        }
        for (String requested : scope.strip().split("\\s+")) {
            if (!supportedScopes.contains(requested)) {
                return false;
            }
        }
        return true;
    }

    /** OAuth 2.1 requires PKCE with S256; plain is deliberately not supported. */
    public static boolean isValidChallenge(String challenge, String method) {
        return challenge != null && !challenge.isBlank()
                && (method == null || "S256".equalsIgnoreCase(method));
    }

    static boolean verifyChallenge(String verifier, String challenge) {
        if (verifier == null || challenge == null) {
            return false;
        }
        if (verifier.length() < 43 || verifier.length() > 128
                || !verifier.matches("[A-Za-z0-9\\-._~]+")) {
            return false;
        }
        String computed = Base64.getUrlEncoder().withoutPadding().encodeToString(
                digest(verifier.getBytes(StandardCharsets.US_ASCII)));
        return MessageDigest.isEqual(computed.getBytes(StandardCharsets.US_ASCII),
                challenge.getBytes(StandardCharsets.US_ASCII));
    }

    static boolean isValidRedirectUri(String value) {
        if (value == null || value.isBlank() || hasControlCharacters(value)) {
            return false;
        }
        URI uri;
        try {
            uri = URI.create(value.strip());
        } catch (IllegalArgumentException e) {
            return false;
        }
        if (!uri.isAbsolute() || uri.getHost() == null || uri.getFragment() != null) {
            return false;
        }
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        if ("https".equals(scheme)) {
            return true;
        }
        return "http".equals(scheme) && isLoopback(uri.getHost());
    }

    private static boolean isLoopback(String host) {
        String value = host.toLowerCase(Locale.ROOT);
        if (value.startsWith("[") && value.endsWith("]")) {
            value = value.substring(1, value.length() - 1);
        }
        return "localhost".equals(value) || "127.0.0.1".equals(value)
                || "::1".equals(value) || "0:0:0:0:0:0:0:1".equals(value);
    }

    private static boolean hasControlCharacters(String value) {
        for (int i = 0; i < value.length(); i++) {
            if (Character.isISOControl(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static String safeUri(String value) {
        if (value == null) {
            return "";
        }
        return value.length() > 120 ? value.substring(0, 120) + "…" : value;
    }

    private void prune() {
        Instant now = clock.instant();
        codes.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
        accessTokens.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
        refreshTokens.entrySet().removeIf(entry -> !now.isBefore(entry.getValue().expiresAt()));
    }

    private static String randomToken(int bytes) {
        byte[] buffer = new byte[bytes];
        RANDOM.nextBytes(buffer);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
    }

    private static String hash(String value) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(digest(value.getBytes(StandardCharsets.UTF_8)));
    }

    private static byte[] digest(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    /** Test/diagnostic hook: number of live client registrations. */
    public int clientCount() {
        return clients.size();
    }

    /** Test/diagnostic hook: whether an access token hash is still stored. */
    boolean isAccessTokenLive(String token) {
        return validateAccess(token) != null;
    }

    /** Test helper mirroring the private grant lookup. */
    Optional<String> codeScope(String code) {
        CodeGrant grant = code == null ? null : codes.get(code);
        return grant == null ? Optional.empty() : Optional.of(grant.scope());
    }
}
