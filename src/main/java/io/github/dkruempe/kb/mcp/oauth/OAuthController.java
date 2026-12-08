package io.github.dkruempe.kb.mcp.oauth;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.admin.LoginRateLimiter;
import io.github.dkruempe.kb.config.KbProperties;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.util.HtmlUtils;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Optional OAuth 2.1 authorization server for the MCP endpoint.
 *
 * <p>This is deliberately small: authorization-code flow with PKCE (S256 only),
 * refresh tokens and dynamic client registration. It exists so directory
 * clients that require OAuth can connect, not as a general identity provider.
 * The bearer token from {@code KB_MCP_TOKEN} keeps working unchanged and stays
 * the default for local use.</p>
 *
 * <p>All state is in memory and disappears on restart; registered clients and
 * refresh tokens must be recreated after a restart.</p>
 */
@RestController
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "kb.mcp.oauth.enabled", havingValue = "true")
public class OAuthController {

    private static final String AUTHORIZE_PATH = "/oauth/authorize";
    private static final String TOKEN_PATH = "/oauth/token";
    private static final String REGISTER_PATH = "/oauth/register";

    private static final Logger log = LoggerFactory.getLogger(OAuthController.class);

    private final OAuthStore store;
    private final KbProperties properties;
    private final LoginRateLimiter limiter = new LoginRateLimiter();

    public OAuthController(OAuthStore store, KbProperties properties) {
        this.store = store;
        this.properties = properties;
    }

    @GetMapping(value = "/.well-known/oauth-authorization-server",
            produces = MediaType.APPLICATION_JSON_VALUE)
    public Map<String, Object> metadata(HttpServletRequest request) {
        String issuer = issuer(request);
        Map<String, Object> metadata = new LinkedHashMap<>();
        metadata.put("issuer", issuer);
        metadata.put("authorization_endpoint", issuer + AUTHORIZE_PATH);
        metadata.put("token_endpoint", issuer + TOKEN_PATH);
        metadata.put("registration_endpoint", issuer + REGISTER_PATH);
        metadata.put("scopes_supported", store.supportedScopes());
        metadata.put("response_types_supported", List.of("code"));
        metadata.put("grant_types_supported", List.of("authorization_code", "refresh_token"));
        metadata.put("code_challenge_methods_supported", List.of("S256"));
        metadata.put("token_endpoint_auth_methods_supported",
                List.of("none", "client_secret_post", "client_secret_basic"));
        metadata.put("service_documentation",
                "https://github.com/dkruempe/rag-mcp/blob/main/docs/MCP-TOOLS.md");
        return metadata;
    }

    @PostMapping(value = REGISTER_PATH, consumes = MediaType.APPLICATION_JSON_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> register(
            @RequestBody Map<String, Object> body) {
        List<String> redirectUris = stringList(body.get("redirect_uris"));
        List<String> grantTypes = stringList(body.get("grant_types"));
        if (!grantTypes.isEmpty()
                && !List.of("authorization_code", "refresh_token").containsAll(grantTypes)) {
            return error("invalid_client_metadata",
                    "Only authorization_code and refresh_token are supported");
        }
        List<String> responseTypes = stringList(body.get("response_types"));
        if (!responseTypes.isEmpty() && !responseTypes.equals(List.of("code"))) {
            return error("invalid_client_metadata", "Only response_type=code is supported");
        }
        Object method = body.get("token_endpoint_auth_method");
        OAuthStore.Registered registered;
        try {
            registered = store.register(string(body.get("client_name")), redirectUris,
                    method == null ? null : String.valueOf(method));
        } catch (OAuthException e) {
            return error(e.error(), e.getMessage());
        }
        OAuthStore.Client client = registered.client();
        Map<String, Object> response = new LinkedHashMap<>();
        response.put("client_id", client.clientId());
        response.put("client_id_issued_at", client.createdAt().getEpochSecond());
        if (registered.clientSecret() != null) {
            response.put("client_secret", registered.clientSecret());
            response.put("client_secret_expires_at", 0);
        }
        response.put("client_name", client.clientName());
        response.put("redirect_uris", client.redirectUris());
        response.put("grant_types", List.of("authorization_code", "refresh_token"));
        response.put("response_types", List.of("code"));
        response.put("token_endpoint_auth_method", client.tokenEndpointAuthMethod());
        response.put("scope", String.join(" ", store.supportedScopes()));
        return ResponseEntity.status(HttpStatus.CREATED)
                .cacheControl(CacheControl.noStore())
                .body(response);
    }

    @GetMapping(value = AUTHORIZE_PATH, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> authorizePage(HttpServletRequest request,
            @RequestParam(required = false) String response_type,
            @RequestParam(required = false) String client_id,
            @RequestParam(required = false) String redirect_uri,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String code_challenge,
            @RequestParam(required = false) String code_challenge_method,
            @RequestParam(required = false) String scope) {
        String error = validateAuthorize(response_type, client_id, redirect_uri, code_challenge,
                code_challenge_method, scope);
        if (error != null) {
            return authorizeError(client_id, redirect_uri, state, "invalid_request", error);
        }
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore())
                .contentType(MediaType.TEXT_HTML)
                .body(consentPage(client_id, redirect_uri, state, code_challenge, scope, null));
    }

    @PostMapping(value = AUTHORIZE_PATH, produces = MediaType.TEXT_HTML_VALUE)
    public ResponseEntity<String> authorize(HttpServletRequest request,
            @RequestParam(required = false) String response_type,
            @RequestParam(required = false) String client_id,
            @RequestParam(required = false) String redirect_uri,
            @RequestParam(required = false) String state,
            @RequestParam(required = false) String code_challenge,
            @RequestParam(required = false) String code_challenge_method,
            @RequestParam(required = false) String scope,
            @RequestParam(name = "password", required = false) String password) {
        String remote = request.getRemoteAddr();
        if (limiter.isLocked(remote, "oauth")) {
            return ResponseEntity.status(HttpStatus.TOO_MANY_REQUESTS)
                    .contentType(MediaType.TEXT_HTML)
                    .body(errorPage("Too many failed attempts. Try again later."));
        }
        String error = validateAuthorize(response_type, client_id, redirect_uri, code_challenge,
                code_challenge_method, scope);
        if (error != null) {
            return authorizeError(client_id, redirect_uri, state, "invalid_request", error);
        }
        if (!passwordMatches(password)) {
            limiter.recordFailure(remote, "oauth");
            return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                    .cacheControl(CacheControl.noStore())
                    .contentType(MediaType.TEXT_HTML)
                    .body(consentPage(client_id, redirect_uri, state, code_challenge,
                            defaultScope(scope), "Wrong password"));
        }
        limiter.recordSuccess(remote, "oauth");
        String code = store.issueCode(client_id, redirect_uri, code_challenge,
                defaultScope(scope));
        String location = redirect_uri + (redirect_uri.contains("?") ? "&" : "?")
                + "code=" + encode(code)
                + (state == null ? "" : "&state=" + encode(state));
        return ResponseEntity.status(HttpStatus.FOUND)
                .header(HttpHeaders.LOCATION, location)
                .cacheControl(CacheControl.noStore())
                .build();
    }

    @PostMapping(value = TOKEN_PATH, consumes = MediaType.APPLICATION_FORM_URLENCODED_VALUE,
            produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<Map<String, Object>> token(HttpServletRequest request,
            @RequestParam Map<String, String> form) {
        try {
            String grantType = form.get("grant_type");
            if (grantType == null || grantType.isBlank()) {
                throw OAuthException.invalidRequest("grant_type is required");
            }
            OAuthStore.Client client = authenticateClient(request, form);
            if ("authorization_code".equals(grantType)) {
                return tokenResponse(exchangeCode(client, form));
            }
            if ("refresh_token".equals(grantType)) {
                String refresh = form.get("refresh_token");
                if (refresh == null || refresh.isBlank()) {
                    throw OAuthException.invalidRequest("refresh_token is required");
                }
                return tokenResponse(store.refresh(refresh, client.clientId()));
            }
            throw OAuthException.unsupportedGrantType();
        } catch (OAuthException e) {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("error", e.error());
            body.put("error_description", e.getMessage());
            return ResponseEntity.status(e.status())
                    .cacheControl(CacheControl.noStore())
                    .body(body);
        }
    }

    private OAuthStore.TokenPair exchangeCode(OAuthStore.Client client,
            Map<String, String> form) {
        String code = form.get("code");
        String redirectUri = form.get("redirect_uri");
        String verifier = form.get("code_verifier");
        if (code == null || code.isBlank()) {
            throw OAuthException.invalidRequest("code is required");
        }
        if (redirectUri == null || redirectUri.isBlank()) {
            throw OAuthException.invalidRequest("redirect_uri is required");
        }
        String grantedScope = store.consumeCode(code, client.clientId(), redirectUri, verifier);
        return store.issueTokens(client.clientId(), grantedScope);
    }

    private ResponseEntity<Map<String, Object>> tokenResponse(OAuthStore.TokenPair tokens) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("access_token", tokens.accessToken());
        body.put("token_type", "Bearer");
        body.put("expires_in", tokens.expiresIn());
        body.put("refresh_token", tokens.refreshToken());
        body.put("scope", tokens.scope());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

    private OAuthStore.Client authenticateClient(HttpServletRequest request,
            Map<String, String> form) {
        String clientId = form.get("client_id");
        String secret = form.get("client_secret");
        String authorization = request.getHeader("Authorization");
        if (authorization != null && authorization.regionMatches(true, 0, "Basic ", 0, 6)) {
            String decoded;
            try {
                decoded = new String(Base64.getDecoder().decode(
                        authorization.substring(6).strip()), StandardCharsets.UTF_8);
            } catch (IllegalArgumentException e) {
                throw OAuthException.invalidClient("Malformed Basic authorization");
            }
            int separator = decoded.indexOf(':');
            if (separator < 0) {
                throw OAuthException.invalidClient("Malformed Basic authorization");
            }
            if (clientId == null || clientId.isBlank()) {
                clientId = decoded.substring(0, separator);
            }
            secret = decoded.substring(separator + 1);
        }
        OAuthStore.Client client = store.client(clientId);
        if (client == null) {
            throw OAuthException.invalidClient("Unknown client");
        }
        if (!store.verifySecret(client, secret)) {
            throw OAuthException.invalidClient("Client authentication failed");
        }
        return client;
    }

    private String validateAuthorize(String responseType, String clientId, String redirectUri,
            String challenge, String method, String scope) {
        if (!"code".equals(responseType)) {
            return "response_type must be code";
        }
        OAuthStore.Client client = store.client(clientId);
        if (client == null) {
            return "Unknown client_id";
        }
        if (redirectUri == null || !client.redirectUris().contains(redirectUri)) {
            return "redirect_uri is not registered for this client";
        }
        if (!OAuthStore.isValidChallenge(challenge, method)) {
            return "PKCE code_challenge with method S256 is required";
        }
        if (scope != null && !scope.isBlank() && !store.supportsScope(scope)) {
            return "Requested scope is not supported";
        }
        return null;
    }

    private ResponseEntity<String> authorizeError(String clientId, String redirectUri,
            String state, String error, String description) {
        OAuthStore.Client client = store.client(clientId);
        // Only redirect when the URI is registered for the client; otherwise the
        // error page prevents an open redirect.
        if (client != null && redirectUri != null
                && client.redirectUris().contains(redirectUri)) {
            String location = redirectUri + (redirectUri.contains("?") ? "&" : "?")
                    + "error=" + encode(error)
                    + "&error_description=" + encode(description)
                    + (state == null ? "" : "&state=" + encode(state));
            return ResponseEntity.status(HttpStatus.FOUND)
                    .header(HttpHeaders.LOCATION, location)
                    .build();
        }
        log.debug("OAuth authorization rejected: {}", description);
        // The error page is static on purpose: for an unknown client or an
        // unregistered redirect URI there is no safe place to echo the reason,
        // and a static body keeps the response free of request-derived text.
        return ResponseEntity.badRequest()
                .contentType(MediaType.TEXT_HTML)
                .body(errorPage());
    }

    private boolean passwordMatches(String candidate) {
        String expected = properties.getMcp().getOauth().getPassword();
        if (expected == null || expected.isBlank()) {
            return false;
        }
        if (candidate == null) {
            return false;
        }
        return MessageDigest.isEqual(sha256(candidate), sha256(expected));
    }

    private String defaultScope(String requested) {
        return requested == null || requested.isBlank()
                ? String.join(" ", store.supportedScopes())
                : requested.strip();
    }

    private String consentPage(String clientId, String redirectUri, String state,
            String challenge, String scope, String message) {
        OAuthStore.Client client = store.client(clientId);
        String name = client == null ? "MCP client" : client.clientName();
        StringBuilder html = new StringBuilder();
        html.append("<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">")
                .append("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
                .append("<title>Authorize MCP client — rag-mcp</title></head><body><main>")
                .append("<h1>Authorize <span>").append(HtmlUtils.htmlEscape(name)).append("</span></h1>")
                .append("<p>The client wants read access to this knowledge base (scope <code>")
                .append(HtmlUtils.htmlEscape(defaultScope(scope))).append("</code>).</p>");
        if (message != null) {
            html.append("<p role=\"alert\">").append(HtmlUtils.htmlEscape(message)).append("</p>");
        }
        html.append("<form method=\"post\" action=\"").append(AUTHORIZE_PATH).append("\">")
                .append(hidden("response_type", "code"))
                .append(hidden("client_id", clientId))
                .append(hidden("redirect_uri", redirectUri))
                .append(hidden("state", state))
                .append(hidden("code_challenge", challenge))
                .append(hidden("code_challenge_method", "S256"))
                .append(hidden("scope", defaultScope(scope)))
                .append("<label>Operator password <input type=\"password\" name=\"password\" ")
                .append("autocomplete=\"current-password\" required></label> ")
                .append("<button type=\"submit\">Authorize</button></form>")
                .append("<p>Only the operator of this server can approve access. The client ")
                .append("never sees this password.</p></main></body></html>");
        return html.toString();
    }

    private String errorPage() {
        return errorPage("The authorization request was rejected. Check the client "
                + "registration and the redirect URI, then try again.");
    }

    private String errorPage(String message) {
        return "<!doctype html><html lang=\"en\"><head><meta charset=\"utf-8\">"
                + "<title>Authorization error — rag-mcp</title></head><body><main>"
                + "<h1>Authorization error</h1><p>" + HtmlUtils.htmlEscape(message)
                + "</p></main></body></html>";
    }

    private String issuer(HttpServletRequest request) {
        String configured = properties.getMcp().getOauth().getIssuer();
        if (configured != null && !configured.isBlank()) {
            return configured.strip().replaceAll("/+$", "");
        }
        String scheme = request.getScheme();
        String host = request.getServerName();
        int port = request.getServerPort();
        boolean defaultPort = ("https".equalsIgnoreCase(scheme) && port == 443)
                || ("http".equalsIgnoreCase(scheme) && port == 80);
        return scheme + "://" + host + (defaultPort ? "" : ":" + port);
    }

    private static String hidden(String name, String value) {
        if (value == null) {
            return "";
        }
        return "<input type=\"hidden\" name=\"" + name + "\" value=\""
                + HtmlUtils.htmlEscape(value) + "\">";
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private static String string(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    private static List<String> stringList(Object value) {
        if (!(value instanceof List<?> list)) {
            return List.of();
        }
        List<String> result = new ArrayList<>();
        for (Object entry : list) {
            if (entry != null) {
                result.add(String.valueOf(entry));
            }
        }
        return result;
    }

    private static byte[] sha256(String value) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(value.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static ResponseEntity<Map<String, Object>> error(String code, String description) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("error", code);
        body.put("error_description", description == null ? code : description);
        return ResponseEntity.badRequest().cacheControl(CacheControl.noStore()).body(body);
    }
}
