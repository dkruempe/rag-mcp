package io.github.dkruempe.kb.mcp;

import java.io.IOException;
import java.util.concurrent.Semaphore;

import io.github.dkruempe.kb.config.KbProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bounded backpressure for the MCP HTTP endpoint. A permit covers one in-flight
 * request plus the bounded queue; over capacity is rejected with HTTP 429 and
 * {@code Retry-After} instead of letting an agent fan-out grow an unbounded
 * executor queue. The filter never blocks a request thread.
 */
public class McpConcurrencyFilter extends OncePerRequestFilter {

    private final Semaphore permits;
    private final int capacity;

    public McpConcurrencyFilter(KbProperties properties) {
        this(properties.getConcurrency().getMaxInFlight(),
                properties.getConcurrency().getQueueCapacity());
    }

    McpConcurrencyFilter(int maxInFlight, int queueCapacity) {
        this.capacity = Math.max(1, maxInFlight) + Math.max(0, queueCapacity);
        this.permits = new Semaphore(this.capacity, true);
    }

    int availablePermits() {
        return permits.availablePermits();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String path = request.getRequestURI();
        String context = request.getContextPath();
        String relative = context != null && !context.isEmpty() && path.startsWith(context)
                ? path.substring(context.length()) : path;
        return !"POST".equalsIgnoreCase(request.getMethod()) || !"/mcp".equals(relative);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!permits.tryAcquire()) {
            response.setStatus(429);
            response.setHeader("Retry-After", "1");
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"error\":\"too_many_requests\",\"message\":\"MCP is at capacity; retry "
                            + "after 1 second.\",\"capacity\":" + capacity + "}");
            return;
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            permits.release();
        }
    }
}
