package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.ops.BackupBundle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminBackupServiceTest {

    @Test
    void listsAndVerifiesCompleteBundles(@TempDir Path home) throws Exception {
        KbProperties properties = properties(home);
        writeBundle(home.resolve("backup"), "kb-test");

        AdminBackupService service = new AdminBackupService(properties);
        List<AdminBackupService.BackupEntry> entries = service.list();

        assertThat(entries).hasSize(1);
        assertThat(entries.get(0).name()).isEqualTo("kb-test");
        assertThat(entries.get(0).valid()).isTrue();
        assertThat(service.verify("kb-test")).contains("complete");
    }

    @Test
    void usesTheConfiguredBackupRoot(@TempDir Path home, @TempDir Path external) throws Exception {
        KbProperties properties = properties(home);
        properties.setBackupRoot(external.toString());
        writeBundle(external, "kb-full");

        AdminBackupService service = new AdminBackupService(properties);

        assertThat(service.list()).extracting(AdminBackupService.BackupEntry::name)
                .containsExactly("kb-full");
        assertThat(service.list().get(0).valid()).isTrue();
        assertThat(service.verify("kb-full")).contains("complete");
    }

    @Test
    void payloadOnlyDirectoryWithoutManifestIsNotComplete(@TempDir Path home) throws Exception {
        KbProperties properties = properties(home);
        Path legacy = home.resolve("backup").resolve("kb-test").resolve("kb");
        Files.createDirectories(legacy);
        Files.writeString(legacy.resolve("service.properties"), "derby");
        Path payloadOnly = home.resolve("backup").resolve("kb-payload").resolve("database/kb");
        Files.createDirectories(payloadOnly);
        Files.writeString(payloadOnly.resolve("service.properties"), "derby");

        AdminBackupService service = new AdminBackupService(properties);

        assertThat(service.list()).allMatch(entry -> !entry.valid());
        assertThat(service.verify("kb-test"))
                .contains("incomplete")
                .contains("manifest")
                .doesNotContain("complete:");
        assertThat(service.verify("kb-payload"))
                .contains("incomplete")
                .contains("manifest");
    }

    @Test
    void corruptManifestChecksumIsReportedAsIncomplete(@TempDir Path home) throws Exception {
        KbProperties properties = properties(home);
        Path bundle = writeBundle(home.resolve("backup"), "kb-corrupt");
        Files.writeString(bundle.resolve("database/kb/service.properties"), "tampered");

        AdminBackupService service = new AdminBackupService(properties);

        assertThat(service.list().get(0).valid()).isFalse();
        assertThat(service.verify("kb-corrupt"))
                .contains("incomplete or corrupt")
                .contains("checksum");
    }

    @Test
    void reportsMissingAndRejectsPathTraversal(@TempDir Path home) throws Exception {
        KbProperties properties = properties(home);
        AdminBackupService service = new AdminBackupService(properties);

        assertThat(service.verify("missing")).contains("not found");
        assertThatThrownBy(() -> service.verify("../escape"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    private static KbProperties properties(Path home) {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        return properties;
    }

    private static Path writeBundle(Path root, String name) throws Exception {
        Path bundle = root.resolve(name);
        Path database = bundle.resolve("database");
        Path db = database.resolve("kb");
        Files.createDirectories(db);
        Files.writeString(db.resolve("service.properties"), "derby");
        Files.writeString(db.resolve("dummy"), "x");
        Map<String, String> checksums = BackupBundle.checksums(database).entrySet().stream()
                .collect(Collectors.toMap(entry -> "database/" + entry.getKey(),
                        Map.Entry::getValue));
        BackupBundle.writeManifest(bundle, BackupBundle.manifest("derby", 1L, Map.of(),
                List.of(), checksums, 0, 0,
                BackupBundle.rawDigest(bundle.resolve("raw"), false)));
        return bundle;
    }
}
