package io.github.dkruempe.kb.admin;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestInputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import io.github.dkruempe.kb.config.DatabaseBootstrap;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.config.KbRuntime;
import io.github.dkruempe.kb.ops.SnapshotService;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

/**
 * Handles uploaded backup bundles for the admin UI. It never swaps the live
 * database: the upload is validated, stored under {@code KB_HOME/import} and
 * marked pending. The Docker entrypoint applies it through
 * {@code --kb.mode=apply-import} on the next start.
 */
@Service
@ConditionalOnProperty(name = "kb.admin.enabled", havingValue = "true")
public class AdminImportService {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final long MAX_MANIFEST_BYTES = 1L * 1024 * 1024;

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Manifest(
            String format,
            String createdAt,
            String appVersion,
            Long schemaVersion,
            String dbProduct,
            String dbPath,
            Map<String, Long> counts,
            List<String> sources) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Bundle(
            String id,
            String originalName,
            long bytes,
            String sha256,
            String uploadedAt,
            String uploadedBy,
            String status,
            Manifest manifest,
            String message) {
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record Result(
            String status,
            String id,
            String message,
            String appliedAt,
            String backupPath,
            Long schemaVersion) {
    }

    private final Path root;
    private final Path incoming;
    private final Path pendingFile;
    private final Path resultFile;
    private final long maxBytes;
    private final String databaseUrl;
    private final AdminAudit audit;

    public AdminImportService(KbProperties properties, AdminAudit audit) {
        this.root = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("import");
        this.incoming = root.resolve("incoming");
        this.pendingFile = root.resolve("pending.json");
        this.resultFile = root.resolve("last-result.json");
        this.maxBytes = Math.max(1, properties.getAdmin().getImportMaxBytes());
        this.databaseUrl = properties.getDb().getUrl();
        this.audit = audit;
    }

    public long maxBytes() {
        return maxBytes;
    }

    public boolean targetSupportsDerbyImport() {
        return KbRuntime.isDerbyUrl(databaseUrl);
    }

    public String targetDatabaseLabel() {
        if (KbRuntime.isDerbyUrl(databaseUrl)) {
            return "Derby";
        }
        if (databaseUrl != null && databaseUrl.toLowerCase(java.util.Locale.ROOT)
                .startsWith("jdbc:h2:")) {
            return "H2";
        }
        return "unknown";
    }

    public List<Bundle> list() throws IOException {
        if (!Files.isDirectory(incoming)) {
            return List.of();
        }
        String pendingId = pendingId();
        Result result = lastResult();
        List<Bundle> bundles = new ArrayList<>();
        try (var stream = Files.list(incoming)) {
            for (Path path : stream.toList()) {
                if (!path.getFileName().toString().endsWith(".json")) {
                    continue;
                }
                try {
                    Bundle bundle = JSON.readValue(Files.readString(path), Bundle.class);
                    if (bundle.id() == null || !bundle.id().matches("[0-9a-fA-F-]{36}")) {
                        continue;
                    }
                    String status = bundle.status();
                    if (bundle.id().equals(pendingId)) {
                        status = "PENDING";
                    } else if (result != null && bundle.id().equals(result.id())) {
                        status = result.status();
                    }
                    bundles.add(new Bundle(bundle.id(), bundle.originalName(), bundle.bytes(),
                            bundle.sha256(), bundle.uploadedAt(), bundle.uploadedBy(), status,
                            bundle.manifest(), bundle.message()));
                } catch (RuntimeException ignored) {
                    // A partially written or manually edited meta file must not
                    // break the whole page.
                }
            }
        }
        bundles.sort(Comparator.comparing(Bundle::uploadedAt,
                Comparator.nullsLast(Comparator.reverseOrder())));
        return bundles;
    }

    public Bundle store(MultipartFile file, String user) throws IOException {
        requireDerbyTarget();
        if (file == null || file.isEmpty()) {
            throw new IllegalArgumentException("Choose a backup ZIP file.");
        }
        if (file.getSize() > maxBytes) {
            throw new IllegalArgumentException("Backup is larger than the configured limit ("
                    + maxBytes + " bytes).");
        }
        Files.createDirectories(incoming);
        String id = UUID.randomUUID().toString();
        Path part = incoming.resolve(id + ".zip.part");
        Path bundleFile = incoming.resolve(id + ".zip");
        String hash;
        long bytes = 0;
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (InputStream in = new DigestInputStream(file.getInputStream(), digest)) {
                byte[] buffer = new byte[64 * 1024];
                try (var out = Files.newOutputStream(part)) {
                    int read;
                    while ((read = in.read(buffer)) >= 0) {
                        bytes += read;
                        if (bytes > maxBytes) {
                            throw new IllegalArgumentException(
                                    "Backup is larger than the configured limit.");
                        }
                        out.write(buffer, 0, read);
                    }
                }
            }
            hash = HexFormat.of().formatHex(digest.digest());
            move(part, bundleFile);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        } finally {
            Files.deleteIfExists(part);
        }

        Manifest manifest;
        try {
            manifest = readManifest(bundleFile);
        } catch (IOException | RuntimeException e) {
            Files.deleteIfExists(bundleFile);
            throw e;
        }
        Bundle bundle = new Bundle(id, sanitizeName(file.getOriginalFilename()), bytes, hash,
                Instant.now().toString(), user == null ? "admin" : user, "READY", manifest, "");
        writeJson(incoming.resolve(id + ".json"), bundle);
        audit.record(user, "import.upload", id + " " + bundle.originalName(), "READY");
        return bundle;
    }

    public Bundle markPending(String id, String user) throws IOException {
        requireDerbyTarget();
        Bundle bundle = load(id);
        if ("PENDING".equals(bundle.status()) || id.equals(pendingId())) {
            return bundle;
        }
        Path file = incoming.resolve(id + ".zip");
        if (!Files.isRegularFile(file)) {
            throw new IllegalArgumentException("Backup file is missing.");
        }
        String hash = sha256(file);
        if (!hash.equalsIgnoreCase(bundle.sha256())) {
            throw new IllegalArgumentException("Backup checksum changed; upload it again.");
        }
        readManifest(file);
        ObjectNode pending = JSON.createObjectNode();
        pending.put("id", id);
        pending.put("bundle", "incoming/" + id + ".zip");
        pending.put("sha256", hash);
        pending.put("requestedBy", user == null ? "admin" : user);
        pending.put("requestedAt", Instant.now().toString());
        writeJson(pendingFile, pending);
        writeJson(incoming.resolve(id + ".json"), new Bundle(bundle.id(), bundle.originalName(),
                bundle.bytes(), bundle.sha256(), bundle.uploadedAt(), bundle.uploadedBy(),
                "PENDING", bundle.manifest(), bundle.message()));
        audit.record(user, "import.pending", id, "PENDING");
        return bundle;
    }

    public void delete(String id, String user) throws IOException {
        if (id.equals(pendingId())) {
            throw new IllegalArgumentException("Pending import cannot be deleted; apply or restart first.");
        }
        Bundle bundle = load(id);
        Files.deleteIfExists(incoming.resolve(id + ".zip"));
        Files.deleteIfExists(incoming.resolve(id + ".json"));
        audit.record(user, "import.delete", id + " " + bundle.originalName(), "DELETED");
    }

    public Result lastResult() {
        if (!Files.isRegularFile(resultFile)) {
            return null;
        }
        try {
            return JSON.readValue(Files.readString(resultFile), Result.class);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    public String pendingId() {
        if (!Files.isRegularFile(pendingFile)) {
            return "";
        }
        try {
            JsonNode node = JSON.readTree(Files.readString(pendingFile));
            return node.path("id").asText("");
        } catch (IOException | RuntimeException e) {
            return "";
        }
    }

    private Bundle load(String id) throws IOException {
        if (id == null || !id.matches("[0-9a-fA-F-]{36}")) {
            throw new IllegalArgumentException("Invalid import id.");
        }
        Path meta = incoming.resolve(id + ".json");
        if (!Files.isRegularFile(meta)) {
            throw new IllegalArgumentException("Import not found.");
        }
        return JSON.readValue(Files.readString(meta), Bundle.class);
    }

    private Manifest readManifest(Path zipFile) throws IOException {
        try (ZipFile zip = new ZipFile(zipFile.toFile())) {
            ZipEntry entry = zip.getEntry("manifest.json");
            if (entry == null) {
                throw new IllegalArgumentException("Bundle has no manifest.json.");
            }
            if (entry.getSize() > MAX_MANIFEST_BYTES) {
                throw new IllegalArgumentException("manifest.json is too large.");
            }
            try (InputStream in = zip.getInputStream(entry)) {
                Manifest manifest = JSON.readValue(in.readNBytes((int) MAX_MANIFEST_BYTES),
                        Manifest.class);
                validate(manifest);
                return manifest;
            }
        }
    }

    private void requireDerbyTarget() {
        if (!targetSupportsDerbyImport()) {
            throw new IllegalArgumentException("Target database is " + targetDatabaseLabel()
                    + "; the backup import supports Derby only. Set KB_DB_URL to a Derby URL "
                    + "and restart before importing.");
        }
    }

    private static void validate(Manifest manifest) {
        if (manifest == null || !SnapshotService.FORMAT.equals(manifest.format())) {
            throw new IllegalArgumentException("Unsupported backup format.");
        }
        if (!"derby".equals(manifest.dbProduct())) {
            throw new IllegalArgumentException("Only Derby backup bundles are supported.");
        }
        if (!"derby/kb".equals(manifest.dbPath())) {
            throw new IllegalArgumentException("Bundle has an unexpected database path.");
        }
        if (manifest.schemaVersion() == null
                || manifest.schemaVersion() > DatabaseBootstrap.CURRENT_SCHEMA_VERSION) {
            throw new IllegalArgumentException("Bundle schema version is newer than this binary.");
        }
    }

    private static String sanitizeName(String name) {
        if (name == null || name.isBlank()) {
            return "backup.zip";
        }
        String value = name.replace('\\', '/');
        int slash = value.lastIndexOf('/');
        if (slash >= 0) {
            value = value.substring(slash + 1);
        }
        value = value.replaceAll("[\\p{Cntrl}]", "_");
        return value.length() > 200 ? value.substring(0, 200) : value;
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

    private static void writeJson(Path target, Object value) throws IOException {
        Path temp = target.resolveSibling(target.getFileName() + ".tmp");
        Files.createDirectories(target.getParent());
        JSON.writerWithDefaultPrettyPrinter().writeValue(temp.toFile(), value);
        try {
            Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
        }
    }

    private static void move(Path from, Path to) throws IOException {
        try {
            Files.move(from, to, StandardCopyOption.ATOMIC_MOVE,
                    StandardCopyOption.REPLACE_EXISTING);
        } catch (AtomicMoveNotSupportedException e) {
            Files.move(from, to, StandardCopyOption.REPLACE_EXISTING);
        }
    }
}
