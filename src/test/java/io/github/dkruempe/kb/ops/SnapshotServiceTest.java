package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.zip.ZipFile;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

class SnapshotServiceTest {

    @TempDir
    Path home;

    @Test
    void writesManifestAndDerbyBackupIntoZip() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BackupService backups = mock(BackupService.class);
        when(jdbc.execute(any(ConnectionCallback.class))).thenReturn(Boolean.FALSE);
        when(jdbc.queryForObject(startsWith("SELECT MAX(version)"), eq(Long.class))).thenReturn(4L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM source"), eq(Long.class)))
                .thenReturn(1L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM document"), eq(Long.class)))
                .thenReturn(2L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM section"), eq(Long.class)))
                .thenReturn(3L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM chunk"), eq(Long.class)))
                .thenReturn(4L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM embedding"), eq(Long.class)))
                .thenReturn(5L);
        when(jdbc.queryForList("SELECT name FROM source ORDER BY name", String.class))
                .thenReturn(List.of("test"));
        doAnswer(invocation -> {
            Path directory = Path.of((String) invocation.getArgument(0));
            Files.createDirectories(directory.resolve("kb/seg0"));
            Files.writeString(directory.resolve("kb/service.properties"), "x");
            Files.writeString(directory.resolve("kb/seg0/a"), "x");
            return directory.toString();
        }).when(backups).backup(anyString());

        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        Path target = home.resolve("backup/test.zip");

        new SnapshotService(jdbc, backups, properties).export(target);

        assertThat(Files.readString(target.resolveSibling("test.zip.sha256")))
                .contains("test.zip");
        try (ZipFile zip = new ZipFile(target.toFile())) {
            assertThat(zip.getEntry("manifest.json")).isNotNull();
            assertThat(zip.getEntry("derby/kb/service.properties")).isNotNull();
            String manifest = new String(zip.getInputStream(zip.getEntry("manifest.json"))
                    .readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
            assertThat(manifest).contains("kb-backup/v1", "\"schemaVersion\" : 4",
                    "\"documents\" : 2", "\"chunks\" : 4");
        }
    }

    @Test
    void movesTheFullBackupDatabaseLayoutIntoTheExport() throws Exception {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        BackupService backups = mock(BackupService.class);
        when(jdbc.execute(any(ConnectionCallback.class))).thenReturn(Boolean.FALSE);
        when(jdbc.queryForObject(startsWith("SELECT MAX(version)"), eq(Long.class))).thenReturn(8L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM source"), eq(Long.class)))
                .thenReturn(1L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM document"), eq(Long.class)))
                .thenReturn(2L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM section"), eq(Long.class)))
                .thenReturn(3L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM chunk"), eq(Long.class)))
                .thenReturn(4L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM embedding"), eq(Long.class)))
                .thenReturn(5L);
        when(jdbc.queryForList("SELECT name FROM source ORDER BY name", String.class))
                .thenReturn(List.of("test"));
        doAnswer(invocation -> {
            Path directory = Path.of((String) invocation.getArgument(0));
            Files.createDirectories(directory.resolve("database/kb/seg0"));
            Files.writeString(directory.resolve("database/kb/service.properties"), "x");
            Files.writeString(directory.resolve("database/kb/seg0/a"), "x");
            Files.createDirectories(directory.resolve("raw/ab"));
            Files.writeString(directory.resolve("raw/ab/blob"), "raw");
            return directory.toString();
        }).when(backups).backup(anyString());

        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        Path target = home.resolve("backup/full.zip");
        new SnapshotService(jdbc, backups, properties).export(target);

        try (ZipFile zip = new ZipFile(target.toFile())) {
            assertThat(zip.getEntry("derby/kb/service.properties")).isNotNull();
            assertThat(zip.getEntry("raw/ab/blob")).isNotNull();
        }
    }

    @Test
    void schemaCompatibilityIsForwardOnly() {
        assertThat(SnapshotService.isCompatibleSchema(3)).isTrue();
        assertThat(SnapshotService.isCompatibleSchema(2)).isTrue();
        assertThat(SnapshotService.isCompatibleSchema(
                DatabaseBootstrap.CURRENT_SCHEMA_VERSION)).isTrue();
        assertThat(SnapshotService.isCompatibleSchema(
                DatabaseBootstrap.CURRENT_SCHEMA_VERSION + 1L)).isFalse();
        assertThat(SnapshotService.isCompatibleSchema(-1)).isFalse();
    }
}
