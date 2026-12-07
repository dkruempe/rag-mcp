package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/** Read-only backup listing and verification for the admin UI. */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminBackupService {

    public record BackupEntry(String name, Instant modified, long bytes, boolean valid) {
    }

    private final Path root;

    public AdminBackupService(KbProperties properties) {
        this.root = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("backup");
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
        return valid(path) ? "Backup is complete: " + name
                : "Backup is incomplete (no database payload or manifest): " + name;
    }

    private Path safe(String name) {
        if (name == null || name.isBlank() || name.contains("/") || name.contains("\\")
                || name.contains("..")) {
            throw new IllegalArgumentException("Invalid backup name");
        }
        return root.resolve(name).normalize();
    }

    private static boolean valid(Path directory) {
        return Files.isRegularFile(directory.resolve("database").resolve("kb")
                        .resolve("service.properties"))
                || Files.isRegularFile(directory.resolve("database").resolve("kb.zip"))
                || Files.isRegularFile(directory.resolve("kb").resolve("service.properties"))
                || Files.isRegularFile(directory.resolve("kb.zip"));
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
