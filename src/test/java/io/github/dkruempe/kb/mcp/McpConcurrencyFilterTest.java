package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class McpConcurrencyFilterTest {

    @Test
    void rejectsOverCapacityWith429AndRetryAfter() throws Exception {
        McpConcurrencyFilter filter = new McpConcurrencyFilter(1, 0);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        Thread first = new Thread(() -> {
            try {
                filter.doFilter(request(), new MockHttpServletResponse(), (req, res) -> {
                    started.countDown();
                    try {
                        release.await(5, TimeUnit.SECONDS);
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                    }
                });
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        first.start();
        assertThat(started.await(5, TimeUnit.SECONDS)).isTrue();

        MockHttpServletResponse rejected = new MockHttpServletResponse();
        filter.doFilter(request(), rejected, (req, res) -> {
            throw new AssertionError("the over-capacity request must not reach the chain");
        });

        assertThat(rejected.getStatus()).isEqualTo(429);
        assertThat(rejected.getHeader("Retry-After")).isEqualTo("1");
        assertThat(rejected.getContentAsString()).contains("too_many_requests");

        release.countDown();
        first.join(5000);
        assertThat(filter.availablePermits()).isEqualTo(1);

        MockHttpServletResponse accepted = new MockHttpServletResponse();
        filter.doFilter(request(), accepted, (req, res) -> {
            // reached the chain; the mock keeps its 200 default
        });
        assertThat(accepted.getStatus()).isEqualTo(200);
    }

    @Test
    void onlyPostMcpIsLimited() {
        McpConcurrencyFilter filter = new McpConcurrencyFilter(1, 0);

        MockHttpServletRequest get = new MockHttpServletRequest("GET", "/mcp");
        assertThat(filter.shouldNotFilter(get)).isTrue();
        MockHttpServletRequest api = new MockHttpServletRequest("POST", "/api/search");
        assertThat(filter.shouldNotFilter(api)).isTrue();
        MockHttpServletRequest post = new MockHttpServletRequest("POST", "/mcp");
        assertThat(filter.shouldNotFilter(post)).isFalse();
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("POST", "/mcp");
    }
}
