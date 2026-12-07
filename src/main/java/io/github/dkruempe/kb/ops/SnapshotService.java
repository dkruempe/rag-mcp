package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import io.github.dkruempe.kb.config.BuildInfo;
import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.config.DatabaseProduct;
import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Creates the portable backup bundle used by the admin import page.
 *
 * <p>The bundle is a ZIP with {@code manifest.json} and a consistent database
 * backup. Derby is stored as {@code derby/kb/...}; H2 as {@code h2/kb.zip}.
 * Embeddings are part of the database backup. Lucene is deliberately not
 * included: the target rebuilds it from the restored database.</p>
 */
@Service
public class SnapshotService {

    public static final String FORMAT = "kb-backup/v1";
    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss").withZone(ZoneOffset.UTC);

    private final JdbcTemplate jdbc;
    private final BackupService backups;
    private final KbProperties properties;

    public SnapshotService(JdbcTemplate jdbc, BackupService backups, KbProperties properties) {
        this.jdbc = jdbc;
        this.backups = backups;
        this.properties = properties;
    }

    public Path export(Path requestedTarget) throws IOException {
        Path home = Path.of(properties.getHome()).toAbsolutePath().normalize();
        Path target = requestedTarget == null
                ? home.resolve("backup").resolve("kb-backup-" + STAMP.format(Instant.now()) + ".zip")
                : requestedTarget.toAbsolutePath().normalize();
        if (Files.exists(target)) {
            throw new IllegalStateException("Refusing to overwrite existing export: " + target);
        }
        Files.createDirectories(target.getParent());
        Files.createDirectories(home.resolve("backup"));

        Path parent = Files.createTempDirectory(home.resolve("backup"), ".export-");
        // BackupService refuses an existing target, so the bundle gets its own
        // fresh child directory inside the temporary parent.
        Path work = parent.resolve("bundle");
        try {
            backups.backup(work.toString());
            boolean h2 = Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>) DatabaseProduct::isH2));
            String dbProduct = h2 ? "h2" : "derby";
            String dbPath = h2 ? "h2/kb.zip" : "derby/kb";
            // BackupService writes database/kb (Derby) or database/kb.zip (H2).
            // The legacy top-level layout stays accepted for old helpers/tests.
            Path dbSource = work.resolve("database").resolve(h2 ? "kb.zip" : "kb");
            if (!Files.exists(dbSource)) {
                dbSource = work.resolve(h2 ? "kb.zip" : "kb");
            }
            if (!Files.exists(dbSource)) {
                throw new IOException("backup produced no database payload under " + work);
            }
            Path destination = work.resolve(dbPath);
            Files.createDirectories(destination.getParent());
            moveIfDifferent(dbSource, destination);

            Map<String, Object> manifest = new LinkedHashMap<>();
            manifest.put("format", FORMAT);
            manifest.put("createdAt", Instant.now().toString());
            manifest.put("appVersion", appVersion());
            manifest.put("schemaVersion", schemaVersion());
            manifest.put("dbProduct", dbProduct);
            manifest.put("dbPath", dbPath);
            manifest.put("counts", counts());
            manifest.put("sources", sourceNames());
            manifest.put("rawIncluded", Files.isDirectory(work.resolve("raw")));
            Files.writeString(work.resolve("manifest.json"),
                    new tools.jackson.databind.ObjectMapper()
                            .writerWithDefaultPrettyPrinter()
                            .writeValueAsString(manifest));

            zip(work, target);
            BackupBundle.restrictFileToOwner(target);
            String hash = sha256(target);
            Files.writeString(target.resolveSibling(target.getFileName() + ".sha256"),
                    hash + "  " + target.getFileName() + "\n");
            return target;
        } finally {
            deleteRecursively(parent);
        }
    }

    private static void moveIfDifferent(Path source, Path target) throws IOException {
        if (source.toAbsolutePath().normalize().equals(target.toAbsolutePath().normalize())) {
            return;
        }
        Files.move(source, target, StandardCopyOption.REPLACE_EXISTING);
    }

    private long schemaVersion() {
        Long version = jdbc.queryForObject("SELECT MAX(version) FROM schema_version", Long.class);
        return version == null ? 0L : version;
    }

    private Map<String, Long> counts() {
        Map<String, Long> counts = new LinkedHashMap<>();
        counts.put("sources", count("source"));
        counts.put("documents", count("document"));
        counts.put("sections", count("section"));
        counts.put("chunks", count("chunk"));
        counts.put("embeddings", count("embedding"));
        return counts;
    }

    private long count(String table) {
        Long value = jdbc.queryForObject("SELECT COUNT(*) FROM " + table, Long.class);
        return value == null ? 0L : value;
    }

    private List<String> sourceNames() {
        return jdbc.queryForList("SELECT name FROM source ORDER BY name", String.class);
    }

    private static String appVersion() {
        return Optional.ofNullable(BuildInfo.version()).orElse("dev");
    }

    private static void zip(Path root, Path target) throws IOException {
        try (OutputStream file = Files.newOutputStream(target);
                ZipOutputStream zip = new ZipOutputStream(file)) {
            List<Path> files = new ArrayList<>();
            try (var walk = Files.walk(root)) {
                walk.filter(Files::isRegularFile).forEach(files::add);
            }
            files.sort(Comparator.comparing(path -> root.relativize(path).toString()));
            byte[] buffer = new byte[64 * 1024];
            for (Path path : files) {
                String name = root.relativize(path).toString().replace('\\', '/');
                zip.putNextEntry(new ZipEntry(name));
                try (InputStream in = Files.newInputStream(path)) {
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        zip.write(buffer, 0, read);
                    }
                }
                zip.closeEntry();
            }
        }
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

    static void deleteRecursively(Path path) throws IOException {
        if (path == null || !Files.exists(path)) {
            return;
        }
        try (var walk = Files.walk(path)) {
            for (Path item : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(item);
            }
        }
    }

    /** Used by tests and callers that need the same schema compatibility rule. */
    public static boolean isCompatibleSchema(long version) {
        return version >= 0 && version <= DatabaseBootstrap.CURRENT_SCHEMA_VERSION;
    }
}
