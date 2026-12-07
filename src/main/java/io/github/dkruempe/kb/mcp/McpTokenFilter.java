package io.github.dkruempe.kb.mcp;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;

import org.springframework.web.filter.OncePerRequestFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Bearer-token check for the MCP HTTP endpoint.
 *
 * <p>The configured token is hashed once and the candidate is hashed per request, so
 * the comparison never leaks the secret's length. {@link MessageDigest#isEqual} then
 * compares two fixed-size digests in constant time. An empty or blank token disables
 * the filter; {@link McpExposureGuard} makes sure that only happens on loopback (or
 * with an explicit opt-out).</p>
 */
public class McpTokenFilter extends OncePerRequestFilter {

    private static final String BEARER = "Bearer ";

    private final byte[] expectedDigest;

    public McpTokenFilter(String token) {
        this.expectedDigest = token == null || token.isBlank()
                ? new byte[0]
                : sha256(token.strip().getBytes(StandardCharsets.UTF_8));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws java.io.IOException, ServletException {
        if (expectedDigest.length == 0) {
            filterChain.doFilter(request, response);
            return;
        }
        String header = request.getHeader("Authorization");
        String candidate = header != null
                && header.regionMatches(true, 0, BEARER, 0, BEARER.length())
                ? header.substring(BEARER.length()).strip()
                : "";
        if (MessageDigest.isEqual(
                expectedDigest, sha256(candidate.getBytes(StandardCharsets.UTF_8)))) {
            filterChain.doFilter(request, response);
            return;
        }
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        String base = request.getScheme() + "://" + request.getServerName()
                + (request.getServerPort() > 0 ? ":" + request.getServerPort() : "");
        response.setHeader("WWW-Authenticate",
                "Bearer resource_metadata=\"" + base
                        + "/.well-known/oauth-protected-resource\"");
        response.setContentType("application/json");
        response.getWriter().write("{\"error\":\"unauthorized\"}");
    }

    private static byte[] sha256(byte[] value) {
        try {
            return MessageDigest.getInstance("SHA-256").digest(value);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
