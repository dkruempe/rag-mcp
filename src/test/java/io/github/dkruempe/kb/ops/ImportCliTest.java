package io.github.dkruempe.kb.ops;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class ImportCliTest {

    @TempDir
    Path home;

    @Test
    void appliesBundleAndKeepsPreviousDatabase() throws Exception {
        Path oldDb = home.resolve("derby/kb");
        write(oldDb.resolve("service.properties"), "old");
        write(oldDb.resolve("seg0/old.txt"), "old");
        write(home.resolve("raw/ab/old"), "old-raw");
        Path bundle = bundle(Map.of(
                "derby/kb/service.properties", "new",
                "derby/kb/seg0/new.txt", "new",
                "raw/cd/new", "new-raw"));
        pending("11111111-1111-1111-1111-111111111111", bundle, sha256(bundle));

        int exit = run();

        assertThat(exit).isZero();
        assertThat(Files.readString(home.resolve("derby/kb/seg0/new.txt"))).isEqualTo("new");
        assertThat(Files.readString(home.resolve("derby/kb/service.properties"))).isEqualTo("new");
        assertThat(Files.readString(home.resolve("raw/cd/new"))).isEqualTo("new-raw");
        assertThat(home.resolve("raw/ab/old")).doesNotExist();
        try (var backups = Files.list(home.resolve("backup"))) {
            Path previous = backups.filter(path -> path.getFileName().toString()
                    .startsWith("pre-import-")).findFirst().orElseThrow();
            assertThat(Files.readString(previous.resolve("kb/seg0/old.txt"))).isEqualTo("old");
            assertThat(Files.readString(previous.resolve("raw/ab/old"))).isEqualTo("old-raw");
        }
        assertThat(Files.readString(home.resolve("import/last-result.json")))
                .contains("APPLIED");
        assertThat(home.resolve("import/applied/11111111-1111-1111-1111-111111111111.json"))
                .isRegularFile();
    }

    @Test
    void rejectsChecksumMismatchAndKeepsOldDatabase() throws Exception {
        Path oldDb = home.resolve("derby/kb");
        write(oldDb.resolve("service.properties"), "old");
        write(oldDb.resolve("seg0/old.txt"), "old");
        Path bundle = bundle(Map.of(
                "derby/kb/service.properties", "new",
                "derby/kb/seg0/new.txt", "new"));
        pending("22222222-2222-2222-2222-222222222222", bundle, "0".repeat(64));

        int exit = run();

        assertThat(exit).isEqualTo(1);
        assertThat(Files.readString(home.resolve("derby/kb/seg0/old.txt"))).isEqualTo("old");
        assertThat(Files.exists(home.resolve("derby/kb/seg0/new.txt"))).isFalse();
        assertThat(Files.readString(home.resolve("import/last-result.json")))
                .contains("FAILED");
    }

    @Test
    void rejectsZipEntryOutsideTarget() throws Exception {
        Path oldDb = home.resolve("derby/kb");
        write(oldDb.resolve("service.properties"), "old");
        write(oldDb.resolve("seg0/old.txt"), "old");
        Path bundle = bundle(Map.of(
                "derby/kb/service.properties", "new",
                "derby/kb/seg0/new.txt", "new",
                "../evil.txt", "evil"));
        pending("33333333-3333-3333-3333-333333333333", bundle, sha256(bundle));

        int exit = run();

        assertThat(exit).isEqualTo(1);
        assertThat(Files.exists(home.resolve("evil.txt"))).isFalse();
        assertThat(Files.readString(home.resolve("derby/kb/seg0/old.txt"))).isEqualTo("old");
    }

    @Test
    void rejectsInvalidImportId() throws Exception {
        Path oldDb = home.resolve("derby/kb");
        write(oldDb.resolve("service.properties"), "old");
        write(oldDb.resolve("seg0/old.txt"), "old");
        Path bundle = bundle(Map.of(
                "derby/kb/service.properties", "new",
                "derby/kb/seg0/new.txt", "new"));
        pending("../../evil", bundle, sha256(bundle));

        assertThat(run()).isEqualTo(1);
        assertThat(Files.readString(home.resolve("derby/kb/seg0/old.txt"))).isEqualTo("old");
    }

    @Test
    void noPendingFileIsANoOp() throws Exception {
        assertThat(run()).isZero();
        assertThat(Files.exists(home.resolve("derby/kb"))).isFalse();
    }

    private int run() {
        return ImportCli.apply(home, new PrintStream(new ByteArrayOutputStream()));
    }

    private Path bundle(Map<String, String> files) throws IOException {
        Path target = home.resolve("import/incoming/bundle.zip");
        Files.createDirectories(target.getParent());
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(target))) {
            Map<String, String> all = new LinkedHashMap<>(files);
            all.put("manifest.json",
                    "{\"format\":\"kb-backup/v1\",\"schemaVersion\":3,"
                            + "\"dbProduct\":\"derby\",\"dbPath\":\"derby/kb\","
                            + "\"counts\":{\"documents\":1,\"chunks\":1}}");
            for (Map.Entry<String, String> entry : all.entrySet()) {
                zip.putNextEntry(new ZipEntry(entry.getKey()));
                zip.write(entry.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }
        return target;
    }

    private void pending(String id, Path bundle, String sha) throws IOException {
        Path pending = home.resolve("import/pending.json");
        Files.createDirectories(pending.getParent());
        Files.writeString(pending, "{\"id\":\"" + id + "\",\"bundle\":\"incoming/"
                + bundle.getFileName() + "\",\"sha256\":\"" + sha
                + "\",\"requestedBy\":\"test\",\"requestedAt\":\"2026-10-26T00:00:00Z\"}");
    }

    private static void write(Path path, String text) throws IOException {
        Files.createDirectories(path.getParent());
        Files.writeString(path, text);
    }

    private static String sha256(Path file) throws Exception {
        MessageDigest digest = MessageDigest.getInstance("SHA-256");
        try (var in = Files.newInputStream(file)) {
            byte[] buffer = new byte[8192];
            int read;
            while ((read = in.read(buffer)) >= 0) {
                digest.update(buffer, 0, read);
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }
}
