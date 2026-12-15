package io.github.dkruempe.kb.config;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.Instant;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import tools.jackson.databind.ObjectMapper;

/**
 * Runtime bootstrap that has to happen before Spring (and therefore the database)
 * starts: directory layout, single-instance lock and, for Derby URLs, the Derby
 * system properties. Derby page size is persistent per conglomerate and must be
 * set before the first CREATE TABLE. H2 URLs skip these properties entirely.
 */
public final class KbRuntime {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final PrintStream DEFAULT_OUT = System.out;
    private static final List<String> KNOWN_MODES = List.of(
            "serve", "batch", "rebuild-index", "backup", "export", "eval", "rerank-eval",
            "passage-eval", "pi-sample", "pi-report",
            "stdio", "status", "doctor", "retry-failed", "preflight", "preview", "init",
            "connect", "probe", "apply-import", "restore", "verify-backup", "version",
            "load-test", "duplicate-report", "retention", "answer-eval");
    private static volatile PrintStream stdioOut = DEFAULT_OUT;

    /** Held for the JVM lifetime so the OS lock is never released early. */
    private static volatile KbInstanceLock instanceLock;
    private static volatile Path instanceFile;

    private KbRuntime() {
    }

    public static void prepare(String[] args) throws IOException {
        String home = resolveHome(args);
        Path homePath = Path.of(home).toAbsolutePath().normalize();
        for (String dir : new String[] {"derby", "lucene", "raw", "logs", "backup", "models",
                "import"}) {
            Files.createDirectories(homePath.resolve(dir));
        }

        acquireInstanceLock(homePath);
        writeInstanceFile(homePath, resolveMode(args), resolveMcpPort(args));

        System.setProperty("KB_LOG_FILE", logFile(homePath));
        if (isDerbyUrl(resolveDbUrl(args))) {
            // Derby-only knobs. They are harmless for other drivers but would
            // create a misleading derby.log for an H2 database.
            System.setProperty("derby.stream.error.file", homePath.resolve("logs/derby.log").toString());
            System.setProperty("derby.storage.pageSize", property("KB_DERBY_PAGE_SIZE", "16384"));
            System.setProperty("derby.storage.pageCacheSize", property("KB_DERBY_PAGE_CACHE_SIZE", "32768"));
            System.setProperty("derby.language.statementCacheSize", property("KB_DERBY_STATEMENT_CACHE", "500"));
        }

        if ("stdio".equals(resolveMode(args))) {
            // stdout is the JSON-RPC channel. Any accidental println from a
            // library must not corrupt the framing, so it goes to /dev/null.
            stdioOut = System.out;
            System.setOut(new PrintStream(OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8));
        }
    }

    private static String logFile(Path homePath) throws IOException {
        // KB_LOG_FILE lets a packaged installation keep logs outside KB_HOME
        // (for example ~/.local/state/rag-mcp/logs). An explicit value wins; the
        // default keeps the historical layout for a plain checkout.
        String configured = property("KB_LOG_FILE", homePath.resolve("logs/kb.log").toString());
        Path logFile = Path.of(configured).toAbsolutePath().normalize();
        if (logFile.getParent() != null) {
            Files.createDirectories(logFile.getParent());
        }
        return logFile.toString();
    }

    /** The real stdout captured before stdio mode silenced it. */
    public static PrintStream stdioOut() {
        return stdioOut;
    }

    public static String resolveHome(String[] args) {
        return Arrays.stream(args)
                .filter(a -> a.startsWith("--kb.home="))
                .map(a -> a.substring("--kb.home=".length()))
                .findFirst()
                .orElseGet(() -> property("KB_HOME", "./data"));
    }

    /**
     * Annotated pi-sample CSV for the pre-Spring {@code pi-report} dispatch.
     * Empty means the mode is disabled; mirrors {@code kb.eval.pi-labels}.
     */
    public static String resolvePiLabels(String[] args) {
        return flag(args, "--kb.eval.pi-labels=")
                .orElseGet(() -> property("KB_PI_LABELS", ""));
    }

    /**
     * Configured database URL, mirroring Spring's {@code kb.db.url} binding.
     * Derby stays the default; a blank value is treated as "not configured".
     */
    public static String resolveDbUrl(String[] args) {
        return flag(args, "--kb.db.url=")
                .filter(url -> !url.isBlank())
                .orElseGet(() -> property("KB_DB_URL", "jdbc:derby:./data/derby/kb;create=true"));
    }

    /** True for Derby embedded and network URLs, including the implicit default. */
    public static boolean isDerbyUrl(String url) {
        return url == null || url.isBlank()
                || url.trim().toLowerCase(java.util.Locale.ROOT).startsWith("jdbc:derby:");
    }

    public static String resolveMode(String[] args) {
        return Arrays.stream(args)
                .filter(a -> a.startsWith("--kb.mode="))
                .map(a -> a.substring("--kb.mode=".length()))
                .findFirst()
                .orElseGet(() -> property("KB_MODE", "serve"));
    }

    public static String resolveTransport(String[] args) {
        return Arrays.stream(args)
                .filter(a -> a.startsWith("--kb.mcp.transport="))
                .map(a -> a.substring("--kb.mcp.transport=".length()))
                .findFirst()
                .orElseGet(() -> property("KB_MCP_TRANSPORT", "streamable-http"));
    }

    /** Only {@code serve} starts a web server; every other known mode is a short-lived process. */
    public static boolean isWebMode(String mode) {
        return "serve".equals(mode);
    }

    public static List<String> knownModes() {
        return KNOWN_MODES;
    }

    /**
     * Pure validation so the entry point can reject a bad mode before Spring (and Derby)
     * starts. Empty means the mode is known.
     */
    public static Optional<String> validateMode(String mode) {
        if (mode == null || mode.isBlank()) {
            return Optional.of("No mode configured. Known modes: " + String.join(", ", KNOWN_MODES));
        }
        if (!KNOWN_MODES.contains(mode)) {
            return Optional.of("Unknown mode '" + mode + "'. Known modes: "
                    + String.join(", ", KNOWN_MODES));
        }
        return Optional.empty();
    }

    /**
     * stdio only works when both flags agree. A lone {@code --kb.mode=stdio} would otherwise
     * wait forever without an MCP server.
     */
    public static Optional<String> validateStdio(String mode, String transport) {
        if ("stdio".equals(mode) && !"stdio".equals(transport)) {
            return Optional.of("Mode 'stdio' requires transport 'stdio': "
                    + "add --kb.mcp.transport=stdio (or set KB_MCP_TRANSPORT=stdio).");
        }
        return Optional.empty();
    }

    private static synchronized void acquireInstanceLock(Path homePath) throws IOException {
        if (instanceLock != null) {
            return;
        }
        try {
            instanceLock = KbInstanceLock.acquire(homePath);
        } catch (KbInstanceLockException e) {
            throw e;
        }
    }

    private static synchronized void writeInstanceFile(Path homePath, String mode, Integer mcpPort)
            throws IOException {
        if (instanceFile != null) {
            return;
        }
        Map<String, Object> instance = new LinkedHashMap<>();
        instance.put("pid", ProcessHandle.current().pid());
        instance.put("mode", mode);
        instance.put("started_at", Instant.now().toString());
        if (mcpPort != null) {
            instance.put("mcp_port", mcpPort);
        }

        Path target = homePath.resolve("instance.json");
        Path temporary = Files.createTempFile(homePath, "instance-", ".json.tmp");
        try {
            JSON.writerWithDefaultPrettyPrinter().writeValue(temporary.toFile(), instance);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
        instanceFile = target;
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
                Files.deleteIfExists(target);
            } catch (IOException ignored) {
                // Best effort: a stale instance.json is harmless because the lock decides.
            }
        }, "kb-instance-file"));
    }

    public static Integer resolveMcpPort(String[] args) {
        String value = flag(args, "--kb.mcp.port=")
                .orElseGet(() -> property("KB_MCP_PORT", null));
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            return Integer.valueOf(value.trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** Host for pre-Spring commands such as {@code probe}; mirrors {@code kb.mcp.host}. */
    public static String resolveMcpHost(String[] args) {
        return flag(args, "--kb.mcp.host=")
                .orElseGet(() -> property("KB_MCP_HOST", "127.0.0.1"));
    }

    /** Token for {@code connect}; mirrors {@code kb.mcp.token}. */
    public static String resolveMcpToken(String[] args) {
        return flag(args, "--kb.mcp.token=")
                .orElseGet(() -> property("KB_MCP_TOKEN", ""));
    }

    /** Backup bundle for {@code restore}/{@code verify-backup}. */
    public static String resolveRestoreFrom(String[] args) {
        return flag(args, "--kb.restore-from=")
                .orElseGet(() -> property("KB_RESTORE_FROM", null));
    }

    /** Deep verification re-hashes every raw blob; the default checks the tree. */
    public static boolean resolveDeepVerify(String[] args) {
        String value = flag(args, "--kb.restore-deep-verify=")
                .orElseGet(() -> property("KB_RESTORE_DEEP_VERIFY", "false"));
        return "true".equalsIgnoreCase(value == null ? "" : value.trim());
    }

    private static Optional<String> flag(String[] args, String prefix) {
        return Arrays.stream(args)
                .filter(a -> a.startsWith(prefix))
                .map(a -> a.substring(prefix.length()))
                .findFirst();
    }

    private static String property(String key, String defaultValue) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            value = System.getProperty(key);
        }
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
