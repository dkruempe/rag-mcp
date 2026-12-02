package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminSecurityConfigurationTest {

    private final AdminSecurityConfiguration configuration = new AdminSecurityConfiguration();
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    @Test
    void hashesAPlainConfiguredPassword() {
        KbProperties properties = properties();
        properties.getAdmin().setUser("ops");
        properties.getAdmin().setPassword("s3cret");

        UserDetails user = configuration.adminUsers(properties, encoder)
                .loadUserByUsername("ops");

        assertThat(encoder.matches("s3cret", user.getPassword())).isTrue();
        assertThat(user.getPassword()).isNotEqualTo("s3cret");
        assertThat(user.getAuthorities()).extracting(GrantedAuthority::getAuthority)
                .containsExactly("ROLE_ADMIN");
    }

    @Test
    void acceptsAPreHashedBcryptPassword() {
        String hash = encoder.encode("s3cret");
        KbProperties properties = properties();
        properties.getAdmin().setPasswordHash(hash);
        properties.getAdmin().setPassword("ignored");

        UserDetails user = configuration.adminUsers(properties, encoder)
                .loadUserByUsername("admin");

        assertThat(user.getPassword()).isEqualTo(hash);
        assertThat(encoder.matches("s3cret", user.getPassword())).isTrue();
        assertThat(encoder.matches("ignored", user.getPassword())).isFalse();
    }

    @Test
    void defaultsTheUsernameWhenItIsBlank() {
        KbProperties properties = properties();
        properties.getAdmin().setUser("  ");
        properties.getAdmin().setPassword("s3cret");

        assertThat(configuration.adminUsers(properties, encoder)
                .loadUserByUsername("admin")).isNotNull();
    }

    @Test
    void enabledAdminWithoutCredentialsFailsWithAClearMessage() {
        KbProperties missing = properties();
        assertThatThrownBy(() -> configuration.adminUsers(missing, encoder))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("KB_ADMIN_PASSWORD")
                .hasMessageContaining("KB_ADMIN_PASSWORD_HASH");

        KbProperties blank = properties();
        blank.getAdmin().setPassword("   ");
        assertThatThrownBy(() -> configuration.adminUsers(blank, encoder))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("neither");
    }

    private static KbProperties properties() {
        KbProperties properties = new KbProperties();
        properties.getAdmin().setEnabled(true);
        return properties;
    }
}
