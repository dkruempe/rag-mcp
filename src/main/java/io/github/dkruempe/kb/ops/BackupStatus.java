package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Read-only state of the backup directory: bundle count, newest usable bundle
 * and its age. "Usable" means a directory carrying a readable manifest with the
 * supported full-backup format ({@link BackupBundle#FORMAT}); a legacy
 * directory without a manifest or a malformed manifest cannot be restored and
 * is counted as unreadable instead of being mistaken for a backup.
 *
 * <p>This is the single interpretation used by {@code doctor}, the dashboard and
 * the retention guard, so all three report the same directory and verdict.</p>
 */
public final class BackupStatus {

    /** Below this age the dashboard does not warn. */
    public static final int STALE_AFTER_DAYS = 7;

    /**
     * @param root       backup root that was inspected
     * @param available  true when at least one manifest bundle exists
     * @param newest     directory name of the newest usable bundle, nullable
     * @param createdAt  manifest {@code createdAt} (or directory mtime), nullable
     * @param ageDays    age in whole days, null when no date is known
     * @param bundles    usable bundle count
     * @param unreadable bundle directories without a readable manifest
     * @param problem    why no bundle is available, null when available
     */
    public record Status(Path root, boolean available, String newest, Instant createdAt,
            Long ageDays, int bundles, int unreadable, String problem) {

        public boolean stale() {
            return ageDays != null && ageDays > STALE_AFTER_DAYS;
        }
    }

    private BackupStatus() {
    }

    public static Status inspect(String home, String configuredRoot, Clock clock) {
        if ((configuredRoot == null || configuredRoot.isBlank())
                && (home == null || home.isBlank())) {
            return new Status(Path.of("."), false, null, null, null, 0, 0,
                    "no home directory configured");
        }
        Path root = configuredRoot != null && !configuredRoot.isBlank()
                ? Path.of(configuredRoot).toAbsolutePath().normalize()
                : Path.of(home).toAbsolutePath().normalize().resolve("backup");
        if (!Files.isDirectory(root)) {
            return new Status(root, false, null, null, null, 0, 0,
                    "no backup directory");
        }
        List<Path> candidates;
        try (var entries = Files.list(root)) {
            candidates = entries.filter(Files::isDirectory).sorted().toList();
        } catch (IOException e) {
            return new Status(root, false, null, null, null, 0, 0,
                    "backup directory cannot be listed");
        }
        Instant newest = null;
        String newestName = null;
        int usable = 0;
        int unreadable = 0;
        for (Path candidate : candidates) {
            Path manifest = candidate.resolve(BackupBundle.MANIFEST);
            if (!Files.isRegularFile(manifest)) {
                continue;
            }
            Instant createdAt = manifestCreatedAt(manifest, candidate);
            if (createdAt == null) {
                unreadable++;
                continue;
            }
            usable++;
            if (newest == null || createdAt.isAfter(newest)
                    || (createdAt.equals(newest) && newestName != null
                            && candidate.getFileName().toString().compareTo(newestName) > 0)) {
                newest = createdAt;
                newestName = candidate.getFileName().toString();
            }
        }
        if (usable == 0) {
            return new Status(root, false, null, null, null, 0, unreadable,
                    unreadable == 0 ? "no manifest backup bundle"
                            : "no usable manifest backup bundle (" + unreadable
                                    + " unreadable)");
        }
        Long ageDays = newest == null ? null
                : Math.max(0L, Duration.between(newest, clock.instant()).toDays());
        return new Status(root, true, newestName, newest, ageDays, usable, unreadable, null);
    }

    /**
     * Reads the manifest contract ({@link BackupBundle#readManifest}) and
     * requires the supported format plus a parseable createdAt; the directory
     * mtime is only a fallback for a manifest that carries no timestamp.
     * Unreadable JSON, an unsupported format or a missing manifest return null
     * so the bundle is reported as unreadable rather than silently trusted.
     */
    private static Instant manifestCreatedAt(Path manifest, Path bundle) {
        try {
            BackupBundle.Manifest parsed = BackupBundle.readManifest(bundle);
            if (!BackupBundle.FORMAT.equals(parsed.format())) {
                return null;
            }
            if (parsed.createdAt() != null && !parsed.createdAt().isBlank()) {
                return Instant.parse(parsed.createdAt());
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
        try {
            return Files.getLastModifiedTime(bundle).toInstant();
        } catch (IOException e) {
            return null;
        }
    }
}
