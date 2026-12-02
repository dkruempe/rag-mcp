package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dkruempe.kb.ops.KbMetrics;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import io.micrometer.core.instrument.simple.SimpleMeterRegistry;

class McpRequestTimingFilterTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final McpRequestTimingFilter filter =
            new McpRequestTimingFilter(new KbMetrics(registry));

    @Test
    void measuresPostAndLeavesTheBodyUntouched() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.setContent(new byte[] {1, 2, 3});
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setStatus(200);

        filter.doFilter(request, response, new MockFilterChain());

        assertThat(registry.get(KbMetrics.MCP_HTTP)
                .tags("method", "POST", "status", "200", "session", "none", "transport", "http")
                .timer().count()).isEqualTo(1);
        assertThat(request.getContentAsByteArray()).containsExactly(1, 2, 3);
    }

    @Test
    void countsUnauthorizedPostAndDoesNotMixGetStreamsIntoRequestPercentiles() throws Exception {
        MockHttpServletRequest unauthorized = new MockHttpServletRequest("POST", "/mcp");
        MockHttpServletResponse unauthorizedResponse = new MockHttpServletResponse();
        unauthorizedResponse.setStatus(401);
        filter.doFilter(unauthorized, unauthorizedResponse, new MockFilterChain());

        MockHttpServletRequest stream = new MockHttpServletRequest("GET", "/mcp");
        MockHttpServletResponse streamResponse = new MockHttpServletResponse();
        filter.doFilter(stream, streamResponse, new MockFilterChain());

        assertThat(registry.get(KbMetrics.MCP_HTTP)
                .tags("method", "POST", "status", "401", "session", "none", "transport", "http")
                .timer().count()).isEqualTo(1);
        assertThat(registry.find(KbMetrics.MCP_HTTP)
                .tag("method", "GET").timer()).isNull();
        assertThat(registry.get(KbMetrics.MCP_HTTP_STREAM).timer().count()).isEqualTo(1);
    }

    @Test
    void marksReusedSessionsByRequestHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader(McpSessionHintFilter.SESSION_HEADER, "session-1");
        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(registry.get(KbMetrics.MCP_HTTP)
                .tag("session", "reused").timer().count()).isEqualTo(1);
    }
}
