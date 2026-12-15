package io.github.dkruempe.kb.admin;

import java.io.IOException;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;

/**
 * Counts a failed login and redirects to the generic error page. The same
 * message is used for unknown users and wrong passwords.
 */
public class AdminLoginFailureHandler implements AuthenticationFailureHandler {

    private final LoginRateLimiter limiter;

    public AdminLoginFailureHandler(LoginRateLimiter limiter) {
        this.limiter = limiter;
    }

    @Override
    public void onAuthenticationFailure(HttpServletRequest request, HttpServletResponse response,
            AuthenticationException exception) throws IOException, ServletException {
        limiter.recordFailure(request.getRemoteAddr(), request.getParameter("username"));
        if (AdminLoginSuccessHandler.wantsJson(request)) {
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType(MediaType.APPLICATION_JSON_VALUE);
            response.getWriter().write(
                    "{\"error\":\"invalid_credentials\",\"message\":\"Invalid username or password.\"}");
            return;
        }
        response.sendRedirect(request.getContextPath() + "/admin/login?error");
    }
}
