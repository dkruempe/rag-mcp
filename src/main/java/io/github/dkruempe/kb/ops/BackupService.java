package io.github.dkruempe.kb.ops;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.config.DatabaseProduct;
import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/**
 * Complete backup of the persistent state: the database plus the content-addressed
 * raw originals. Lucene is derived and intentionally absent; it is rebuilt from the
 * database after a restore.
 *
 * <p>The bundle is a directory with {@code manifest.json}, {@code database/} and
 * {@code raw/}. The manifest records per-file checksums for the database and a
 * path/size digest for the raw tree. See {@link BackupBundle} for verification and
 * {@code --kb.mode=restore} for recovery.</p>
 */
@Service
public class BackupService {

    private static final DateTimeFormatter STAMP =
            DateTimeFormatter.ofPattern("yyyy-MM-dd-HHmmss").withZone(ZoneOffset.UTC);

    private final JdbcTemplate jdbc;
    private final KbProperties properties;

    public BackupService(JdbcTemplate jdbc, KbProperties properties) {
        this.jdbc = jdbc;
        this.properties = properties;
    }

    /** Backup root that holds timestamped manifest bundles: {@code kb.backup-root} or home/backup. */
    public static Path backupRoot(KbProperties properties) {
        String configured = properties.getBackupRoot();
        if (configured != null && !configured.isBlank()) {
            return Path.of(configured).toAbsolutePath().normalize();
        }
        String home = properties.getHome();
        Path homePath = home == null || home.isBlank()
                ? Path.of(".").toAbsolutePath().normalize()
                : Path.of(home).toAbsolutePath().normalize();
        return homePath.resolve("backup");
    }

    /** Explicit backup target from {@code kb.backup-dir}, or null for a timestamped bundle. */
    public static String backupTarget(KbProperties properties) {
        String configured = properties.getBackupDir();
        return configured == null || configured.isBlank() ? null : configured;
    }

    public String backup(String requestedDirectory) throws IOException {
        Path home = Path.of(properties.getHome()).toAbsolutePath().normalize();
        Path target;
        if (requestedDirectory == null || requestedDirectory.isBlank()) {
            Path root = backupRoot(properties);
            String base = "kb-" + STAMP.format(Instant.now());
            target = root.resolve(base);
            int suffix = 1;
            while (Files.exists(target)) {
                target = root.resolve(base + "-" + suffix++);
            }
        } else {
            target = Path.of(requestedDirectory).toAbsolutePath().normalize();
        }
        if (Files.exists(target)) {
            throw new IOException("Refusing to overwrite existing backup: " + target);
        }
        Files.createDirectories(target);
        BackupBundle.restrictToOwner(target);

        Path databaseDir = target.resolve(BackupBundle.DATABASE);
        Files.createDirectories(databaseDir);
        Path databaseArchive = databaseDir.resolve("kb.zip");
        boolean h2 = isH2();
        if (h2) {
            // H2 writes a ZIP archive to exactly this file.
            jdbc.execute("BACKUP TO '" + escapeLiteral(databaseArchive.toString()) + "'");
        } else {
            // Derby writes <dir>/kb with the database files.
            jdbc.update("CALL SYSCS_UTIL.SYSCS_BACKUP_DATABASE(?)", databaseDir.toString());
        }

        Path raw = home.resolve("raw");
        long rawBytes = 0;
        long rawFiles = 0;
        if (Files.isDirectory(raw)) {
            rawBytes = BackupBundle.copyTree(raw, target.resolve(BackupBundle.RAW));
            try (var walk = Files.walk(target.resolve(BackupBundle.RAW))) {
                rawFiles = walk.filter(Files::isRegularFile).count();
            }
        }

        String dbProduct = h2 ? "h2" : "derby";
        Map<String, String> checksums = new LinkedHashMap<>();
        BackupBundle.checksums(databaseDir).forEach((relative, hash) ->
                checksums.put("database/" + relative, hash));
        BackupBundle.writeManifest(target, BackupBundle.manifest(
                dbProduct, schemaVersion(), counts(), sourceNames(), checksums,
                rawFiles, rawBytes, BackupBundle.rawDigest(target.resolve(BackupBundle.RAW),
                        false)));
        return target.toString();
    }

    private boolean isH2() {
        Boolean h2 = jdbc.execute((ConnectionCallback<Boolean>) DatabaseProduct::isH2);
        return Boolean.TRUE.equals(h2);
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
        List<String> names = new ArrayList<>();
        for (String name : jdbc.queryForList("SELECT name FROM source ORDER BY name", String.class)) {
            names.add(name);
        }
        return names;
    }

    /** SQL string literals escape single quotes by doubling them. */
    private static String escapeLiteral(String value) {
        return value.replace("'", "''");
    }

    /** Compatibility with callers that report the schema version of a backup. */
    public static int currentSchemaVersion() {
        return DatabaseBootstrap.CURRENT_SCHEMA_VERSION;
    }
}
