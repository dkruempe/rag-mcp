package io.github.dkruempe.kb.config;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import io.github.dkruempe.kb.ops.BackupStatus;


/**
 * Read-only configuration diagnostics for {@code --kb.mode=doctor}.
 *
 * <p>The startup guards already refuse the combinations that would be dangerous
 * (an unauthenticated MCP endpoint on a non-loopback address, the admin UI without
 * a password). This class reports everything else an operator should know about:
 * weak tokens, world-writable data, plaintext admin passwords and a few common
 * misconfigurations. It never changes a file and never prints a secret.</p>
 */
public final class ConfigDiagnostics {

    /** Ordered from most to least urgent. */
    public enum Severity {
        ERROR, WARN, INFO
    }

    public record Finding(Severity severity, String code, String message, String hint) {
        @Override
        public String toString() {
            return severity + " [" + code + "] " + message
                    + (hint == null || hint.isBlank() ? "" : " — " + hint);
        }
    }

    private ConfigDiagnostics() {
    }

    public static List<Finding> inspect(KbProperties properties) {
        List<Finding> findings = new ArrayList<>();
        if (properties == null) {
            return findings;
        }
        inspectMcp(properties, findings);
        inspectAdmin(properties, findings);
        inspectHome(properties, findings);
        inspectDatabase(properties, findings);
        inspectBackups(properties, findings);
        return List.copyOf(findings);
    }

    /**
     * Backup age is a first-class operational signal: a corpus without a recent
     * verified full bundle is one disk failure away from losing the raw PDFs.
     * Only bundles with a manifest count; legacy directories without one are
     * reported as unusable instead of being mistaken for a backup.
     */
    private static void inspectBackups(KbProperties properties, List<Finding> findings) {
        String home = properties.getHome();
        if (home == null || home.isBlank()) {
            return;
        }
        BackupStatus.Status status = BackupStatus.inspect(home, properties.getBackupRoot(),
                java.time.Clock.systemUTC());
        if (!status.available()) {
            Path root = status.root();
            if (!Files.isDirectory(root)) {
                findings.add(new Finding(Severity.WARN, "backup-missing",
                        "No backup directory at " + root + ".",
                        "Run scripts/kb-backup.sh (or --kb.mode=backup) and keep the bundle "
                                + "outside the data directory."));
            } else {
                findings.add(new Finding(Severity.WARN, "backup-missing",
                        "No usable backup bundle under " + root
                                + (status.unreadable() > 0
                                        ? " (" + status.unreadable() + " unreadable)." : "."),
                        "Create and verify a full backup; a legacy directory without "
                                + "manifest.json cannot be restored."));
            }
            return;
        }
        if (status.createdAt() == null || status.ageDays() == null) {
            findings.add(new Finding(Severity.INFO, "backup-undated",
                    status.bundles() + " manifest bundle(s) under " + status.root()
                            + " but none carries a readable createdAt.",
                    "Re-create the bundle with the current version."));
            return;
        }
        long ageDays = status.ageDays();
        if (ageDays > BackupStatus.STALE_AFTER_DAYS) {
            findings.add(new Finding(Severity.WARN, "backup-stale",
                    "Latest manifest backup is " + ageDays + " days old ("
                            + status.createdAt() + ").",
                    "Run scripts/kb-backup.sh and scripts/kb-verify-restore.sh; keep the "
                            + "bundle outside the data directory."));
        } else {
            findings.add(new Finding(Severity.INFO, "backup-current",
                    "Latest manifest backup is " + ageDays + " day(s) old ("
                            + status.createdAt() + ").",
                    null));
        }
    }

    private static void inspectMcp(KbProperties properties, List<Finding> findings) {
        KbProperties.Mcp mcp = properties.getMcp();
        if (mcp == null) {
            return;
        }
        String token = mcp.getToken();
        String host = effectiveHost(properties);
        boolean missing = token == null || token.isBlank();
        boolean loopback = NetAddresses.isLoopback(host);
        boolean oauth = oauthConfigured(mcp);
        if (missing && !loopback) {
            if (oauth) {
                findings.add(new Finding(Severity.INFO, "mcp-remote-oauth",
                        "MCP is reachable on " + host + ":" + mcp.getPort()
                                + " with OAuth authentication.",
                        "Terminate TLS in front of it and configure kb.mcp.oauth.issuer."));
            } else if (mcp.isAllowUnauthenticated()) {
                findings.add(new Finding(Severity.WARN, "mcp-unauthenticated",
                        "MCP is reachable on " + host + ":" + mcp.getPort()
                                + " without a bearer token (explicit opt-out).",
                        "Make sure a reverse proxy authenticates every caller."));
            } else {
                findings.add(new Finding(Severity.ERROR, "mcp-exposed",
                        "MCP is bound to non-loopback host " + host
                                + " without KB_MCP_TOKEN; serve will refuse to start.",
                        "Set KB_MCP_TOKEN or bind kb.mcp.host to 127.0.0.1."));
            }
        }
        if (!missing && token.strip().length() < 16) {
            findings.add(new Finding(Severity.WARN, "mcp-token-short",
                    "The MCP bearer token is shorter than 16 characters.",
                    "Use `openssl rand -base64 32` (or `rag-mcp config token`) to generate one."));
        }
        if (!loopback && !missing) {
            findings.add(new Finding(Severity.INFO, "mcp-remote-token",
                    "MCP is reachable on " + host + ":" + mcp.getPort()
                            + " with token authentication.",
                    "Terminate TLS in front of it; the server itself speaks plain HTTP."));
        }
    }

    /** OAuth authenticates every MCP call only when enabled with a consent password. */
    private static boolean oauthConfigured(KbProperties.Mcp mcp) {
        return mcp.getOauth() != null && mcp.getOauth().isEnabled()
                && mcp.getOauth().getPassword() != null
                && !mcp.getOauth().getPassword().isBlank();
    }

    private static void inspectAdmin(KbProperties properties, List<Finding> findings) {
        KbProperties.Admin admin = properties.getAdmin();
        if (admin == null || !admin.isEnabled()) {
            return;
        }
        boolean hash = admin.getPasswordHash() != null && !admin.getPasswordHash().isBlank();
        boolean password = admin.getPassword() != null && !admin.getPassword().isBlank();
        if (!hash && !password) {
            findings.add(new Finding(Severity.ERROR, "admin-without-password",
                    "The admin UI is enabled but no credential is configured; serve will "
                            + "refuse to start.",
                    "Set KB_ADMIN_PASSWORD_HASH (recommended) or KB_ADMIN_PASSWORD."));
        } else if (!hash && password) {
            findings.add(new Finding(Severity.WARN, "admin-plaintext-password",
                    "The admin password is configured in plaintext.",
                    "Store a BCrypt hash in KB_ADMIN_PASSWORD_HASH and remove "
                            + "KB_ADMIN_PASSWORD."));
        }
        if (properties.getMcp() != null
                && !NetAddresses.isLoopback(effectiveHost(properties))) {
            findings.add(new Finding(Severity.WARN, "admin-remote",
                    "The admin UI is enabled on non-loopback host "
                            + effectiveHost(properties) + ".",
                    "Use a TLS reverse proxy with its own access control."));
        }
    }

    /** The servlet container's effective bind address, not just kb.mcp.host. */
    private static String effectiveHost(KbProperties properties) {
        String server = System.getenv("SERVER_ADDRESS");
        if (server == null || server.isBlank()) {
            server = System.getProperty("server.address");
        }
        if (server != null && !server.isBlank()) {
            return server;
        }
        return properties.getMcp() == null ? "127.0.0.1" : properties.getMcp().getHost();
    }

    private static void inspectHome(KbProperties properties, List<Finding> findings) {
        Path home = Path.of(properties.getHome()).toAbsolutePath().normalize();
        if (!Files.isDirectory(home)) {
            findings.add(new Finding(Severity.ERROR, "home-missing",
                    "KB_HOME does not exist: " + home,
                    "Run --kb.mode=init or create the directory."));
            return;
        }
        if (!Files.isWritable(home)) {
            findings.add(new Finding(Severity.ERROR, "home-readonly",
                    "KB_HOME is not writable: " + home,
                    "Fix the owner/permissions; serve cannot write Derby or the index."));
        }
        if (isWorldWritable(home)) {
            findings.add(new Finding(Severity.WARN, "home-world-writable",
                    "KB_HOME is world-writable: " + home,
                    "Run `chmod 700 " + home + "`; the home contains ingested documents."));
        }
    }

    private static void inspectDatabase(KbProperties properties, List<Finding> findings) {
        String url = properties.getDb() == null ? null : properties.getDb().getUrl();
        Path home = Path.of(properties.getHome()).toAbsolutePath().normalize();
        if (url == null || url.isBlank()) {
            return;
        }
        if (url.startsWith("jdbc:h2:") && hasDerbyPayload(home)) {
            findings.add(new Finding(Severity.INFO, "db-switched-to-h2",
                    "KB_DB_URL selects H2 but this home already contains a Derby database.",
                    "H2 is a fresh-home option; there is no automatic Derby→H2 migration."));
        }
    }

    /**
     * KbRuntime.prepare creates an empty {@code home/derby} directory even for
     * fresh H2 homes, so only real database files count as an existing Derby
     * database.
     */
    private static boolean hasDerbyPayload(Path home) {
        Path database = home.resolve("derby").resolve("kb");
        if (Files.isRegularFile(database.resolve("service.properties"))) {
            return true;
        }
        if (!Files.isDirectory(database)) {
            return false;
        }
        try (var walk = Files.walk(database, 2)) {
            return walk.anyMatch(Files::isRegularFile);
        } catch (IOException e) {
            return false;
        }
    }

    private static boolean isWorldWritable(Path path) {
        try {
            Set<PosixFilePermission> permissions = Files.getPosixFilePermissions(path);
            return permissions.contains(PosixFilePermission.OTHERS_WRITE);
        } catch (UnsupportedOperationException | IOException e) {
            return false;
        }
    }
}
