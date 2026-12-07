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
}
