package io.github.dkruempe.kb.admin;

import java.io.IOException;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

/** Clears the failure bucket and sends the operator to the admin overview. */
public class AdminLoginSuccessHandler implements AuthenticationSuccessHandler {

    private final LoginRateLimiter limiter;

    public AdminLoginSuccessHandler(LoginRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    public void onAuthenticationSuccess(HttpServletRequest request, HttpServletResponse response,
            Authentication authentication) throws IOException, ServletException {
        limiter.recordSuccess(request.getRemoteAddr(), authentication.getName());
        // Spring Security 7 no longer rotates the session id for this chain,
        // so do it explicitly before the operator continues. Session attributes
        // (including the security context) survive changeSessionId().
        if (request.getSession(false) != null) {
            request.changeSessionId();
        }
        if (wantsJson(request)) {
            response.setStatus(HttpServletResponse.SC_OK);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write("{\"user\":\""
                    + escapeJson(authentication.getName()) + "\"}");
            return;
        }
        response.sendRedirect(request.getContextPath() + "/admin");
    }

    static boolean wantsJson(HttpServletRequest request) {
        String accept = request.getHeader("Accept");
        if (accept != null && accept.toLowerCase(java.util.Locale.ROOT).contains("application/json")) {
            return true;
        }
        return "XMLHttpRequest".equalsIgnoreCase(request.getHeader("X-Requested-With"));
    }

    static String escapeJson(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t");
    }
}
