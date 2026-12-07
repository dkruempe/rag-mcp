package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.DatabaseBootstrap;

/**
 * Self-describing full backup bundle: database, raw originals and a manifest with
 * checksums. The manifest is the contract between {@code backup}, {@code verify-backup}
 * and {@code restore}; Lucene, logs and configuration are deliberately excluded.
 *
 * <p>Raw blobs are content-addressed (the file name is the SHA-256), so the manifest
 * records a digest over the sorted path/size list instead of hashing every blob a
 * second time. {@link #verify(Path, boolean)} can additionally re-hash the blobs when
 * the caller asks for a deep check.</p>
 */
public final class BackupBundle {

    public static final String FORMAT = "kb-full-backup/v1";
    public static final String MANIFEST = "manifest.json";
    public static final String DATABASE = "database";
    public static final String RAW = "raw";
    public static final String DERBY_PATH = "database/kb";
    public static final String H2_PATH = "database/kb.zip";

    private static final long MAX_UNCOMPRESSED_BYTES = 64L * 1024 * 1024 * 1024;
    private static final int MAX_ENTRIES = 500_000;
    private static final long MAX_MANIFEST_BYTES = 1024L * 1024L;
    private static final ObjectMapper JSON = new ObjectMapper();

    private BackupBundle() {
    }

    /** Manifest data used by the read/verify path; unknown fields are ignored. */
    public record Manifest(String format, String createdAt, String appVersion,
            long schemaVersion, String dbProduct, String dbPath,
            Map<String, Long> counts, List<String> sources,
            Map<String, String> files, long rawFiles, long rawBytes, String rawDigest) {
    }

    public record Finding(String code, String message) {
        @Override
        public String toString() {
            return "[" + code + "] " + message;
        }
    }

    public record Verification(boolean ok, Manifest manifest, List<Finding> findings) {
    }

    public static Manifest readManifest(Path bundle) throws IOException {
        Path manifestFile = bundle.toAbsolutePath().normalize().resolve(MANIFEST);
        if (Files.isSymbolicLink(manifestFile) || !Files.isRegularFile(manifestFile,
                LinkOption.NOFOLLOW_LINKS)) {
            throw new IllegalArgumentException("not a full backup bundle: " + MANIFEST
                    + " is missing in " + bundle);
        }
        if (Files.size(manifestFile) > MAX_MANIFEST_BYTES) {
            throw new IllegalArgumentException("manifest.json is larger than "
                    + MAX_MANIFEST_BYTES + " bytes");
        }
        JsonNode root = JSON.readTree(Files.readString(manifestFile));
        Map<String, Long> counts = new LinkedHashMap<>();
        JsonNode countsNode = root.path("counts");
        if (countsNode.isObject()) {
            countsNode.properties().forEach(entry ->
                    counts.put(entry.getKey(), entry.getValue().asLong(0)));
        }
        List<String> sources = new ArrayList<>();
        root.path("sources").forEach(node -> sources.add(node.asText()));
        Map<String, String> files = new TreeMap<>();
        JsonNode filesNode = root.path("files");
        if (filesNode.isObject()) {
            filesNode.properties().forEach(entry ->
                    files.put(entry.getKey(), entry.getValue().asText()));
        }
        return new Manifest(
                root.path("format").asText(""),
                root.path("createdAt").asText(""),
                root.path("appVersion").asText("dev"),
                root.path("schemaVersion").asLong(0),
                root.path("dbProduct").asText(""),
                root.path("dbPath").asText(""),
                Map.copyOf(counts),
                List.copyOf(sources),
                Map.copyOf(files),
                root.path("rawFiles").asLong(0),
                root.path("rawBytes").asLong(0),
                root.path("rawDigest").asText(""));
    }

    /**
     * Verifies structure, checksums and schema compatibility. Deep verification also
     * re-hashes every raw blob, which reads the whole raw tree; the cheap default
     * detects missing, extra or resized files.
     */
    public static Verification verify(Path bundle, boolean deep) {
        Path root = bundle.toAbsolutePath().normalize();
        List<Finding> findings = new ArrayList<>();
        Manifest manifest;
        try {
            manifest = readManifest(root);
        } catch (IOException | RuntimeException e) {
            return new Verification(false, null,
                    List.of(new Finding("manifest", e.getMessage())));
        }
        if (!FORMAT.equals(manifest.format())) {
            findings.add(new Finding("format", "unsupported format '" + manifest.format()
                    + "'; expected " + FORMAT));
        }
        if (manifest.schemaVersion() < 0
                || manifest.schemaVersion() > DatabaseBootstrap.CURRENT_SCHEMA_VERSION) {
            findings.add(new Finding("schema", "schema version " + manifest.schemaVersion()
                    + " is newer than this binary (" + DatabaseBootstrap.CURRENT_SCHEMA_VERSION
                    + "); upgrade kb before restoring"));
        }
        if (!"derby".equals(manifest.dbProduct()) && !"h2".equals(manifest.dbProduct())) {
            findings.add(new Finding("database", "unknown dbProduct '" + manifest.dbProduct()
                    + "'"));
        }
        String expectedDbPath = "h2".equals(manifest.dbProduct()) ? H2_PATH : DERBY_PATH;
        if (!expectedDbPath.equals(manifest.dbPath())) {
            findings.add(new Finding("database", "unexpected dbPath '" + manifest.dbPath()
                    + "'; expected " + expectedDbPath));
        }
        for (Map.Entry<String, String> entry : manifest.files().entrySet()) {
            Path file = resolveInside(root, entry.getKey());
            if (file == null) {
                findings.add(new Finding("path", "manifest entry escapes the bundle: "
                        + entry.getKey()));
                continue;
            }
            if (Files.isSymbolicLink(file) || !Files.isRegularFile(file,
                    LinkOption.NOFOLLOW_LINKS)) {
                findings.add(new Finding("missing", entry.getKey()));
                continue;
            }
            try {
                if (!sha256(file).equalsIgnoreCase(entry.getValue())) {
                    findings.add(new Finding("checksum", entry.getKey()));
                }
            } catch (IOException e) {
                findings.add(new Finding("unreadable", entry.getKey() + ": " + e.getMessage()));
            }
        }
        Path database = resolveInside(root, manifest.dbPath());
        try {
            if (database != null) {
                rejectSymlink(database);
            }
        } catch (IOException e) {
            findings.add(new Finding("database", e.getMessage()));
        }
        if (database == null || !Files.exists(database)) {
            findings.add(new Finding("database", "database payload is missing: "
                    + manifest.dbPath()));
        } else if ("derby".equals(manifest.dbProduct())
                && (!Files.isDirectory(database)
                        || !Files.isRegularFile(database.resolve("service.properties")))) {
            findings.add(new Finding("database", "Derby payload has no service.properties"));
        } else if ("h2".equals(manifest.dbProduct()) && !Files.isRegularFile(database)) {
            findings.add(new Finding("database", "H2 payload is not a zip file"));
        }
        if (manifest.rawFiles() > 0) {
            Path raw = root.resolve(RAW);
            try {
                // The manifest stores the cheap path/size digest. Deep verification
                // re-hashes each content-addressed blob and checks the name, but it
                // must not compare that different digest to the cheap one.
                String digest = rawDigest(raw, false);
                if (!digest.equalsIgnoreCase(manifest.rawDigest())) {
                    findings.add(new Finding("raw-checksum",
                            "raw file list or sizes differ from the manifest"));
                }
                if (deep) {
                    verifyRawBlobNames(raw, findings);
                }
            } catch (IOException e) {
                findings.add(new Finding("raw", "cannot read raw payload: " + e.getMessage()));
            }
        }
        return new Verification(findings.isEmpty(), manifest, List.copyOf(findings));
    }

    /** Deep check: a content-addressed blob's file name must be its SHA-256. */
    private static void verifyRawBlobNames(Path raw, List<Finding> findings) throws IOException {
        if (!Files.isDirectory(raw)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(raw)) {
            for (Path file : walk.filter(path -> Files.isRegularFile(path,
                    LinkOption.NOFOLLOW_LINKS)).toList()) {
                String name = file.getFileName().toString();
                if (!name.matches("[0-9a-fA-F]{64}")) {
                    findings.add(new Finding("raw-name", "unexpected raw file name: "
                            + raw.relativize(file)));
                    continue;
                }
                if (!sha256(file).equalsIgnoreCase(name)) {
                    findings.add(new Finding("raw-content", "raw blob content does not match its "
                            + "file name: " + raw.relativize(file)));
                }
            }
        }
    }

    /** Writes the manifest atomically as the last file of a new bundle. */
    public static void writeManifest(Path bundle, Manifest manifest) throws IOException {
        ObjectNode root = JSON.createObjectNode();
        root.put("format", manifest.format());
        root.put("createdAt", manifest.createdAt());
        root.put("appVersion", manifest.appVersion());
        root.put("schemaVersion", manifest.schemaVersion());
        root.put("dbProduct", manifest.dbProduct());
        root.put("dbPath", manifest.dbPath());
        ObjectNode counts = root.putObject("counts");
        manifest.counts().forEach(counts::put);
        var sources = root.putArray("sources");
        manifest.sources().forEach(sources::add);
        ObjectNode files = root.putObject("files");
        new TreeMap<>(manifest.files()).forEach(files::put);
        root.put("rawFiles", manifest.rawFiles());
        root.put("rawBytes", manifest.rawBytes());
        root.put("rawDigest", manifest.rawDigest());
        Path target = bundle.resolve(MANIFEST);
        Path temporary = Files.createTempFile(bundle, "manifest-", ".tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), root);
            Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    /** Checksums every regular file below a directory, keyed by '/' relative path. */
    public static Map<String, String> checksums(Path root) throws IOException {
        Map<String, String> result = new TreeMap<>();
        if (!Files.isDirectory(root)) {
            return result;
        }
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(root)) {
            for (Path path : walk.toList()) {
                rejectSymlink(path);
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    files.add(path);
                }
            }
        }
        for (Path file : files) {
            result.put(root.relativize(file).toString().replace('\\', '/'), sha256(file));
        }
        return result;
    }

    /** Sorted (relative path, size) digest; stable across filesystems. */
    public static String rawDigest(Path rawRoot, boolean includeContent) throws IOException {
        rejectSymlink(rawRoot);
        if (!Files.isDirectory(rawRoot)) {
            return sha256Hex(new byte[0]);
        }
        MessageDigest digest = sha256Digest();
        List<Path> files = new ArrayList<>();
        try (Stream<Path> walk = Files.walk(rawRoot)) {
            for (Path path : walk.toList()) {
                rejectSymlink(path);
                if (Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
                    files.add(path);
                }
            }
        }
        files.sort(Comparator.comparing(path -> rawRoot.relativize(path).toString()));
        for (Path file : files) {
            String relative = rawRoot.relativize(file).toString().replace('\\', '/');
            digest.update(relative.getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            digest.update(Long.toString(Files.size(file)).getBytes(StandardCharsets.UTF_8));
            digest.update((byte) 0);
            if (includeContent) {
                try (InputStream in = Files.newInputStream(file)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        digest.update(buffer, 0, read);
                    }
                }
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    /** Copies a directory tree without following symbolic links. */
    public static long copyTree(Path from, Path to) throws IOException {
        rejectSymlink(from);
        if (!Files.isDirectory(from)) {
            return 0;
        }
        long[] bytes = {0};
        try (Stream<Path> walk = Files.walk(from)) {
            for (Path source : walk.toList()) {
                Path relative = from.relativize(source);
                Path target = to.resolve(relative);
                if (Files.isSymbolicLink(source)) {
                    throw new IOException("refusing to copy symbolic link: " + source);
                }
                if (Files.isDirectory(source)) {
                    Files.createDirectories(target);
                } else if (Files.isRegularFile(source)) {
                    Files.createDirectories(target.getParent());
                    Files.copy(source, target, StandardCopyOption.REPLACE_EXISTING);
                    bytes[0] += Files.size(target);
                }
            }
        }
        return bytes[0];
    }

    public static void deleteRecursively(Path path) throws IOException {
        if (path == null || !Files.exists(path, LinkOption.NOFOLLOW_LINKS)) {
            return;
        }
        try (Stream<Path> walk = Files.walk(path)) {
            for (Path item : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(item);
            }
        }
    }

    /**
     * Restricts the bundle root to owner-only permissions; a backup contains raw
     * documents. Best effort on non-POSIX filesystems.
     */
    public static void restrictToOwner(Path path) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rwx------"));
        } catch (UnsupportedOperationException | IOException e) {
            // Windows/ACL filesystems: nothing portable to do.
        }
    }

    /** Restricts a regular file to the owner (e.g. a portable export). */
    public static void restrictFileToOwner(Path path) {
        try {
            Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
        } catch (UnsupportedOperationException | IOException e) {
            // Windows/ACL filesystems: best effort, as for directories.
        }
    }

    public static boolean hasOwnerOnlyPermissions(Path path) {
        try {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path);
            return !permissions.contains(PosixFilePermission.GROUP_WRITE)
                    && !permissions.contains(PosixFilePermission.OTHERS_WRITE)
                    && !permissions.contains(PosixFilePermission.GROUP_READ)
                    && !permissions.contains(PosixFilePermission.OTHERS_READ);
        } catch (UnsupportedOperationException | IOException e) {
            return true;
        }
    }

    /** Restores the H2 backup zip into {@code <home>/h2}. */
    public static void extractH2(Path archive, Path home) throws IOException {
        Path target = home.resolve("h2");
        deleteRecursively(target);
        Files.createDirectories(target);
        long total = 0;
        int entries = 0;
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(archive))) {
            ZipEntry entry;
            while ((entry = zip.getNextEntry()) != null) {
                entries++;
                if (entries > MAX_ENTRIES) {
                    throw new IOException("backup zip has too many entries");
                }
                Path resolved = target.resolve(entry.getName()).normalize();
                if (!resolved.startsWith(target)) {
                    throw new IOException("backup zip entry escapes the target: "
                            + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(resolved);
                    continue;
                }
                Files.createDirectories(resolved.getParent());
                try (OutputStream out = Files.newOutputStream(resolved)) {
                    byte[] buffer = new byte[64 * 1024];
                    int read;
                    while ((read = zip.read(buffer)) >= 0) {
                        total += read;
                        if (total > MAX_UNCOMPRESSED_BYTES) {
                            throw new IOException("backup zip is too large");
                        }
                        out.write(buffer, 0, read);
                    }
                }
            }
        }
    }

    public static Manifest manifest(String dbProduct, long schemaVersion,
            Map<String, Long> counts, List<String> sources, Map<String, String> databaseFiles,
            long rawFiles, long rawBytes, String rawDigest) {
        return new Manifest(FORMAT, java.time.Instant.now().toString(),
                java.util.Optional.ofNullable(BuildInfo.version()).orElse("dev"),
                schemaVersion, dbProduct, "h2".equals(dbProduct) ? H2_PATH : DERBY_PATH,
                Map.copyOf(counts), List.copyOf(sources), Map.copyOf(databaseFiles),
                rawFiles, rawBytes, rawDigest);
    }

    private static void rejectSymlink(Path path) throws IOException {
        if (Files.isSymbolicLink(path)) {
            throw new IOException("refusing to follow symbolic link in backup: " + path);
        }
    }

    private static Path resolveInside(Path root, String relative) {
        if (relative == null || relative.isBlank()) {
            return null;
        }
        Path candidate;
        try {
            candidate = Path.of(relative);
        } catch (RuntimeException e) {
            return null;
        }
        if (candidate.isAbsolute()) {
            return null;
        }
        Path resolved = root.resolve(candidate).normalize();
        return resolved.startsWith(root) ? resolved : null;
    }

    public static String sha256(Path file) throws IOException {
        MessageDigest digest = sha256Digest();
        try (DigestInputStream in = new DigestInputStream(Files.newInputStream(file), digest)) {
            byte[] buffer = new byte[64 * 1024];
            while (in.read(buffer) >= 0) {
                // DigestInputStream updates the digest.
            }
        }
        return HexFormat.of().formatHex(digest.digest());
    }

    private static String sha256Hex(byte[] value) {
        return HexFormat.of().formatHex(sha256Digest().digest(value));
    }

    private static MessageDigest sha256Digest() {
        try {
            return MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }
}
