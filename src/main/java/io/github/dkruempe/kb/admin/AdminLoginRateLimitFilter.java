package io.github.dkruempe.kb.admin;

import java.io.IOException;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rejects login submissions for a locked-out remote address/username pair
 * before Spring Security runs the password check.
 *
 * <p>The response is a generic 429 page. It deliberately says nothing about
 * whether the username exists or whether the password was correct.</p>
 */
public class AdminLoginRateLimitFilter extends OncePerRequestFilter {

    private final LoginRateLimiter limiter;
    private final String loginPath;

    public AdminLoginRateLimitFilter(LoginRateLimiter limiter, String loginPath) {
        this.limiter = limiter;
        this.loginPath = loginPath;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !"POST".equalsIgnoreCase(request.getMethod())
                || !loginPath.equals(pathWithinApplication(request));
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
            FilterChain filterChain) throws ServletException, IOException {
        String remoteAddress = request.getRemoteAddr();
        String username = request.getParameter("username");
        if (limiter.isLocked(remoteAddress, username)) {
            long retryAfterSeconds = Math.max(1,
                    limiter.retryAfter(remoteAddress, username).toSeconds());
            response.setStatus(429);
            response.setHeader("Retry-After", Long.toString(retryAfterSeconds));
            if (AdminLoginSuccessHandler.wantsJson(request)) {
                response.setContentType("application/json;charset=UTF-8");
                response.getWriter().write("{\"error\":\"rate_limited\",\"message\":\"Too many "
                        + "failed sign-in attempts.\",\"retryAfterSeconds\":"
                        + retryAfterSeconds + "}");
                return;
            }
            response.setContentType("text/html;charset=UTF-8");
            response.getWriter().write(
                    AdminLoginPageRenderer.renderRateLimited(retryAfterSeconds));
            return;
        }
        filterChain.doFilter(request, response);
    }

    private static String pathWithinApplication(HttpServletRequest request) {
        String uri = request.getRequestURI();
        String contextPath = request.getContextPath();
        if (contextPath != null && !contextPath.isEmpty() && uri.startsWith(contextPath)) {
            return uri.substring(contextPath.length());
        }
        return uri;
    }
}
