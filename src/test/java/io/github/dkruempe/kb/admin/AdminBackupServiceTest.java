package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminBackupServiceTest {

    @Test
    void listsAndVerifiesBackups(@TempDir Path home) throws Exception {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        Path backup = home.resolve("backup").resolve("kb-test").resolve("kb");
        Files.createDirectories(backup);
        Files.writeString(backup.resolve("service.properties"), "derby");
        Files.writeString(backup.resolve("dummy"), "x");

        AdminBackupService service = new AdminBackupService(properties);
        List<AdminBackupService.BackupEntry> entries = service.list();

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).name()).isEqualTo("kb-test");
        assertThat(entries.get(0).valid()).isTrue();
        assertThat(service.verify("kb-test")).contains("complete");
    }

    @Test
    void verifiesTheFullBundleLayout(@TempDir Path home) throws Exception {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        Path bundle = home.resolve("backup").resolve("kb-full").resolve("database/kb");
        Files.createDirectories(bundle);
        Files.writeString(bundle.resolve("service.properties"), "derby");
        Files.writeString(home.resolve("backup/kb-full/manifest.json"), "{}");

        AdminBackupService service = new AdminBackupService(properties);

        assertThat(service.verify("kb-full")).contains("complete");
    }

    @Test
    void reportsIncompleteAndRejectsPathTraversal(@TempDir Path home) throws Exception {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        Files.createDirectories(home.resolve("backup").resolve("incomplete"));

        AdminBackupService service = new AdminBackupService(properties);

        assertThat(service.verify("incomplete")).contains("incomplete");
        assertThatThrownBy(() -> service.verify("../escape"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
