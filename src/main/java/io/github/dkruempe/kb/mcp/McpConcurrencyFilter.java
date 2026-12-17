package io.github.dkruempe.kb.mcp;

import java.io.IOException;
import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;

import io.github.dkruempe.kb.config.KbProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Bounded backpressure for the MCP HTTP endpoint. At most {@code max-in-flight}
 * requests execute at once; up to {@code queue-capacity} further requests wait
 * for an active permit. Beyond active plus queue capacity a request is rejected
 * with HTTP 429 and {@code Retry-After} instead of letting an agent fan-out grow
 * an unbounded executor queue.
 */
public class McpConcurrencyFilter extends OncePerRequestFilter {

    private final Semaphore active;
    private final Semaphore queueSlots;
    private final AtomicInteger waiting = new AtomicInteger();
    private final int capacity;
    private final String path;

    public McpConcurrencyFilter(KbProperties properties) {
        this(properties.getConcurrency().getMaxInFlight(),
                properties.getConcurrency().getQueueCapacity(),
                properties.getMcp() == null ? null : properties.getMcp().getPath());
    }

    McpConcurrencyFilter(int maxInFlight, int queueCapacity) {
        this(maxInFlight, queueCapacity, "/mcp");
    }

    McpConcurrencyFilter(int maxInFlight, int queueCapacity, String path) {
        int activeLimit = Math.max(1, maxInFlight);
        int waiting = Math.max(0, queueCapacity);
        this.capacity = activeLimit + waiting;
        this.active = new Semaphore(activeLimit, true);
        this.queueSlots = new Semaphore(waiting, true);
        this.path = normalizePath(path);
    }

    int availablePermits() {
        return active.availablePermits();
    }

    int queued() {
        return waiting.get();
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        String requestPath = request.getRequestURI();
        String context = request.getContextPath();
        String relative = context != null && !context.isEmpty() && requestPath.startsWith(context)
                ? requestPath.substring(context.length()) : requestPath;
        return !"POST".equalsIgnoreCase(request.getMethod()) || !path.equals(relative);
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        if (!active.tryAcquire()) {
            if (!queueSlots.tryAcquire()) {
                reject(response, capacity);
                return;
            }
            waiting.incrementAndGet();
            try {
                active.acquire();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                reject(response, capacity);
                return;
            } finally {
                waiting.decrementAndGet();
                queueSlots.release();
            }
        }
        try {
            filterChain.doFilter(request, response);
        } finally {
            active.release();
        }
    }

    private static void reject(HttpServletResponse response, int capacity) throws IOException {
        response.setStatus(429);
        response.setHeader("Retry-After", "1");
        response.setContentType("application/json;charset=UTF-8");
        response.getWriter().write(
                "{\"error\":\"too_many_requests\",\"message\":\"MCP is at capacity; retry "
                        + "after 1 second.\",\"capacity\":" + capacity + "}");
    }

    private static String normalizePath(String path) {
        if (path == null || path.isBlank()) {
            return "/mcp";
        }
        String normalized = path.strip();
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }
}
