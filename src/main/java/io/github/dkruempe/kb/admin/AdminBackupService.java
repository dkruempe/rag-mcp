package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.ops.BackupBundle;
import io.github.dkruempe.kb.ops.BackupService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/** Read-only backup listing and verification for the admin UI. */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminBackupService {

    public record BackupEntry(String name, Instant modified, long bytes, boolean valid) {
    }

    private final Path root;

    public AdminBackupService(KbProperties properties) {
        this.root = BackupService.backupRoot(properties);
    }

    public List<BackupEntry> list() throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        List<BackupEntry> result = new ArrayList<>();
        try (var stream = Files.list(root)) {
            for (Path path : stream.toList()) {
                if (!Files.isDirectory(path)) {
                    continue;
                }
                result.add(new BackupEntry(path.getFileName().toString(),
                        Files.getLastModifiedTime(path).toInstant(), size(path), valid(path)));
            }
        }
        result.sort(Comparator.comparing(BackupEntry::modified).reversed());
        return result;
    }

    public String verify(String name) {
        Path path = safe(name);
        if (!Files.isDirectory(path)) {
            return "Backup not found: " + name;
        }
        if (!Files.isRegularFile(path.resolve(BackupBundle.MANIFEST))) {
            return "Backup is incomplete (legacy directory without manifest.json): " + name;
        }
        BackupBundle.Verification verification = BackupBundle.verify(path, false);
        if (verification.ok()) {
            return "Backup is complete: " + name;
        }
        String findings = verification.findings().stream()
                .map(BackupBundle.Finding::code)
                .distinct()
                .collect(Collectors.joining(", "));
        return "Backup is incomplete or corrupt: " + name
                + (findings.isEmpty() ? "" : " (" + findings + ")");
    }

    private Path safe(String name) {
        if (name == null || name.isBlank() || name.contains("/") || name.contains("\\")
                || name.contains("..")) {
            throw new IllegalArgumentException("Invalid backup name");
        }
        return root.resolve(name).normalize();
    }

    private static boolean valid(Path directory) {
        return Files.isRegularFile(directory.resolve(BackupBundle.MANIFEST))
                && BackupBundle.verify(directory, false).ok();
    }

    private static long size(Path path) {
        try (var stream = Files.walk(path)) {
            return stream.filter(Files::isRegularFile).mapToLong(file -> {
                try {
                    return Files.size(file);
                } catch (IOException e) {
                    return 0L;
                }
            }).sum();
        } catch (IOException e) {
            return 0L;
        }
    }
}
