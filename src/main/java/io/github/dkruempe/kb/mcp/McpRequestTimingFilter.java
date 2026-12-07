package io.github.dkruempe.kb.mcp;

import java.io.IOException;

import io.github.dkruempe.kb.ops.KbMetrics;
import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Measures full POST {@code /mcp} request latency, including token rejection,
 * JSON-RPC parsing, tool dispatch, SSE write and serialization.
 *
 * <p>The SDK's streamable POST path starts async work but blocks the servlet
 * thread until the response is complete, so the {@code finally} block is the
 * correct end point. GET {@code /mcp} is the long-lived SSE listening stream;
 * its lifetime is recorded separately and never mixed into request percentiles.
 * The filter never reads the request body and never commits the response.</p>
 */
public class McpRequestTimingFilter extends OncePerRequestFilter {

    private static final String SESSION_HEADER = "Mcp-Session-Id";

    private final KbMetrics metrics;

    public McpRequestTimingFilter(KbMetrics metrics) {
        this.metrics = metrics;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws IOException, ServletException {
        if (!"POST".equalsIgnoreCase(request.getMethod())) {
            long start = System.nanoTime();
            try {
                filterChain.doFilter(request, response);
            } finally {
                if ("GET".equalsIgnoreCase(request.getMethod())) {
                    metrics.mcpHttpStream(sessionLabel(request, response),
                            System.nanoTime() - start);
                }
            }
            return;
        }

        long start = System.nanoTime();
        try {
            filterChain.doFilter(request, response);
        } finally {
            metrics.mcpHttp("POST", response.getStatus(), sessionLabel(request, response),
                    "http", System.nanoTime() - start);
        }
    }

    /**
     * {@code new} when the response created the session, {@code reused} when the
     * request carried one, {@code none} for initialize/401 without a session.
     */
    private static String sessionLabel(HttpServletRequest request, HttpServletResponse response) {
        String requestSession = request.getHeader(SESSION_HEADER);
        if (requestSession != null && !requestSession.isBlank()) {
            return "reused";
        }
        String responseSession = response.getHeader(SESSION_HEADER);
        return responseSession != null && !responseSession.isBlank() ? "new" : "none";
    }
}
