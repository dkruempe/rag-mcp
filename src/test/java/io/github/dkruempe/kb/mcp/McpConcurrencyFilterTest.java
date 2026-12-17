package io.github.dkruempe.kb.mcp;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.dkruempe.kb.config.KbProperties;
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

    @Test
    void limitsActiveRequestsWhileQueueWaitsAndOverflowGets429() throws Exception {
        McpConcurrencyFilter filter = new McpConcurrencyFilter(1, 1, "/mcp");
        CountDownLatch firstStarted = new CountDownLatch(1);
        CountDownLatch releaseFirst = new CountDownLatch(1);
        CountDownLatch secondStarted = new CountDownLatch(1);
        CountDownLatch releaseSecond = new CountDownLatch(1);
        AtomicInteger active = new AtomicInteger();
        AtomicInteger maxActive = new AtomicInteger();
        Thread first = Thread.ofVirtual().start(() -> run(filter, request(), () -> {
            firstStarted.countDown();
            maxActive.accumulateAndGet(active.incrementAndGet(), Math::max);
            await(releaseFirst);
            active.decrementAndGet();
        }));
        assertThat(firstStarted.await(5, TimeUnit.SECONDS)).isTrue();

        Thread second = Thread.ofVirtual().start(() -> {
            MockHttpServletResponse response = new MockHttpServletResponse();
            try {
                filter.doFilter(request(), response, (req, res) -> {
                    secondStarted.countDown();
                    maxActive.accumulateAndGet(active.incrementAndGet(), Math::max);
                    await(releaseSecond);
                    active.decrementAndGet();
                });
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        });
        awaitQueued(filter, 1);

        MockHttpServletResponse overflow = new MockHttpServletResponse();
        filter.doFilter(request(), overflow, (req, res) -> {
            throw new AssertionError("overflow request must not reach the chain");
        });
        assertThat(overflow.getStatus()).isEqualTo(429);
        assertThat(secondStarted.getCount()).isEqualTo(1);

        releaseFirst.countDown();
        assertThat(secondStarted.await(5, TimeUnit.SECONDS)).isTrue();
        releaseSecond.countDown();
        second.join(5000);
        first.join(5000);

        assertThat(maxActive.get()).isEqualTo(1);
        assertThat(filter.availablePermits()).isEqualTo(1);
        assertThat(filter.queued()).isZero();
    }

    @Test
    void customMcpPathIsLimitedAndDefaultPathIsIgnored() {
        KbProperties properties = new KbProperties();
        properties.getMcp().setPath("/custom/mcp/");
        McpConcurrencyFilter filter = new McpConcurrencyFilter(properties);

        assertThat(properties.getMcp().getPath()).isEqualTo("/custom/mcp");
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("POST", "/custom/mcp")))
                .isFalse();
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("POST", "/mcp"))).isTrue();
        assertThat(filter.shouldNotFilter(new MockHttpServletRequest("GET", "/custom/mcp")))
                .isTrue();
    }

    private static void run(McpConcurrencyFilter filter, MockHttpServletRequest request,
            Runnable chain) {
        try {
            filter.doFilter(request, new MockHttpServletResponse(), (req, res) -> chain.run());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void awaitQueued(McpConcurrencyFilter filter, int expected)
            throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline && filter.queued() != expected) {
            Thread.sleep(10);
        }
        assertThat(filter.queued()).isEqualTo(expected);
    }

    private static void await(CountDownLatch latch) {
        try {
            latch.await(5, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static MockHttpServletRequest request() {
        return new MockHttpServletRequest("POST", "/mcp");
    }
}
