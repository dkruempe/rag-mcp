package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.web.multipart.support.MultipartFilter;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.AuthenticationFailureHandler;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;

/**
 * Security for the admin UI. When admin is disabled the regular read-only UI is
 * open as before. When enabled, only /admin and /api/admin require a session;
 * the read-only pages and the separately token-protected /mcp endpoint keep
 * their existing access model.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AdminSecurityConfiguration {

    static final String LOGIN_PROCESSING_URL = "/admin/login";

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "false", matchIfMissing = true)
    SecurityFilterChain openWebSecurity(HttpSecurity http, KbProperties properties) throws Exception {
        String[] exempt = csrfExemptPaths(properties);
        http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                // The page-wise PDF viewer embeds same-origin page images/PDFs in
                // an iframe; DENY would blank the frame. Same-origin keeps
                // clickjacking protection for every other origin.
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                // The MCP endpoint authenticates every call with its own bearer
                // filter, and the OAuth endpoints use their own client/PKCE
                // checks, so neither can carry a browser CSRF token. Keep CSRF
                // on for everything else even while the admin UI is disabled.
                .csrf(csrf -> csrf.ignoringRequestMatchers(exempt));
        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    SecurityFilterChain adminSecurity(HttpSecurity http, KbProperties properties,
            AuthenticationSuccessHandler adminLoginSuccessHandler,
            AuthenticationFailureHandler adminLoginFailureHandler) throws Exception {
        String[] exempt = csrfExemptPaths(properties);
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/admin/login", "/assets/**", "/actuator/health",
                                "/live", "/ready",
                                "/", "/dashboard", "/status", "/search", "/document/**",
                                "/api/dashboard/**", "/api/csrf", "/api/auth/**",
                                "/ui", "/ui/**").permitAll()
                        .requestMatchers(mcpPaths(properties)).permitAll()
                        .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .anyRequest().permitAll())
                // Same-origin framing is required by the page-wise PDF viewer;
                // third-party sites still cannot frame the UI.
                .headers(headers -> headers.frameOptions(frame -> frame.sameOrigin()))
                .exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(
                        (request, response, exception) -> {
                            if (request.getRequestURI().startsWith("/api/")) {
                                response.setStatus(401);
                                response.setContentType("application/json;charset=UTF-8");
                                response.getWriter().write(
                                        "{\"error\":\"unauthorized\",\"message\":\"Authentication required.\"}");
                            } else {
                                response.sendRedirect(request.getContextPath() + "/admin/login");
                            }
                        }))
                .formLogin(form -> form
                        .loginPage(LOGIN_PROCESSING_URL)
                        .loginProcessingUrl(LOGIN_PROCESSING_URL)
                        .successHandler(adminLoginSuccessHandler)
                        .failureHandler(adminLoginFailureHandler)
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/admin/logout")
                        .logoutSuccessUrl("/admin/login?logout")
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID"))
                .csrf(csrf -> csrf.ignoringRequestMatchers(exempt));
        return http.build();
    }

    /**
     * In-memory failed-login throttling: five failures per minute lock the
     * remote address/username pair for fifteen minutes. The state is
     * process-local; restarting {@code serve} clears it.
     */
    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    LoginRateLimiter adminLoginRateLimiter() {
        return new LoginRateLimiter();
    }

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    FilterRegistrationBean<AdminLoginRateLimitFilter> adminLoginRateLimitFilter(
            LoginRateLimiter limiter) {
        FilterRegistrationBean<AdminLoginRateLimitFilter> registration =
                new FilterRegistrationBean<>();
        registration.setFilter(new AdminLoginRateLimitFilter(limiter, LOGIN_PROCESSING_URL));
        registration.addUrlPatterns(LOGIN_PROCESSING_URL);
        // Must run before the Spring Security chain (order -100) so a locked
        // key never reaches the password encoder.
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 5);
        return registration;
    }

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    AuthenticationSuccessHandler adminLoginSuccessHandler(LoginRateLimiter limiter) {
        return new AdminLoginSuccessHandler(limiter);
    }

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    AuthenticationFailureHandler adminLoginFailureHandler(LoginRateLimiter limiter) {
        return new AdminLoginFailureHandler(limiter);
    }

    /**
     * Spring Security's CSRF filter runs before DispatcherServlet. A multipart
     * upload therefore needs the body parsed early so {@code _csrf} is visible
     * as a request parameter.
     */
    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    FilterRegistrationBean<MultipartFilter> multipartCsrfFilter() {
        FilterRegistrationBean<MultipartFilter> registration = new FilterRegistrationBean<>();
        registration.setFilter(new MultipartFilter());
        registration.addUrlPatterns("/admin/*");
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE + 10);
        return registration;
    }

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    PasswordEncoder adminPasswordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    UserDetailsService adminUsers(KbProperties properties, PasswordEncoder encoder) {
        KbProperties.Admin admin = properties.getAdmin();
        String username = admin.getUser() == null || admin.getUser().isBlank()
                ? "admin" : admin.getUser().strip();
        String hash = admin.getPasswordHash();
        String password = admin.getPassword();
        if ((hash == null || hash.isBlank()) && (password == null || password.isBlank())) {
            throw new IllegalStateException(
                    "Admin UI is enabled but neither KB_ADMIN_PASSWORD nor "
                            + "KB_ADMIN_PASSWORD_HASH is set");
        }
        String encoded = hash != null && !hash.isBlank() ? hash.strip() : encoder.encode(password);
        return new InMemoryUserDetailsManager(
                User.withUsername(username).password(encoded).roles("ADMIN").build());
    }

    /** Token-protected MCP path(s), independent of the admin session chain. */
    private static String[] mcpPaths(KbProperties properties) {
        String path = properties == null || properties.getMcp() == null
                ? null : properties.getMcp().getPath();
        if (path == null || path.isBlank()) {
            path = "/mcp";
        }
        return new String[] { path, path + "/**" };
    }

    /**
     * Endpoints that authenticate themselves and therefore cannot carry the
     * admin CSRF token: the MCP bearer endpoint and the OAuth token/registration
     * endpoints used by non-browser clients.
     */
    private static String[] csrfExemptPaths(KbProperties properties) {
        String[] mcp = mcpPaths(properties);
        String[] exempt = new String[mcp.length + 1];
        System.arraycopy(mcp, 0, exempt, 0, mcp.length);
        exempt[mcp.length] = "/oauth/**";
        return exempt;
    }
}
