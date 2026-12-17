package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.startsWith;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.dkruempe.kb.admin.AdminBackupService;
import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;

class BackupServiceTest {

    @TempDir
    Path temp;

    @Test
    void writesUnderConfiguredBackupRootAndAdminListFindsIt() throws Exception {
        Path home = temp.resolve("home");
        Path root = temp.resolve("external-backups");
        Files.createDirectories(home);
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        properties.setBackupRoot(root.toString());
        JdbcTemplate jdbc = mockH2Jdbc();

        BackupService service = new BackupService(jdbc, properties);
        String target = service.backup(null);

        Path bundle = Path.of(target);
        assertThat(bundle.getParent()).isEqualTo(root.toAbsolutePath().normalize());
        assertThat(bundle.resolve("manifest.json")).isRegularFile();
        AdminBackupService admin = new AdminBackupService(properties);
        assertThat(admin.list()).extracting(AdminBackupService.BackupEntry::name)
                .containsExactly(bundle.getFileName().toString());
        assertThat(admin.list().get(0).valid()).isTrue();
        assertThat(admin.verify(bundle.getFileName().toString())).contains("complete");
    }

    @Test
    void explicitBackupDirWinsOverBackupRoot() throws Exception {
        Path home = temp.resolve("home-explicit");
        Path root = temp.resolve("root-unused");
        Path explicit = temp.resolve("explicit-bundle");
        Files.createDirectories(home);
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        properties.setBackupRoot(root.toString());
        properties.setBackupDir(explicit.toString());
        BackupService service = new BackupService(mockH2Jdbc(), properties);

        String target = service.backup(BackupService.backupTarget(properties));

        assertThat(Path.of(target)).isEqualTo(explicit.toAbsolutePath().normalize());
        assertThat(Path.of(target).resolve("manifest.json")).isRegularFile();
        assertThat(root).doesNotExist();
    }

    @Test
    void backupTargetIsNullWhenBackupDirIsBlank() {
        KbProperties properties = new KbProperties();
        properties.setBackupDir("  ");
        assertThat(BackupService.backupTarget(properties)).isNull();
    }

    private JdbcTemplate mockH2Jdbc() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        doReturn(true).when(jdbc).execute(any(ConnectionCallback.class));
        doAnswer(invocation -> {
            String sql = invocation.getArgument(0);
            int start = sql.indexOf('\'');
            int end = sql.lastIndexOf('\'');
            if (start >= 0 && end > start) {
                Path archive = Path.of(sql.substring(start + 1, end));
                Files.createDirectories(archive.getParent());
                Files.writeString(archive, "h2");
            }
            return null;
        }).when(jdbc).execute(anyString());
        when(jdbc.queryForObject(eq("SELECT MAX(version) FROM schema_version"), eq(Long.class)))
                .thenReturn(1L);
        when(jdbc.queryForObject(startsWith("SELECT COUNT(*) FROM "), eq(Long.class)))
                .thenReturn(0L);
        when(jdbc.queryForList(eq("SELECT name FROM source ORDER BY name"), eq(String.class)))
                .thenReturn(List.of());
        return jdbc;
    }
}
