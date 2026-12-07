package io.github.dkruempe.kb.ops;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;

class BackupBundleTest {

    @TempDir
    Path tmp;

    @Test
    void verifiesACompleteBundleAndDetectsTampering() throws Exception {
        Path bundle = writeBundle();
        BackupBundle.Verification good = BackupBundle.verify(bundle, false);
        assertThat(good.ok()).isTrue();
        assertThat(good.manifest().counts()).containsEntry("documents", 2L);

        Files.writeString(bundle.resolve("database/kb/seg0/a"), "tampered");
        BackupBundle.Verification tampered = BackupBundle.verify(bundle, false);
        assertThat(tampered.ok()).isFalse();
        assertThat(tampered.findings()).anyMatch(finding ->
                finding.code().equals("checksum"));
    }

    @Test
    void detectsAMissingRawBlob() throws Exception {
        Path bundle = writeBundle();
        Files.delete(bundle.resolve("raw/ab/" + blobHash()));

        BackupBundle.Verification verification = BackupBundle.verify(bundle, false);

        assertThat(verification.ok()).isFalse();
        assertThat(verification.findings()).anyMatch(finding ->
                finding.code().equals("raw-checksum"));
    }

    @Test
    void deepVerificationRejectsABlobWhoseNameIsNotItsHash() throws Exception {
        Path raw = tmp.resolve("raw");
        Path blob = raw.resolve("ab").resolve("b".repeat(64));
        Files.createDirectories(blob.getParent());
        Files.writeString(blob, "not the digest");
        assertThat(BackupBundle.verify(writeBundleWithRaw(raw), true).ok()).isFalse();
    }

    @Test
    void refusesSymbolicLinksInRaw() throws Exception {
        Path raw = tmp.resolve("symlink-raw");
        Files.createDirectories(raw.resolve("ab"));
        Path outside = tmp.resolve("outside.txt");
        Files.writeString(outside, "not part of the backup");
        try {
            Files.createSymbolicLink(raw.resolve("ab").resolve("c".repeat(64)), outside);
        } catch (UnsupportedOperationException | java.io.IOException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "symlinks unavailable");
        }

        org.assertj.core.api.Assertions.assertThatThrownBy(
                () -> BackupBundle.rawDigest(raw, false))
                .isInstanceOf(java.io.IOException.class)
                .hasMessageContaining("symbolic link");
    }

    @Test
    void deepVerificationAcceptsACorrectBundle() throws Exception {
        Path bundle = writeBundle();

        BackupBundle.Verification verification = BackupBundle.verify(bundle, true);

        assertThat(verification.ok())
                .withFailMessage(() -> verification.findings().toString())
                .isTrue();
    }

    @Test
    void restoreReplacesDatabaseAndRawAndKeepsAPreRestoreCopy() throws Exception {
        Path home = tmp.resolve("home");
        Files.createDirectories(home.resolve("derby/kb/seg0"));
        Files.writeString(home.resolve("derby/kb/service.properties"), "old");
        Files.createDirectories(home.resolve("raw/old"));
        Files.writeString(home.resolve("raw/old/blob"), "old");
        Files.createDirectories(home.resolve("lucene"));
        Files.writeString(home.resolve("lucene/segments"), "stale");
        Path bundle = writeBundle();

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int code = BackupRestoreCli.run("restore", home, bundle, false,
                new PrintStream(out, true, StandardCharsets.UTF_8));

        assertThat(code).isZero();
        assertThat(Files.readString(home.resolve("derby/kb/service.properties"))).isEqualTo("new");
        assertThat(Files.readString(home.resolve("raw/ab/" + blobHash()))).isEqualTo("raw");
        assertThat(home.resolve("lucene")).doesNotExist();
        try (var backups = Files.list(home.resolve("backup"))) {
            List<Path> preRestore = backups
                    .filter(path -> path.getFileName().toString().startsWith("pre-restore-"))
                    .toList();
            assertThat(preRestore).hasSize(1);
            assertThat(preRestore.get(0).resolve("database/kb/service.properties")).exists();
        }
        assertThat(out.toString(StandardCharsets.UTF_8)).contains("rebuild-index");
    }

    @Test
    void aStagingFailureLeavesTheLiveDatabaseUntouched() throws Exception {
        Path home = tmp.resolve("staging-home");
        Files.createDirectories(home.resolve("derby/kb/seg0"));
        Files.writeString(home.resolve("derby/kb/service.properties"), "live");
        Files.writeString(home.resolve("derby/kb/seg0/live"), "live");
        Path backupPath = home.resolve("backup");
        Files.writeString(backupPath, "not a directory");
        Path bundle = writeBundle();

        int code = BackupRestoreCli.run("restore", home, bundle, false,
                new PrintStream(new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));

        assertThat(code).isEqualTo(1);
        assertThat(Files.readString(home.resolve("derby/kb/service.properties")))
                .isEqualTo("live");
        assertThat(Files.readString(home.resolve("derby/kb/seg0/live"))).isEqualTo("live");
    }

    @Test
    void verifyBackupDoesNotTouchTheHome() throws Exception {
        Path home = tmp.resolve("home");
        Files.createDirectories(home);
        Path bundle = writeBundle();

        int code = BackupRestoreCli.run("verify-backup", home, bundle, false, new PrintStream(
                new ByteArrayOutputStream(), true, StandardCharsets.UTF_8));

        assertThat(code).isZero();
        assertThat(home.resolve("derby")).doesNotExist();
    }

    private static String blobHash() throws Exception {
        java.security.MessageDigest digest = java.security.MessageDigest.getInstance("SHA-256");
        return java.util.HexFormat.of().formatHex(
                digest.digest("raw".getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private Path writeBundle() throws Exception {
        Path raw = tmp.resolve("source-raw");
        Path blob = raw.resolve("ab").resolve(blobHash());
        Files.createDirectories(blob.getParent());
        Files.writeString(blob, "raw");
        return writeBundleWithRaw(raw);
    }

    private Path writeBundleWithRaw(Path raw) throws Exception {
        Path bundle = tmp.resolve("bundle-" + System.nanoTime());
        Files.createDirectories(bundle.resolve("database/kb/seg0"));
        Files.writeString(bundle.resolve("database/kb/service.properties"), "new");
        Files.writeString(bundle.resolve("database/kb/seg0/a"), "a");
        BackupBundle.copyTree(raw, bundle.resolve("raw"));
        long rawFiles = 0;
        long rawBytes = 0;
        try (var walk = Files.walk(bundle.resolve("raw"))) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                rawFiles++;
                rawBytes += Files.size(file);
            }
        }
        Map<String, String> checksums = BackupBundle.checksums(bundle.resolve("database"));
        Map<String, String> prefixed = new java.util.TreeMap<>();
        checksums.forEach((key, value) -> prefixed.put("database/" + key, value));
        BackupBundle.writeManifest(bundle, BackupBundle.manifest("derby", 8,
                Map.of("documents", 2L, "chunks", 4L), List.of("test"), prefixed,
                rawFiles, rawBytes,
                BackupBundle.rawDigest(bundle.resolve("raw"), false)));
        return bundle;
    }
}
