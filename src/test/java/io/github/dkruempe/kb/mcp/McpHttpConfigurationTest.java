package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletResponse;

class McpHttpConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(PropertiesConfig.class);

    @EnableConfigurationProperties(KbProperties.class)
    static class PropertiesConfig {
    }

    @Test
    void bindsDefaultSessionTimings() {
        runner.run(context -> {
            KbProperties.Mcp mcp = context.getBean(KbProperties.class).getMcp();
            assertThat(mcp.getKeepAliveSeconds()).isEqualTo(30);
            assertThat(mcp.getSessionSweepSeconds()).isEqualTo(1800);
            assertThat(mcp.keepAliveInterval()).hasSeconds(30);
            assertThat(mcp.sessionSweepInterval()).hasSeconds(1800);
        });
    }

    @Test
    void bindsSessionTimingOverrides() {
        runner.withPropertyValues(
                "kb.mcp.keep-alive-seconds=45",
                "kb.mcp.session-sweep-seconds=60")
                .run(context -> {
                    KbProperties.Mcp mcp = context.getBean(KbProperties.class).getMcp();
                    assertThat(mcp.getKeepAliveSeconds()).isEqualTo(45);
                    assertThat(mcp.getSessionSweepSeconds()).isEqualTo(60);
                    assertThat(mcp.keepAliveInterval()).hasSeconds(45);
                    assertThat(mcp.sessionSweepInterval()).hasSeconds(60);
                });
    }

    @Test
    void zeroAndNegativeValuesDisableTheSchedulers() {
        KbProperties properties = new KbProperties();
        properties.getMcp().setKeepAliveSeconds(0);
        properties.getMcp().setSessionSweepSeconds(-1);

        assertThat(properties.getMcp().keepAliveInterval()).isNull();
        assertThat(properties.getMcp().sessionSweepInterval()).isNull();
    }

    @Test
    void transportProviderStartsWithKeepAliveAndSweeperByDefault() {
        // The SDK exposes no getters; the private fields show whether the schedulers exist.
        var provider = new McpHttpConfiguration().mcpTransportProvider(new KbProperties());
        try {
            assertThat(ReflectionTestUtils.getField(provider, "keepAliveScheduler")).isNotNull();
            assertThat(ReflectionTestUtils.getField(provider, "sessionSweeper")).isNotNull();
        } finally {
            provider.destroy();
        }
    }

    @Test
    void transportProviderOmitsBothSchedulersWhenDisabled() {
        KbProperties properties = new KbProperties();
        properties.getMcp().setKeepAliveSeconds(0);
        properties.getMcp().setSessionSweepSeconds(0);

        var provider = new McpHttpConfiguration().mcpTransportProvider(properties);
        try {
            assertThat(ReflectionTestUtils.getField(provider, "keepAliveScheduler")).isNull();
            assertThat(ReflectionTestUtils.getField(provider, "sessionSweeper")).isNull();
        } finally {
            provider.destroy();
        }
    }

    @Test
    void sessionHintFilterMarksOnlyUnknownSession404s() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader(McpSessionHintFilter.SESSION_HEADER, "expired-session");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter().doFilter(request, response, chainWithStatus(404, "{\"error\":\"Session not found\"}"));

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getHeader(McpSessionHintFilter.SESSION_INVALID_HEADER)).isEqualTo("true");
        assertThat(response.getHeader("Retry-After")).isEqualTo("0");
        assertThat(response.getContentAsString()).isEqualTo("{\"error\":\"Session not found\"}");
    }

    @Test
    void sessionHintFilterLeavesSuccessfulTrafficAlone() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader(McpSessionHintFilter.SESSION_HEADER, "live-session");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter().doFilter(request, response, chainWithStatus(200, "{}"));

        assertThat(response.getStatus()).isEqualTo(200);
        assertThat(response.getHeader(McpSessionHintFilter.SESSION_INVALID_HEADER)).isNull();
        assertThat(response.getHeader("Retry-After")).isNull();
    }

    @Test
    void sessionHintFilterIgnores404WithoutSessionHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter().doFilter(request, response, chainWithStatus(404, "not found"));

        assertThat(response.getStatus()).isEqualTo(404);
        assertThat(response.getHeader(McpSessionHintFilter.SESSION_INVALID_HEADER)).isNull();
        assertThat(response.getHeader("Retry-After")).isNull();
    }

    @Test
    void realSdk404CarriesJsonRpcErrorAndSessionHint() throws Exception {
        var provider = new McpHttpConfiguration().mcpTransportProvider(new KbProperties());
        try {
            MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
            request.addHeader("Accept", "application/json, text/event-stream");
            request.setContentType("application/json");
            request.addHeader(McpSessionHintFilter.SESSION_HEADER, "expired-session");
            request.setContent(("{\"jsonrpc\":\"2.0\",\"id\":7,\"method\":\"tools/list\"}")
                    .getBytes(java.nio.charset.StandardCharsets.UTF_8));
            MockHttpServletResponse response = new MockHttpServletResponse();

            new McpSessionHintFilter().doFilter(request, response,
                    (req, res) -> provider.service(req, res));

            assertThat(response.getStatus()).isEqualTo(404);
            // The SDK serializes its McpError (including the stack trace); we must not
            // replace it, only add headers.
            assertThat(response.getContentAsString())
                    .contains("\"jsonRpcError\":{\"code\":-32603")
                    .contains("Session not found: expired-session");
            assertThat(response.getHeader(McpSessionHintFilter.SESSION_INVALID_HEADER)).isEqualTo("true");
            assertThat(response.getHeader("Retry-After")).isEqualTo("0");
        } finally {
            provider.destroy();
        }
    }

    private static OncePerRequestFilter filter() {
        return new McpSessionHintFilter();
    }

    private static FilterChain chainWithStatus(int status, String body) {
        return (request, response) -> {
            HttpServletResponse http = (HttpServletResponse) response;
            http.setContentType("application/json");
            http.setStatus(status);
            // The SDK's responseError flushes immediately; the hint must already be set.
            http.getWriter().write(body);
            http.getWriter().flush();
        };
    }
}
