package io.github.dkruempe.kb.web;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Session, CSRF and logout endpoints for the React application.
 *
 * <p>The CSRF token is kept in memory by the browser and sent as
 * {@code X-CSRF-TOKEN}. It is never written to localStorage. Logout invalidates
 * the server-side session; the next login gets a fresh token.</p>
 */
@RestController
public class AuthApiController {

    private final KbProperties properties;

    public AuthApiController(KbProperties properties) {
        this.properties = properties;
    }

    @GetMapping("/api/csrf")
    public Map<String, String> csrf(CsrfToken token) {
        Map<String, String> body = new LinkedHashMap<>();
        body.put("token", token.getToken());
        body.put("headerName", token.getHeaderName());
        body.put("parameterName", token.getParameterName());
        return body;
    }

    @GetMapping("/api/auth/session")
    public Map<String, Object> session(Authentication authentication) {
        boolean authenticated = authentication != null && authentication.isAuthenticated();
        List<String> roles = authenticated
                ? authentication.getAuthorities().stream().map(GrantedAuthority::getAuthority)
                        .toList()
                : List.of();
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("authenticated", authenticated);
        body.put("user", authenticated ? authentication.getName() : null);
        body.put("roles", roles);
        body.put("adminEnabled", adminEnabled());
        return body;
    }

    @PostMapping("/api/auth/logout")
    public ResponseEntity<Void> logout(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.invalidate();
        }
        SecurityContextHolder.clearContext();
        return ResponseEntity.noContent().build();
    }

    private boolean adminEnabled() {
        return properties != null && properties.getAdmin() != null
                && properties.getAdmin().isEnabled();
    }
}
