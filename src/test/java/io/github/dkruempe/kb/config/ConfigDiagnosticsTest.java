package io.github.dkruempe.kb.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class ConfigDiagnosticsTest {

    @TempDir
    Path home;

    @Test
    void reportsAnUnauthenticatedNonLoopbackMcpEndpointAsError() {
        KbProperties properties = properties("0.0.0.0", "");

        List<ConfigDiagnostics.Finding> findings = ConfigDiagnostics.inspect(properties);

        assertThat(findings).anyMatch(finding -> finding.code().equals("mcp-exposed")
                && finding.severity() == ConfigDiagnostics.Severity.ERROR);
    }

    @Test
    void acceptsLoopbackWithoutAToken() {
        KbProperties properties = properties("127.0.0.1", "");

        assertThat(ConfigDiagnostics.inspect(properties))
                .noneMatch(finding -> finding.code().startsWith("mcp-")
                        && finding.severity() == ConfigDiagnostics.Severity.ERROR);
    }

    @Test
    void warnsAboutAShortToken() {
        KbProperties properties = properties("127.0.0.1", "short");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("mcp-token-short"));
    }

    @Test
    void warnsAboutAPlaintextAdminPassword() {
        KbProperties properties = properties("127.0.0.1", "");
        properties.getAdmin().setEnabled(true);
        properties.getAdmin().setPassword("plain");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("admin-plaintext-password"));
    }

    @Test
    void usesTheEffectiveServerAddressWhenItOverridesTheMcpHost() {
        KbProperties properties = properties("127.0.0.1", "");
        System.setProperty("server.address", "0.0.0.0");
        try {
            assertThat(ConfigDiagnostics.inspect(properties))
                    .anyMatch(finding -> finding.code().equals("mcp-exposed"));
        } finally {
            System.clearProperty("server.address");
        }
    }

    @Test
    void reportsAMissingHomeAsError() {
        KbProperties properties = properties("127.0.0.1", "");
        properties.setHome(home.resolve("does-not-exist").toString());

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("home-missing")
                        && finding.severity() == ConfigDiagnostics.Severity.ERROR);
    }

    @Test
    void reportsAWorldWritableHomeOnPosixFilesystems() throws Exception {
        assumeTrue(Files.getFileStore(home).supportsFileAttributeView("posix"));
        Files.setPosixFilePermissions(home, PosixFilePermissions.fromString("rwxrwxrwx"));
        KbProperties properties = properties("127.0.0.1", "");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("home-world-writable"));
    }

    private KbProperties properties(String host, String token) {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        properties.getMcp().setHost(host);
        properties.getMcp().setToken(token);
        return properties;
    }
}
