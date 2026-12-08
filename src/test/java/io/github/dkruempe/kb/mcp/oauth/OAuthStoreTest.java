package io.github.dkruempe.kb.mcp.oauth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;

import org.junit.jupiter.api.Test;

class OAuthStoreTest {

    private static final List<String> SCOPES = List.of("mcp:read");

    private final OAuthStore store = new OAuthStore(SCOPES, 60, 3600, 86_400);

    @Test
    void registersPublicAndConfidentialClients() {
        OAuthStore.Registered publicClient = store.register("Laptop",
                List.of("http://127.0.0.1:6274/callback"), "none");
        assertThat(publicClient.client().secretHash()).isNull();
        assertThat(publicClient.clientSecret()).isNull();
        assertThat(publicClient.client().redirectUris())
                .containsExactly("http://127.0.0.1:6274/callback");

        OAuthStore.Registered confidential = store.register("Server",
                List.of("https://client.example.org/callback"), "client_secret_post");
        assertThat(confidential.clientSecret()).isNotBlank();
        assertThat(confidential.client().secretHash()).isNotBlank();
        assertThat(store.verifySecret(confidential.client(), confidential.clientSecret()))
                .isTrue();
        assertThat(store.verifySecret(confidential.client(), "wrong")).isFalse();
        assertThat(store.verifySecret(publicClient.client(), null)).isTrue();
        assertThat(store.verifySecret(publicClient.client(), "anything")).isFalse();
    }

    @Test
    void rejectsInsecureRedirectUris() {
        assertThatThrownBy(() -> store.register("Bad", List.of("http://evil.example/cb"), "none"))
                .isInstanceOf(OAuthException.class)
                .hasMessageContaining("HTTPS");
        assertThatThrownBy(() -> store.register("Bad", List.of("https://x.example/cb#frag"), "none"))
                .isInstanceOf(OAuthException.class);
        assertThatThrownBy(() -> store.register("Bad", List.of(), "none"))
                .isInstanceOf(OAuthException.class);
        assertThatThrownBy(() -> store.register("Bad",
                List.of("https://x.example/cb"), "private_key_jwt"))
                .isInstanceOf(OAuthException.class)
                .hasMessageContaining("token_endpoint_auth_method");
    }

    @Test
    void acceptsLoopbackHttpAndHttps() {
        assertThat(OAuthStore.isValidRedirectUri("http://localhost:3000/cb")).isTrue();
        assertThat(OAuthStore.isValidRedirectUri("http://[::1]:3000/cb")).isTrue();
        assertThat(OAuthStore.isValidRedirectUri("https://client.example/cb")).isTrue();
        assertThat(OAuthStore.isValidRedirectUri("http://192.168.1.5/cb")).isFalse();
        assertThat(OAuthStore.isValidRedirectUri("ftp://client.example/cb")).isFalse();
    }

    @Test
    void authorizationCodeIsSingleUseAndPkceBound() {
        String verifier = verifier();
        String challenge = challenge(verifier);
        String code = store.issueCode("client-1", "https://client.example/cb", challenge, "mcp:read");

        store.consumeCode(code, "client-1", "https://client.example/cb", verifier);

        assertThatThrownBy(() -> store.consumeCode(code, "client-1",
                "https://client.example/cb", verifier))
                .isInstanceOf(OAuthException.class)
                .hasMessageContaining("already used");
    }

    @Test
    void wrongVerifierOrRedirectFails() {
        String verifier = verifier();
        String challenge = challenge(verifier);
        String code = store.issueCode("client-1", "https://client.example/cb", challenge, "mcp:read");

        assertThatThrownBy(() -> store.consumeCode(code, "client-1",
                "https://client.example/cb", verifier() + "x"))
                .isInstanceOf(OAuthException.class)
                .hasMessageContaining("PKCE");
        assertThatThrownBy(() -> store.consumeCode(store.issueCode("client-1",
                "https://client.example/cb", challenge, "mcp:read"), "client-1",
                "https://client.example/other", verifier))
                .isInstanceOf(OAuthException.class)
                .hasMessageContaining("not issued");
    }

    @Test
    void expiredCodeAndTokensAreRejected() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-07T00:00:00Z"));
        OAuthStore expiring = new OAuthStore(clock, SCOPES, 60, 60, 60);
        String verifier = verifier();
        String code = expiring.issueCode("client-1", "https://client.example/cb",
                challenge(verifier), "mcp:read");
        clock.advance(Duration.ofSeconds(61));
        assertThatThrownBy(() -> expiring.consumeCode(code, "client-1",
                "https://client.example/cb", verifier))
                .isInstanceOf(OAuthException.class)
                .hasMessageContaining("expired");

        OAuthStore.TokenPair pair = expiring.issueTokens("client-1", "mcp:read");
        assertThat(expiring.validateAccess(pair.accessToken())).isNotNull();
        clock.advance(Duration.ofSeconds(61));
        assertThat(expiring.validateAccess(pair.accessToken())).isNull();
        assertThatThrownBy(() -> expiring.refresh(pair.refreshToken(), "client-1"))
                .isInstanceOf(OAuthException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void refreshTokenRotates() {
        OAuthStore.TokenPair pair = store.issueTokens("client-1", "mcp:read");

        OAuthStore.TokenPair rotated = store.refresh(pair.refreshToken(), "client-1");

        assertThat(rotated.accessToken()).isNotEqualTo(pair.accessToken());
        assertThat(rotated.refreshToken()).isNotEqualTo(pair.refreshToken());
        assertThat(store.validateAccess(rotated.accessToken())).isNotNull();
        assertThatThrownBy(() -> store.refresh(pair.refreshToken(), "client-1"))
                .isInstanceOf(OAuthException.class)
                .hasMessageContaining("already used");
    }

    @Test
    void scopesAreValidated() {
        assertThat(store.supportsScope("mcp:read")).isTrue();
        assertThat(store.supportsScope(" mcp:read ")).isTrue();
        assertThat(store.supportsScope("mcp:write")).isFalse();
        assertThat(store.supportsScope("")).isFalse();
    }

    @Test
    void pkceRequiresS256AndAValidVerifier() {
        assertThat(OAuthStore.isValidChallenge(null, "S256")).isFalse();
        assertThat(OAuthStore.isValidChallenge("abc", null)).isTrue();
        assertThat(OAuthStore.isValidChallenge("abc", "plain")).isFalse();
        assertThat(OAuthStore.isValidChallenge("abc", "S256")).isTrue();
    }

    private static String verifier() {
        return "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789-._~";
    }

    private static String challenge(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static final class MutableClock extends Clock {
        private Instant now;

        private MutableClock(Instant now) {
            this.now = now;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneOffset getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(java.time.ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}
