package io.github.dkruempe.kb.mcp;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class McpTokenFilterTest {

    @Test
    void acceptsTheConfiguredBearerToken() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Authorization", "Bearer s3cret-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new McpTokenFilter("s3cret-token").doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void acceptsALowercaseBearerScheme() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Authorization", "bearer s3cret-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        new McpTokenFilter("s3cret-token").doFilter(request, response, new MockFilterChain());

        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void rejectsAMissingOrWrongToken() throws Exception {
        MockHttpServletResponse missing = new MockHttpServletResponse();
        new McpTokenFilter("s3cret-token").doFilter(
                new MockHttpServletRequest("POST", "/mcp"), missing, new MockFilterChain());
        assertThat(missing.getStatus()).isEqualTo(401);
        assertThat(missing.getHeader("WWW-Authenticate"))
                .startsWith("Bearer")
                .contains("resource_metadata");
        assertThat(missing.getContentAsString()).contains("unauthorized");

        MockHttpServletRequest wrongRequest = new MockHttpServletRequest("POST", "/mcp");
        wrongRequest.addHeader("Authorization", "Bearer s3cret-tokeX");
        MockHttpServletResponse wrong = new MockHttpServletResponse();
        new McpTokenFilter("s3cret-token").doFilter(wrongRequest, wrong, new MockFilterChain());
        assertThat(wrong.getStatus()).isEqualTo(401);
    }

    @Test
    void aBlankTokenDisablesTheCheck() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();
        new McpTokenFilter("   ").doFilter(
                new MockHttpServletRequest("POST", "/mcp"), response, new MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(200);
    }

    @Test
    void oauthAccessTokenIsAcceptedAlongsideTheStaticToken() throws Exception {
        io.github.dkruempe.kb.mcp.oauth.OAuthStore store =
                new io.github.dkruempe.kb.mcp.oauth.OAuthStore(
                        java.util.List.of("mcp:read"), 60, 3600, 86400);
        io.github.dkruempe.kb.mcp.oauth.OAuthStore.TokenPair pair =
                store.issueTokens("client-1", "mcp:read");

        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Authorization", "Bearer " + pair.accessToken());
        MockHttpServletResponse response = new MockHttpServletResponse();
        new McpTokenFilter("", store, true).doFilter(request, response, new MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(200);

        MockHttpServletRequest staticRequest = new MockHttpServletRequest("POST", "/mcp");
        staticRequest.addHeader("Authorization", "Bearer static");
        MockHttpServletResponse staticResponse = new MockHttpServletResponse();
        new McpTokenFilter("static", store, true)
                .doFilter(staticRequest, staticResponse, new MockFilterChain());
        assertThat(staticResponse.getStatus()).isEqualTo(200);
    }

    @Test
    void oauthModeStillRejectsGarbageWhenNoStaticTokenIsSet() throws Exception {
        io.github.dkruempe.kb.mcp.oauth.OAuthStore store =
                new io.github.dkruempe.kb.mcp.oauth.OAuthStore(
                        java.util.List.of("mcp:read"), 60, 3600, 86400);
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Authorization", "Bearer not-a-token");
        MockHttpServletResponse response = new MockHttpServletResponse();
        new McpTokenFilter("", store, true).doFilter(request, response, new MockFilterChain());
        assertThat(response.getStatus()).isEqualTo(401);
    }
}
