package org.example.kb.admin;

import org.example.kb.config.KbProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Security for the admin UI. When admin is disabled the regular read-only UI is
 * open as before. When enabled, only /admin and /api/admin require a session;
 * the read-only pages and the separately token-protected /mcp endpoint keep
 * their existing access model.
 */
@Configuration
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
public class AdminSecurityConfiguration {

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "false", matchIfMissing = true)
    SecurityFilterChain openWebSecurity(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth.anyRequest().permitAll())
                .csrf(AbstractHttpConfigurer::disable);
        return http.build();
    }

    @Bean
    @ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
    SecurityFilterChain adminSecurity(HttpSecurity http) throws Exception {
        http.authorizeHttpRequests(auth -> auth
                        .requestMatchers("/admin/login", "/assets/**", "/actuator/health",
                                "/", "/dashboard", "/status", "/search", "/document/**",
                                "/api/dashboard/**", "/mcp").permitAll()
                        .requestMatchers("/admin/**", "/api/admin/**").hasRole("ADMIN")
                        .anyRequest().permitAll())
                .formLogin(form -> form
                        .loginPage("/admin/login")
                        .loginProcessingUrl("/admin/login")
                        .defaultSuccessUrl("/admin", true)
                        .failureUrl("/admin/login?error")
                        .permitAll())
                .logout(logout -> logout
                        .logoutUrl("/admin/logout")
                        .logoutSuccessUrl("/admin/login?logout")
                        .invalidateHttpSession(true)
                        .deleteCookies("JSESSIONID"))
                .csrf(csrf -> csrf.ignoringRequestMatchers("/mcp"));
        return http.build();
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
        String encoded = hash != null && !hash.isBlank() ? hash : encoder.encode(password);
        return new InMemoryUserDetailsManager(
                User.withUsername(username).password(encoded).roles("ADMIN").build());
    }
}
