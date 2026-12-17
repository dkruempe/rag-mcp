package io.github.dkruempe.kb.onboarding;

import tools.jackson.core.JacksonException;

import java.io.IOException;
import java.io.PrintStream;
import java.net.ConnectException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * Non-web onboarding commands: {@code init}, {@code connect} and {@code probe}.
 *
 * <p>They are dispatched before Spring starts, so they work without Derby and also
 * while a {@code serve} process holds the instance lock. Nothing here mutates a
 * running knowledge base; {@code init} only writes into its own {@code KB_HOME} and
 * never overwrites existing files.</p>
 */
public final class OnboardingCli {

    public static final String CONFIG_FILE = "application.yml";
    public static final String DEMO_DIR = "demo-docs";

    private static final List<String> OFFLINE_MODES = List.of("init", "connect", "probe");
    private static final List<String> HOME_DIRECTORIES = List.of(
            "derby", "lucene", "raw", "logs", "backup", "models");
    private static final ObjectMapper JSON = new ObjectMapper();

    private OnboardingCli() {
    }

    public static boolean isOfflineMode(String mode) {
        return OFFLINE_MODES.contains(mode);
    }

    /**
     * Creates the home layout, a commented config template and a tiny demo corpus.
     * Existing files are kept byte-for-byte, so repeated runs are safe.
     *
     * @return 0 on success, 1 if the filesystem rejected a write
     */
    public static int init(Path home, String host, int port, PrintStream out) {
        return init(home, host, port, "/mcp", out);
    }

    /**
     * Creates the home layout, config template and demo corpus using a custom MCP
     * endpoint path in the generated configuration.
     */
    public static int init(Path home, String host, int port, String mcpPath, PrintStream out) {
        String endpointPath = normalizeMcpPath(mcpPath);
        Path root = home.toAbsolutePath().normalize();
        List<String> created = new ArrayList<>();
        List<String> kept = new ArrayList<>();
        try {
            for (String directory : HOME_DIRECTORIES) {
                Path path = root.resolve(directory);
                if (Files.isDirectory(path)) {
                    kept.add(relative(root, path) + "/");
                } else {
                    Files.createDirectories(path);
                    created.add(relative(root, path) + "/");
                }
            }

            Path demos = root.resolve(DEMO_DIR);
            if (Files.isDirectory(demos)) {
                kept.add(DEMO_DIR + "/");
            } else {
                Files.createDirectories(demos);
                created.add(DEMO_DIR + "/");
            }
            for (DemoPage page : DEMO_PAGES) {
                Path file = demos.resolve(page.fileName());
                record(root, file, writeIfAbsent(file, page.html()), created, kept);
            }

            Path config = root.resolve(CONFIG_FILE);
            record(root, config, writeIfAbsent(config, configTemplate(root, host, port, endpointPath)),
                    created, kept);
        } catch (IOException e) {
            out.println("init failed: " + message(e));
            out.println("Check permissions for " + root + " and retry.");
            return 1;
        }

        out.println("kb init: " + root);
        if (!created.isEmpty()) {
            out.println("Created:");
            created.forEach(item -> out.println("  + " + item));
        }
        if (!kept.isEmpty()) {
            out.println("Kept (already present, never overwritten):");
            kept.forEach(item -> out.println("  = " + item));
        }
        out.println();
        out.println("Next steps (run from the directory containing the jar):");
        List<String> commands = nextCommands(root, host, port);
        for (int i = 0; i < commands.size(); i++) {
            out.println("  " + (i + 1) + ") " + commands.get(i));
        }
        out.println();
        out.println("The demo source 'demo' reads " + root.resolve(DEMO_DIR)
                + " with kind HTML_DIR; delete the kb.sources entry when you no longer need it.");
        return 0;
    }

    /**
     * Print-only client wiring. No client config is written; the user decides where
     * to merge the snippets.
     */
    public static int connect(String host, int port, String token, Path home, PrintStream out) {
        return connect(host, port, token, home, "/mcp", out);
    }

    public static int connect(String host, int port, String token, Path home, String mcpPath,
            PrintStream out) {
        out.print(connectText(host, port, token, home, mcpPath));
        out.flush();
        return 0;
    }

    public static String connectText(String host, int port, String token, Path home) {
        return connectText(host, port, token, home, "/mcp");
    }

    public static String connectText(String host, int port, String token, Path home,
            String mcpPath) {
        String path = normalizeMcpPath(mcpPath);
        Path root = home.toAbsolutePath().normalize();
        String url = "http://" + authority(host) + ":" + port + path;
        String jar = jarPath();

        Map<String, Object> openCodeServer = new LinkedHashMap<>();
        openCodeServer.put("type", "remote");
        openCodeServer.put("url", url);
        openCodeServer.put("oauth", false);
        if (token != null && !token.isBlank()) {
            openCodeServer.put("headers", Map.of("Authorization", "Bearer " + token));
        }
        Map<String, Object> openCode = new LinkedHashMap<>();
        openCode.put("$schema", "https://opencode.ai/config.json");
        openCode.put("mcp", Map.of("servers", Map.of("kb", openCodeServer)));

        Map<String, Object> claudeServer = new LinkedHashMap<>();
        claudeServer.put("command", "java");
        claudeServer.put("args", List.of(
                "-jar", jar,
                "--kb.mode=stdio",
                "--kb.mcp.transport=stdio",
                "--kb.home=" + root));
        claudeServer.put("env", Map.of("KB_HOME", root.toString()));
        Map<String, Object> claude = Map.of("mcpServers", Map.of("kb", claudeServer));

        StringBuilder text = new StringBuilder(2048);
        text.append("kb connect: client snippets (print-only, no files written)\n\n");
        text.append("1) OpenCode - merge into opencode.json (HTTP, preferred):\n");
        text.append(toJson(openCode)).append('\n');
        text.append('\n');
        text.append("2) Claude Desktop - merge into claude_desktop_config.json (stdio fallback):\n");
        text.append(toJson(claude)).append('\n');
        text.append('\n');
        text.append("Notes:\n");
        text.append("  - HTTP URL: ").append(url).append('\n');
        text.append("  - Start the HTTP server first: ")
                .append(java(jar, "--kb.home=" + root)).append('\n');
        text.append("  - Verify the server: ")
                .append(java(jar, "--kb.mode=probe", "--kb.mcp.host=" + host,
                        "--kb.mcp.port=" + port))
                .append('\n');
        text.append("  - Token: ").append(token == null || token.isBlank()
                ? "not set (loopback only); set kb.mcp.token to require a Bearer token"
                : "set; the OpenCode snippet sends it as a Bearer header").append('\n');
        text.append("  - stdio is a fallback: stop the HTTP server before starting the stdio "
                + "client, because embedded Derby allows one process per KB_HOME.\n");
        return text.toString();
    }

    /**
     * Lightweight HTTP probe against {@code /actuator/health}. It does not perform an
     * MCP handshake and does not need Derby or the instance lock.
     *
     * @return 0 for a reachable, healthy server; 1 for unreachable or unhealthy
     */
    public static int probe(String host, int port, PrintStream out) {
        URI uri = URI.create("http://" + authority(host) + ":" + port + "/actuator/health");
        out.println("Probe: " + uri);
        try {
            HttpClient client = HttpClient.newBuilder()
                    .connectTimeout(Duration.ofSeconds(3))
                    .build();
            HttpRequest request = HttpRequest.newBuilder(uri)
                    .timeout(Duration.ofSeconds(5))
                    .header("Accept", "application/json")
                    .GET()
                    .build();
            HttpResponse<String> response = client.send(request,
                    HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
            out.println("HTTP: " + response.statusCode());
            printHealth(out, response.body());
            if (response.statusCode() >= 200 && response.statusCode() < 300) {
                out.println("Result: server is reachable and healthy.");
                return 0;
            }
            out.println("Result: server is reachable but unhealthy (HTTP "
                    + response.statusCode() + ").");
            out.println("Next step: run --kb.mode=doctor for reasons and hints.");
            return 1;
        } catch (ConnectException e) {
            out.println("Result: no server is listening at " + uri + ".");
            out.println("Start it with: java -jar " + shellArg(jarPath())
                    + "  (serve is the default mode)");
            out.println("Then run this probe again.");
            return 1;
        } catch (IOException | JacksonException e) {
            out.println("Result: probe failed: " + message(e));
            out.println("Check host/port (--kb.mcp.host, --kb.mcp.port) and retry.");
            return 1;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            out.println("Result: probe interrupted.");
            return 1;
        }
    }

    static String configTemplate(Path home, String host, int port) {
        return configTemplate(home, host, port, "/mcp");
    }

    static String configTemplate(Path home, String host, int port, String mcpPath) {
        String root = yamlString(home.toAbsolutePath().normalize().toString());
        String path = normalizeMcpPath(mcpPath);
        return """
                # kb configuration generated by: java -jar kb.jar --kb.mode=init
                #
                # Pass this file explicitly:
                #   java -jar kb.jar --spring.config.additional-location=file:%s
                #
                # Every value below is optional; the bundled application.yml provides the
                # same defaults. Environment variables win where ${...} is used.

                kb:
                  # KB_HOME holds Derby, Lucene, raw blobs, logs, backups and the ONNX model.
                  home: "%s"
                  mode: ${KB_MODE:serve}

                  db:
                    # Derby is the default system of record. KB_DB_URL can point at H2
                    # (jdbc:h2:file:${kb.home}/h2/kb;AUTO_SERVER=TRUE); changing it does
                    # not migrate data.
                    url: ${KB_DB_URL:jdbc:derby:${kb.home}/derby/kb;create=true}

                  index:
                    path: ${kb.home}/lucene

                  embedding:
                    # Set to false for keyword-only search without the ~130 MB ONNX model.
                    enabled: ${KB_EMBEDDING_ENABLED:true}
                    model-path: ${kb.home}/models/multilingual-e5-small.onnx
                    tokenizer-path: ${kb.home}/models/tokenizer.json

                  mcp:
                    transport: ${KB_MCP_TRANSPORT:streamable-http}
                    host: ${KB_MCP_HOST:%s}
                    port: ${KB_MCP_PORT:%d}
                    path: %s
                    # Require "Authorization: Bearer <token>" on this path when non-empty.
                    token: ${KB_MCP_TOKEN:}

                  sources:
                    # Demo corpus written by init. Delete this entry when you add real sources.
                    - kind: HTML_DIR
                      name: demo
                      baseUri: "%s/%s"
                      licenseTag: COMPANY_INTERNAL
                      configJson: '{"product":"demo","lang":"de","recursive":true}'
                """.formatted(root, root, host, port, path, root, DEMO_DIR);
    }

    /** Normalized MCP endpoint path: leading slash, no trailing slash, default {@code /mcp}. */
    private static String normalizeMcpPath(String path) {
        if (path == null || path.isBlank()) {
            return "/mcp";
        }
        String normalized = path.strip();
        if (!normalized.startsWith("/")) {
            normalized = "/" + normalized;
        }
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return normalized;
    }

    static List<String> nextCommands(Path home, String host, int port) {
        Path root = home.toAbsolutePath().normalize();
        String jar = jarPath();
        String config = "--spring.config.additional-location=file:"
                + root.resolve(CONFIG_FILE);
        // --kb.home is required in addition to the config file: KbRuntime resolves the
        // lock file, log file and Derby system properties before Spring reads the YAML.
        String homeFlag = "--kb.home=" + root;
        return List.of(
                java(jar, config, homeFlag, "--kb.mode=batch"),
                java(jar, config, homeFlag),
                java(jar, config, homeFlag, "--kb.mode=status"),
                java(jar, "--kb.mode=probe", "--kb.mcp.host=" + host,
                        "--kb.mcp.port=" + port),
                java(jar, "--kb.mode=connect", homeFlag,
                        "--kb.mcp.host=" + host, "--kb.mcp.port=" + port));
    }

    private static String java(String jar, String... args) {
        List<String> parts = new ArrayList<>();
        parts.add("java");
        parts.add("-jar");
        parts.add(shellArg(jar));
        for (String arg : args) {
            parts.add(shellArg(arg));
        }
        return String.join(" ", parts);
    }

    private static void printHealth(PrintStream out, String body) {
        try {
            JsonNode root = JSON.readTree(body);
            JsonNode kb = root.path("components").path("kb");
            String health = root.path("status").asText("unknown");
            out.println("Health: " + health);
            if (!kb.isMissingNode()) {
                out.println("Component kb: " + kb.path("status").asText("unknown"));
                JsonNode reasons = kb.path("details").path("reasons");
                if (reasons.isArray() && !reasons.isEmpty()) {
                    out.println("Reasons:");
                    reasons.forEach(reason -> out.println("  - " + reason.asText()));
                } else {
                    out.println("Reasons: none");
                }
                JsonNode nextStep = kb.path("details").path("next_step");
                if (!nextStep.isMissingNode() && !nextStep.asText().isBlank()) {
                    out.println("Next step: " + nextStep.asText());
                }
            }
        } catch (JacksonException e) {
            out.println("Body: " + body);
        }
    }

    private static void record(Path root, Path file, boolean written, List<String> created,
            List<String> kept) {
        if (written) {
            created.add(relative(root, file));
        } else {
            kept.add(relative(root, file));
        }
    }

    private static boolean writeIfAbsent(Path file, String content) throws IOException {
        try {
            Files.writeString(file, content, StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
            return true;
        } catch (FileAlreadyExistsException e) {
            return false;
        }
    }

    private static String relative(Path root, Path path) {
        return root.relativize(path).toString().replace('\\', '/');
    }

    private static String yamlString(String value) {
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    private static String authority(String host) {
        String value = host == null || host.isBlank() ? "127.0.0.1" : host.trim();
        if (value.startsWith("[") || !value.contains(":")) {
            return value;
        }
        return "[" + value + "]";
    }

    /** Quotes an argument when it contains whitespace. */
    private static String shellArg(String value) {
        if (value.indexOf(' ') < 0 && value.indexOf('\t') < 0) {
            return value;
        }
        return "\"" + value.replace("\"", "\\\"") + "\"";
    }

    private static String jarPath() {
        // `java -jar kb.jar` sets java.class.path to exactly the launched jar. The
        // protection domain can be null inside Spring Boot's launcher class loader.
        String classPath = System.getProperty("java.class.path", "");
        if (!classPath.isBlank() && !classPath.contains(java.io.File.pathSeparator)) {
            Path direct = Path.of(classPath).toAbsolutePath().normalize();
            if (direct.getFileName().toString().endsWith(".jar") && Files.isRegularFile(direct)) {
                return direct.toString();
            }
        }
        try {
            var source = OnboardingCli.class.getProtectionDomain().getCodeSource();
            if (source != null) {
                Path path = Path.of(source.getLocation().toURI()).toAbsolutePath().normalize();
                if (Files.isRegularFile(path)) {
                    return path.toString();
                }
                if (Files.isDirectory(path)) {
                    Path candidate = path.resolve("../../target/kb.jar").normalize();
                    if (Files.isRegularFile(candidate)) {
                        return candidate.toString();
                    }
                }
            }
        } catch (Exception ignored) {
            // Fall through to the Maven default.
        }
        return Path.of("target/kb.jar").toAbsolutePath().normalize().toString();
    }

    private static String toJson(Object value) {
        try {
            return JSON.writerWithDefaultPrettyPrinter().writeValueAsString(value);
        } catch (JacksonException e) {
            throw new IllegalStateException("Cannot serialize client snippet", e);
        }
    }

    private static String message(Exception e) {
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }

    private record DemoPage(String fileName, String html) {
    }

    private static final List<DemoPage> DEMO_PAGES = List.of(
            new DemoPage("getting-started.html", """
                    <!doctype html>
                    <html lang="en">
                    <head><meta charset="utf-8"><title>Getting started with kb</title></head>
                    <body>
                    <main>
                    <h1>Getting started with kb</h1>
                    <p>kb is a local knowledge base. Derby stores the documents, Lucene serves
                    the search, and an MCP server exposes the tools to OpenCode and Claude
                    Desktop. All data stays on this machine.</p>

                    <h2>Ingest the demo corpus</h2>
                    <p>The <code>batch</code> mode reads the three HTML pages in this directory.
                    The job exits afterwards; the daemon has to be stopped while it runs.</p>
                    <pre><code>java -jar kb.jar --kb.mode=batch</code></pre>

                    <h2>Start the server</h2>
                    <p><code>serve</code> is the default mode. The MCP endpoint lives at
                    <code>http://127.0.0.1:8080/mcp</code>. The page at <code>/</code> is
                    read-only and shows the same state as <code>--kb.mode=status</code>.</p>

                    <h2>First search</h2>
                    <p>Ask your client a question such as "How do I start the server?". The
                    <code>kb_search</code> tool returns hits with a verifiable citation of the
                    form <code>[doc_id:Lx-Ly]</code>. Resolve the line range with
                    <code>kb_get_document</code> before you answer.</p>
                    </main>
                    </body>
                    </html>
                    """),
            new DemoPage("search-basics.html", """
                    <!doctype html>
                    <html lang="en">
                    <head><meta charset="utf-8"><title>Search, filters and citations</title></head>
                    <body>
                    <main>
                    <h1>Search, filters and citations</h1>
                    <p>Search combines BM25 with optional vectors. Every response shows which
                    query actually ran and why a hit was found.</p>

                    <h2>Search modes</h2>
                    <table>
                    <thead><tr><th>Mode</th><th>Behaviour</th></tr></thead>
                    <tbody>
                    <tr><td><code>keyword</code></td><td>BM25 only, fast, no model required.</td></tr>
                    <tr><td><code>hybrid</code></td><td>BM25 plus vectors, fused with RRF.</td></tr>
                    <tr><td><code>vector</code></td><td>Semantic similarity only, needs the model.</td></tr>
                    </tbody>
                    </table>

                    <h2>Filters</h2>
                    <ul>
                    <li><code>product</code> narrows to one product, for example <code>db2</code>.</li>
                    <li><code>lang</code> filters the document language, usually <code>en</code> or <code>de</code>.</li>
                    <li><code>license_tag</code> separates internal from public sources.</li>
                    </ul>

                    <h2>No hits</h2>
                    <p>For an empty result list, <code>kb_search</code> reports a
                    <code>zero_hit_reason</code>: <code>empty_index</code>,
                    <code>filter_mismatch</code> or <code>query_too_specific</code>. It also
                    suggests the next attempt instead of leaving you to rephrase blindly.</p>
                    </main>
                    </body>
                    </html>
                    """),
            new DemoPage("operations.html", """
                    <!doctype html>
                    <html lang="en">
                    <head><meta charset="utf-8"><title>Operations and status</title></head>
                    <body>
                    <main>
                    <h1>Operations and status</h1>
                    <p>Status is honest: it distinguishes ready, degraded and unreachable
                    instead of always reporting "UP".</p>

                    <h2>Status model</h2>
                    <ul>
                    <li><code>READY</code>: Derby and Lucene are consistent and the index is current.</li>
                    <li><code>DEGRADED</code>: the index lags behind or the chunk counts differ.</li>
                    <li><code>DOWN</code>: Derby or Lucene is unreachable.</li>
                    </ul>

                    <h2>Check the status</h2>
                    <p>The CLI knows <code>--kb.mode=status</code>, <code>--kb.mode=doctor</code>
                    and <code>--kb.mode=probe</code>. The probe only calls
                    <code>/actuator/health</code> and needs no MCP handshake. In the browser,
                    <code>/</code> and <code>/status</code> show the same view without write
                    access.</p>

                    <h2>Maintenance</h2>
                    <p><code>--kb.mode=rebuild-index</code> rebuilds Lucene from Derby,
                    <code>--kb.mode=backup</code> backs up Derby, and
                    <code>--kb.mode=retry-failed</code> resets failed documents to
                    <code>PENDING</code>. Logs live under <code>KB_HOME/logs</code>.</p>

                    <h2>One process per KB_HOME</h2>
                    <p>Embedded Derby allows only one process per database. A second start
                    fails with <code>XSDB6</code>; stop the daemon before you run batch, backup
                    or rebuild modes.</p>
                    </main>
                    </body>
                    </html>
                    """));;
}
