package io.github.dkruempe.kb.config;

import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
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

    @Test
    void doesNotReportAnH2SwitchForAnEmptyDerbyDirectory() throws Exception {
        Files.createDirectories(home.resolve("derby"));
        KbProperties properties = properties("127.0.0.1", "");
        properties.getDb().setUrl("jdbc:h2:file:" + home.resolve("h2/kb")
                + ";AUTO_SERVER=TRUE");

        assertThat(ConfigDiagnostics.inspect(properties))
                .noneMatch(finding -> finding.code().equals("db-switched-to-h2"));
    }

    @Test
    void reportsAnH2SwitchWhenARealDerbyPayloadExists() throws Exception {
        Path derby = home.resolve("derby/kb");
        Files.createDirectories(derby);
        Files.writeString(derby.resolve("service.properties"), "derby");
        KbProperties properties = properties("127.0.0.1", "");
        properties.getDb().setUrl("jdbc:h2:file:" + home.resolve("h2/kb")
                + ";AUTO_SERVER=TRUE");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("db-switched-to-h2"));
    }

    @Test
    void oauthWithPasswordIsNotReportedAsAnExposedMcpError() {
        KbProperties properties = properties("0.0.0.0", "");
        properties.getMcp().getOauth().setEnabled(true);
        properties.getMcp().getOauth().setPassword("consent-secret");

        assertThat(ConfigDiagnostics.inspect(properties))
                .noneMatch(finding -> finding.code().equals("mcp-exposed")
                        && finding.severity() == ConfigDiagnostics.Severity.ERROR);
    }

    @Test
    void oauthWithoutPasswordStillReportsAnExposedMcpError() {
        KbProperties properties = properties("0.0.0.0", "");
        properties.getMcp().getOauth().setEnabled(true);
        properties.getMcp().getOauth().setPassword("");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("mcp-exposed")
                        && finding.severity() == ConfigDiagnostics.Severity.ERROR);
    }

    @Test
    void warnsWhenTheLatestBackupIsOlderThanSevenDays() throws Exception {
        writeBackup("kb-stale", Instant.now().minus(8, ChronoUnit.DAYS).toString());
        KbProperties properties = properties("127.0.0.1", "");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("backup-stale"));
    }

    @Test
    void reportsAFreshBackupAsCurrent() throws Exception {
        writeBackup("kb-current", Instant.now().minus(2, ChronoUnit.DAYS).toString());
        KbProperties properties = properties("127.0.0.1", "");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("backup-current"))
                .noneMatch(finding -> finding.code().equals("backup-stale"));
    }

    @Test
    void legacyBackupWithoutManifestDoesNotCountAsABackup() throws Exception {
        Files.createDirectories(home.resolve("backup/kb-2026-10-25/derby"));
        KbProperties properties = properties("127.0.0.1", "");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("backup-missing"));
    }

    @Test
    void aMalformedManifestDoesNotCountAsABackup() throws Exception {
        Path bundle = home.resolve("backup/kb-broken");
        Files.createDirectories(bundle);
        Files.writeString(bundle.resolve("manifest.json"), "{broken");
        KbProperties properties = properties("127.0.0.1", "");

        assertThat(ConfigDiagnostics.inspect(properties))
                .anyMatch(finding -> finding.code().equals("backup-missing")
                        && finding.message().contains("unreadable"));
    }

    private void writeBackup(String name, String createdAt) throws Exception {
        Path bundle = home.resolve("backup").resolve(name);
        Files.createDirectories(bundle);
        Files.writeString(bundle.resolve("manifest.json"),
                "{\"format\":\"kb-full-backup/v1\",\"createdAt\":\"" + createdAt + "\"}");
    }

    private KbProperties properties(String host, String token) {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        properties.getMcp().setHost(host);
        properties.getMcp().setToken(token);
        return properties;
    }
}
