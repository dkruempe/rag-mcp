package io.github.dkruempe.kb.mcp;

import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;

class McpAcceptHeaderFilterTest {

    @Test
    void appendsEventStreamToANarrowJsonAcceptHeader() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Accept", "application/json");
        AtomicReference<String> seen = new AtomicReference<>();
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req,
                    jakarta.servlet.ServletResponse res) {
                seen.set(((jakarta.servlet.http.HttpServletRequest) req).getHeader("Accept"));
            }
        };

        new McpAcceptHeaderFilter().doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(seen.get()).isEqualTo("application/json, text/event-stream");
    }

    @Test
    void keepsAnAcceptHeaderThatAlreadyAllowsEventStream() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("POST", "/mcp");
        request.addHeader("Accept", "application/json, text/event-stream");
        AtomicReference<String> seen = new AtomicReference<>();
        MockFilterChain chain = new MockFilterChain() {
            @Override
            public void doFilter(jakarta.servlet.ServletRequest req,
                    jakarta.servlet.ServletResponse res) {
                seen.set(((jakarta.servlet.http.HttpServletRequest) req).getHeader("Accept"));
            }
        };

        new McpAcceptHeaderFilter().doFilter(request, new MockHttpServletResponse(), chain);

        assertThat(seen.get()).isEqualTo("application/json, text/event-stream");
    }
}
