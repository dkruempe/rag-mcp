package io.github.dkruempe.kb.mcp;

import java.io.IOException;

import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpServletResponseWrapper;

/**
 * Marks the SDK's {@code 404 Session not found} answer as a session problem instead of a
 * routing problem.
 *
 * <p>Sessions live in memory in
 * {@link io.modelcontextprotocol.server.transport.HttpServletStreamableServerTransportProvider}.
 * A restart (deployment, crash) invalidates every id the clients still hold, and the SDK
 * answers with HTTP 404 plus a JSON-RPC error. The SDK flushes that error body immediately,
 * so the headers have to be set before the status is committed: this filter wraps the
 * response and only decorates a 404 that was requested with a session id. Status, body and
 * every non-404 response stay untouched. Clients still have to re-{@code initialize} —
 * retrying the old id cannot succeed.</p>
 */
public class McpSessionHintFilter extends OncePerRequestFilter {

    /** Request/response header carrying the SDK session id. */
    public static final String SESSION_HEADER = "Mcp-Session-Id";
    /** Marker for "the id you sent is unknown; start a new session". */
    public static final String SESSION_INVALID_HEADER = "Mcp-Session-Invalid";

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws IOException, ServletException {
        String sessionId = request.getHeader(SESSION_HEADER);
        if (sessionId == null || sessionId.isBlank()) {
            filterChain.doFilter(request, response);
            return;
        }
        filterChain.doFilter(request, new SessionHintResponse(response));
    }

    private static final class SessionHintResponse extends HttpServletResponseWrapper {

        SessionHintResponse(HttpServletResponse response) {
            super(response);
        }

        @Override
        public void setStatus(int sc) {
            addHint(sc);
            super.setStatus(sc);
        }

        @Override
        public void sendError(int sc) throws IOException {
            addHint(sc);
            super.sendError(sc);
        }

        @Override
        public void sendError(int sc, String msg) throws IOException {
            addHint(sc);
            super.sendError(sc, msg);
        }

        private void addHint(int status) {
            if (status != SC_NOT_FOUND) {
                return;
            }
            setHeader(SESSION_INVALID_HEADER, "true");
            // Retrying is cheap, but only after a new initialize; no backoff is needed.
            setHeader("Retry-After", "0");
        }
    }
}
