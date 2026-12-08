package io.github.dkruempe.kb.mcp.oauth;

import java.net.URI;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Wires the optional OAuth resource/authorization server. OAuth is off unless
 * {@code kb.mcp.oauth.enabled=true}; the bearer token stays the default.
 *
 * <p>Fail-fast checks happen here rather than on the first authorize request:
 * an OAuth-enabled server without an operator password would be an open
 * consent screen, and a malformed issuer would publish unusable metadata.</p>
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@ConditionalOnProperty(name = "kb.mcp.oauth.enabled", havingValue = "true")
public class OAuthConfiguration {

    @Bean
    public OAuthStore oauthStore(KbProperties properties) {
        KbProperties.OAuth oauth = properties.getMcp().getOauth();
        if (oauth.getPassword() == null || oauth.getPassword().isBlank()) {
            throw new IllegalStateException(
                    "kb.mcp.oauth.enabled=true requires KB_OAUTH_PASSWORD. The password "
                            + "authorizes directory clients on the consent page.");
        }
        validateIssuer(oauth.getIssuer());
        List<String> scopes = oauth.getScopes() == null || oauth.getScopes().isEmpty()
                ? List.of("mcp:read") : oauth.getScopes();
        return new OAuthStore(scopes, oauth.getCodeSeconds(), oauth.getAccessTokenSeconds(),
                oauth.getRefreshTokenSeconds());
    }

    private static void validateIssuer(String issuer) {
        if (issuer == null || issuer.isBlank()) {
            return;
        }
        try {
            URI uri = URI.create(issuer.strip());
            if (!uri.isAbsolute() || uri.getHost() == null || uri.getQuery() != null
                    || uri.getFragment() != null) {
                throw new IllegalStateException("kb.mcp.oauth.issuer must be an absolute "
                        + "http(s) URL without query or fragment: " + issuer);
            }
        } catch (IllegalArgumentException e) {
            throw new IllegalStateException("kb.mcp.oauth.issuer is not a valid URL: " + issuer, e);
        }
    }
}
