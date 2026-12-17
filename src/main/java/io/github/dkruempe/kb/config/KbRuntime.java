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
import java.util.Properties;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Runtime bootstrap that has to happen before Spring (and therefore the database)
 * starts: directory layout, single-instance lock and, for Derby URLs, the Derby
 * system properties. Derby page size is persistent per conglomerate and must be
 * set before the first CREATE TABLE. H2 URLs skip these properties entirely.
 */
public final class KbRuntime {

    private static final ObjectMapper JSON = new ObjectMapper();
    private static final YAMLMapper YAML = YAMLMapper.builder().build();
    private static final Pattern PLACEHOLDER = Pattern.compile("\\$\\{([^}:]+)(?::([^}]*))?\\}");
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
     * Command-line flag and environment/system property win over
     * {@code --spring.config.additional-location} YAML/properties; the Derby
     * default is derived from the resolved {@code kb.home} instead of a
     * hard-coded {@code ./data}. A blank value is treated as "not configured".
     */
    public static String resolveDbUrl(String[] args) {
        String flagValue = flag(args, "--kb.db.url=")
                .filter(url -> !url.isBlank())
                .orElse(null);
        if (flagValue != null) {
            return flagValue;
        }
        String configured = property("KB_DB_URL", null);
        if (configured != null) {
            return configured;
        }
        String home = resolveHome(args);
        String fromConfig = dbUrlFromAdditionalConfig(args, home);
        if (fromConfig != null && !fromConfig.isBlank()) {
            return fromConfig;
        }
        return defaultDbUrl(home);
    }

    private static String defaultDbUrl(String home) {
        String base = home == null || home.isBlank() ? "./data" : home;
        while (base.length() > 1 && (base.endsWith("/") || base.endsWith("\\"))) {
            base = base.substring(0, base.length() - 1);
        }
        return "jdbc:derby:" + base + "/derby/kb;create=true";
    }

    private static String dbUrlFromAdditionalConfig(String[] args, String home) {
        for (Path file : additionalConfigFiles(args)) {
            String url = dbUrlFromFile(file, home);
            if (url != null && !url.isBlank()) {
                return url;
            }
        }
        return null;
    }

    private static List<Path> additionalConfigFiles(String[] args) {
        String configured = flag(args, "--spring.config.additional-location=")
                .filter(value -> !value.isBlank())
                .orElse(null);
        if (configured == null) {
            configured = property("SPRING_CONFIG_ADDITIONAL_LOCATION", null);
        }
        if (configured == null) {
            configured = System.getProperty("spring.config.additional-location");
        }
        if (configured == null || configured.isBlank()) {
            return List.of();
        }
        List<Path> files = new java.util.ArrayList<>();
        for (String part : configured.split(",")) {
            String entry = part.strip();
            while (entry.startsWith("optional:")) {
                entry = entry.substring("optional:".length());
            }
            if (entry.startsWith("file:")) {
                entry = entry.substring("file:".length());
            }
            if (entry.isEmpty() || entry.startsWith("classpath:")) {
                continue;
            }
            try {
                Path path = Path.of(entry);
                if (Files.isRegularFile(path)) {
                    files.add(path);
                }
            } catch (RuntimeException ignored) {
                // A malformed location is Spring's problem; pre-Spring keeps the default.
            }
        }
        return files;
    }

    private static String dbUrlFromFile(Path file, String home) {
        try {
            String value;
            if (file.getFileName().toString().endsWith(".properties")) {
                Properties properties = new Properties();
                try (var in = Files.newInputStream(file)) {
                    properties.load(in);
                }
                value = properties.getProperty("kb.db.url");
            } else {
                JsonNode root = YAML.readTree(Files.readString(file));
                value = configText(root, "kb", "db", "url");
                if (value == null) {
                    value = root.path("kb.db.url").asText(null);
                }
            }
            return value == null ? null : resolvePlaceholders(value.strip(), home);
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static String configText(JsonNode root, String... segments) {
        JsonNode node = root;
        for (String segment : segments) {
            if (node == null) {
                return null;
            }
            node = node.path(segment);
        }
        if (node == null || node.isMissingNode() || node.isNull()) {
            return null;
        }
        String text = node.asText(null);
        return text == null || text.isBlank() ? null : text;
    }

    private static String resolvePlaceholders(String value, String home) {
        String expanded = value.replace("${kb.home}", home).replace("${KB_HOME}", home);
        for (int pass = 0; pass < 5; pass++) {
            Matcher matcher = PLACEHOLDER.matcher(expanded);
            StringBuilder out = new StringBuilder();
            boolean changed = false;
            while (matcher.find()) {
                String key = matcher.group(1).strip();
                String fallback = matcher.group(2);
                String replacement = property(key, null);
                if (replacement == null) {
                    replacement = fallback == null ? matcher.group(0) : fallback;
                }
                changed = !replacement.equals(matcher.group(0)) || changed;
                matcher.appendReplacement(out, Matcher.quoteReplacement(replacement));
            }
            matcher.appendTail(out);
            expanded = out.toString();
            if (!changed) {
                break;
            }
        }
        return expanded;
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

    /**
     * Configured MCP endpoint path for pre-Spring {@code init}/{@code connect};
     * mirrors {@code kb.mcp.path}. Flag and environment win over
     * {@code --spring.config.additional-location}; blank defaults to {@code /mcp}.
     */
    public static String resolveMcpPath(String[] args) {
        String flagValue = flag(args, "--kb.mcp.path=")
                .filter(value -> !value.isBlank())
                .orElse(null);
        if (flagValue != null) {
            return normalizeMcpPath(flagValue);
        }
        String configured = property("KB_MCP_PATH", null);
        if (configured != null && !configured.isBlank()) {
            return normalizeMcpPath(configured);
        }
        for (Path file : additionalConfigFiles(args)) {
            String fromConfig = mcpPathFromFile(file, resolveHome(args));
            if (fromConfig != null && !fromConfig.isBlank()) {
                return normalizeMcpPath(fromConfig);
            }
        }
        return "/mcp";
    }

    private static String normalizeMcpPath(String path) {
        String normalized = path.strip();
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    private static String mcpPathFromFile(Path file, String home) {
        try {
            String value;
            if (file.getFileName().toString().endsWith(".properties")) {
                Properties properties = new Properties();
                try (var in = Files.newInputStream(file)) {
                    properties.load(in);
                }
                value = properties.getProperty("kb.mcp.path");
            } else {
                JsonNode root = YAML.readTree(Files.readString(file));
                value = configText(root, "kb", "mcp", "path");
                if (value == null) {
                    value = root.path("kb.mcp.path").asText(null);
                }
            }
            return value == null ? null : resolvePlaceholders(value.strip(), home);
        } catch (IOException | RuntimeException e) {
            return null;
        }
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
