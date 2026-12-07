package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.config.KbInstanceLock;
import io.github.dkruempe.kb.config.KbInstanceLockException;

/**
 * Offline import step. It runs before Spring/Derby starts (the Docker entrypoint
 * invokes it when {@code import/pending.json} exists), verifies the bundle and
 * swaps the Derby directory. The previous database is kept under
 * {@code backup/pre-import-<UTC>}; the caller rebuilds Lucene afterwards.
 */
public final class ImportCli {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss").withZone(ZoneOffset.UTC);
    private static final long MAX_UNCOMPRESSED_BYTES = 16L * 1024 * 1024 * 1024;
    private static final int MAX_ENTRIES = 200_000;

    private ImportCli() {
    }

    public static boolean isOfflineMode(String mode) {
        return "apply-import".equals(mode);
    }

    public static int apply(Path requestedHome, PrintStream out) {
        Path home = requestedHome.toAbsolutePath().normalize();
        Path pending = home.resolve("import").resolve("pending.json");
        if (!Files.isRegularFile(pending)) {
            out.println("apply-import: no pending import");
            return 0;
        }
        try (KbInstanceLock lock = KbInstanceLock.acquire(home)) {
            return applyLocked(home, pending, out);
        } catch (KbInstanceLockException e) {
            out.println("apply-import: another kb process is running for " + home);
            out.println("apply-import: stop serve before applying an import");
            return 1;
        } catch (Exception e) {
            out.println("apply-import: failed: " + message(e));
            return 1;
        }
    }

    private static int applyLocked(Path home, Path pendingFile, PrintStream out) {
        String id = "unknown";
        Path work = null;
        Path backupDb = null;
        Path backupRaw = null;
        Path targetDb = home.resolve("derby").resolve("kb");
        boolean oldDbMoved = false;
        boolean oldRawMoved = false;
        boolean swapped = false;
        boolean rawSwapped = false;
        try {
            JsonNode pending = JSON.readTree(Files.readString(pendingFile));
            id = requiredText(pending, "id");
            if (!id.matches("[0-9a-fA-F-]{36}")) {
                throw new IllegalArgumentException("invalid import id");
            }
            String bundleName = requiredText(pending, "bundle");
            String expectedHash = requiredText(pending, "sha256");
            Path importRoot = home.resolve("import").normalize();
            Path bundle = importRoot.resolve(bundleName).normalize();
            if (!bundle.startsWith(importRoot)) {
                throw new IllegalArgumentException("bundle must live under import/");
            }
            if (!Files.isRegularFile(bundle)) {
                throw new IllegalArgumentException("bundle not found: " + bundle);
            }
            String actualHash = sha256(bundle);
            if (!actualHash.equalsIgnoreCase(expectedHash)) {
                throw new IllegalArgumentException("bundle checksum mismatch");
            }

            work = home.resolve("import").resolve("work").resolve(id);
            SnapshotService.deleteRecursively(work);
            Files.createDirectories(work);
            extract(bundle, work);

            JsonNode manifest = JSON.readTree(
                    Files.readString(work.resolve("manifest.json")));
            validateManifest(manifest);
            Path newDb = work.resolve("derby").resolve("kb").normalize();
            if (!newDb.startsWith(work) || !isDerbyBackup(newDb)) {
                throw new IllegalArgumentException("bundle has no usable Derby database");
            }

            String stamp = STAMP.format(Instant.now());
            Path backupRoot = home.resolve("backup").resolve("pre-import-" + stamp);
            while (Files.exists(backupRoot)) {
                backupRoot = home.resolve("backup").resolve("pre-import-" + stamp + "-"
                        + id.substring(0, Math.min(8, id.length())));
            }
            backupDb = backupRoot.resolve("kb");
            if (Files.exists(targetDb)) {
                Files.createDirectories(backupRoot);
                move(targetDb, backupDb);
                oldDbMoved = true;
            }

            Files.createDirectories(targetDb.getParent());
            move(newDb, targetDb);
            Files.deleteIfExists(targetDb.resolve("db.lck"));
            swapped = true;

            // Full bundles also carry raw originals. Replace them together with the
            // database so citations stay resolvable; a legacy DB-only bundle keeps
            // the current raw tree.
            Path newRaw = work.resolve("raw");
            Path targetRaw = home.resolve("raw");
            if (Files.isDirectory(newRaw)) {
                backupRaw = backupRoot.resolve("raw");
                if (Files.isDirectory(targetRaw)) {
                    Files.createDirectories(backupRoot);
                    move(targetRaw, backupRaw);
                    oldRawMoved = true;
                }
                move(newRaw, targetRaw);
                rawSwapped = true;
            }

            writeResult(home, Map.of(
                    "status", "APPLIED",
                    "id", id,
                    "message", "Database replaced; Lucene rebuild follows on startup.",
                    "appliedAt", Instant.now().toString(),
                    "backupPath", relative(home, backupDb),
                    "schemaVersion", manifest.path("schemaVersion").asLong(0)),
                    true);
            Files.createDirectories(pendingFile.getParent().resolve("applied"));
            Files.move(pendingFile, pendingFile.getParent().resolve("applied").resolve(id + ".json"),
                    StandardCopyOption.REPLACE_EXISTING);
            updateBundleStatus(home, id, "APPLIED");
            out.println("apply-import: applied " + id
                    + (oldDbMoved ? " (previous database: " + relative(home, backupDb) + ")" : ""));
            return 0;
        } catch (Exception e) {
            if (swapped) {
                // The database is already in place. Do not roll back a successful
                // swap just because bookkeeping (result file / pending rename)
                // failed; returning 0 lets the entrypoint rebuild Lucene.
                try {
                    Files.createDirectories(pendingFile.getParent().resolve("applied"));
                    Files.move(pendingFile,
                            pendingFile.getParent().resolve("applied").resolve(id + ".json"),
                            StandardCopyOption.REPLACE_EXISTING);
                } catch (IOException ignored) {
                    // A leftover pending file is idempotent on the next start.
                }
                updateBundleStatus(home, id, "APPLIED");
                out.println("apply-import: database replaced; bookkeeping warning: "
                        + message(e));
                return 0;
            }
            if (oldDbMoved && !Files.exists(targetDb) && backupDb != null
                    && Files.exists(backupDb)) {
                try {
                    move(backupDb, targetDb);
                } catch (IOException rollback) {
                    out.println("apply-import: rollback failed: " + message(rollback));
                }
            }
            if (rawSwapped) {
                try {
                    SnapshotService.deleteRecursively(home.resolve("raw"));
                } catch (IOException rollback) {
                    out.println("apply-import: raw cleanup after failure: " + message(rollback));
                }
            }
            if (oldRawMoved && backupRaw != null && Files.exists(backupRaw)) {
                try {
                    move(backupRaw, home.resolve("raw"));
                } catch (IOException rollback) {
                    out.println("apply-import: raw rollback failed: " + message(rollback));
                }
            }
            try {
                writeResult(home, Map.of(
                        "status", "FAILED",
                        "id", id,
                        "message", message(e),
                        "appliedAt", Instant.now().toString(),
                        "backupPath", backupDb == null ? "" : relative(home, backupDb)),
                        false);
                Path failed = pendingFile.getParent().resolve("failed");
                Files.createDirectories(failed);
                Files.move(pendingFile, failed.resolve(id + "-" + Instant.now().toEpochMilli()
                        + ".json"), StandardCopyOption.REPLACE_EXISTING);
                updateBundleStatus(home, id, "FAILED");
            } catch (IOException ignored) {
                // The failure has already been reported; keep the original pending file if possible.
            }
            out.println("apply-import: failed: " + message(e));
            return 1;
        } finally {
            if (work != null) {
                try {
                    SnapshotService.deleteRecursively(work);
                } catch (IOException ignored) {
                    // Best-effort cleanup; the next import uses a fresh work directory.
                }
            }
        }
    }

    private static void validateManifest(JsonNode manifest) {
        String format = manifest.path("format").asText("");
        if (!SnapshotService.FORMAT.equals(format)) {
            throw new IllegalArgumentException("unsupported bundle format: " + format);
        }
        String dbProduct = manifest.path("dbProduct").asText("");
        if (!"derby".equals(dbProduct)) {
            throw new IllegalArgumentException("only Derby bundles are supported here: " + dbProduct);
        }
        if (!"derby/kb".equals(manifest.path("dbPath").asText(""))) {
            throw new IllegalArgumentException("unexpected dbPath in manifest");
        }
        long schema = manifest.path("schemaVersion").asLong(-1);
        if (schema < 0 || schema > DatabaseBootstrap.CURRENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException("schema version " + schema
                    + " is not compatible with this binary ("
                    + DatabaseBootstrap.CURRENT_SCHEMA_VERSION + ")");
        }
    }

    private static boolean isDerbyBackup(Path db) {
        return Files.isRegularFile(db.resolve("service.properties"))
                && Files.isDirectory(db.resolve("seg0"));
    }

    private static void extract(Path bundle, Path target) throws IOException {
        long total = 0;
        int entries = 0;
        byte[] buffer = new byte[64 * 1024];
        try (InputStream file = Files.newInputStream(bundle);
                ZipInputStream zip = new ZipInputStream(file)) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries++;
                if (entries > MAX_ENTRIES) {
                    throw new IOException("archive has too many entries");
                }
                String name = entry.getName().replace('\\', '/');
                Path output = target.resolve(name).normalize();
                if (!output.startsWith(target)) {
                    throw new IOException("archive entry escapes target: " + name);
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(output);
                    continue;
                }
                Files.createDirectories(output.getParent());
                try (OutputStream out = Files.newOutputStream(output)) {
                    int read;
                    while ((read = zip.read(buffer)) >= 0) {
                        total += read;
                        if (total > MAX_UNCOMPRESSED_BYTES) {
                            throw new IOException("archive is too large when expanded");
                        }
                        out.write(buffer, 0, read);
                    }
                }
            }
        }
    }

    private static void writeResult(Path home, Map<String, Object> values, boolean atomic)
            throws IOException {
        Path result = home.resolve("import").resolve("last-result.json");
        Files.createDirectories(result.getParent());
        ObjectNode node = JSON.createObjectNode();
        values.forEach((key, value) -> {
            if (value instanceof Long longValue) {
                node.put(key, longValue);
            } else if (value instanceof Integer intValue) {
                node.put(key, intValue);
            } else if (value instanceof Boolean boolValue) {
                node.put(key, boolValue);
            } else {
                node.put(key, value == null ? "" : value.toString());
            }
        });
        Path temp = result.resolveSibling("last-result.json.tmp");
        Files.writeString(temp, JSON.writerWithDefaultPrettyPrinter().writeValueAsString(node));
        if (atomic) {
            try {
                Files.move(temp, result, StandardCopyOption.ATOMIC_MOVE,
                        StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException e) {
                Files.move(temp, result, StandardCopyOption.REPLACE_EXISTING);
            }
        } else {
            Files.move(temp, result, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void updateBundleStatus(Path home, String id, String status) {
        Path meta = home.resolve("import").resolve("incoming").resolve(id + ".json");
        if (!Files.isRegularFile(meta)) {
            return;
        }
        try {
            JsonNode node = JSON.readTree(Files.readString(meta));
            if (!(node instanceof ObjectNode object)) {
                return;
            }
            object.put("status", status);
            Path temp = meta.resolveSibling(meta.getFileName() + ".tmp");
            Files.writeString(temp, JSON.writerWithDefaultPrettyPrinter()
                    .writeValueAsString(object));
            Files.move(temp, meta, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException | RuntimeException ignored) {
            // The result file and applied/failed marker remain authoritative.
        }
    }

    private static String requiredText(JsonNode node, String field) {
        String value = node.path(field).asText("");
        if (value.isBlank()) {
            throw new IllegalArgumentException("pending import is missing '" + field + "'");
        }
        return value;
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE);
        } catch (AtomicMoveNotSupportedException e) {
            copyRecursively(from, to);
            SnapshotService.deleteRecursively(from);
        }
    }

    private static void copyRecursively(Path from, Path to) throws IOException {
        Files.walkFileTree(from, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs)
                    throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir)));
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs)
                    throws IOException {
                Files.copy(file, to.resolve(from.relativize(file)),
                        StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.COPY_ATTRIBUTES);
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private static String sha256(Path file) throws IOException {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
                byte[] buffer = new byte[64 * 1024];
                while (in.read(buffer) >= 0) {
                    // DigestInputStream updates the digest.
                }
            }
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private static String relative(Path home, Path path) {
        if (path == null) {
            return "";
        }
        try {
            return home.relativize(path).toString().replace('\\', '/');
        } catch (IllegalArgumentException e) {
            return path.toString();
        }
    }

    private static String message(Exception e) {
        String message = e.getMessage();
        return message == null || message.isBlank() ? e.getClass().getSimpleName() : message;
    }
}
