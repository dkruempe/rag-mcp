package org.example.kb.config;

import java.io.IOException;
import java.io.OutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;

/**
 * Runtime bootstrap that has to happen before Spring (and therefore Derby) starts:
 * directory layout and Derby system properties. Derby page size is persistent per
 * conglomerate and must be set before the first CREATE TABLE.
 */
public final class KbRuntime {

    private static final PrintStream DEFAULT_OUT = System.out;
    private static volatile PrintStream stdioOut = DEFAULT_OUT;

    private KbRuntime() {
    }

    public static void prepare(String[] args) throws IOException {
        String home = resolveHome(args);
        Path homePath = Path.of(home).toAbsolutePath().normalize();
        for (String dir : new String[] {"derby", "lucene", "raw", "logs", "backup", "models"}) {
            Files.createDirectories(homePath.resolve(dir));
        }

        System.setProperty("KB_LOG_FILE", homePath.resolve("logs/kb.log").toString());
        System.setProperty("derby.stream.error.file", homePath.resolve("logs/derby.log").toString());
        System.setProperty("derby.storage.pageSize", property("KB_DERBY_PAGE_SIZE", "16384"));
        System.setProperty("derby.storage.pageCacheSize", property("KB_DERBY_PAGE_CACHE_SIZE", "32768"));
        System.setProperty("derby.language.statementCacheSize", property("KB_DERBY_STATEMENT_CACHE", "500"));

        if ("stdio".equals(resolveMode(args))) {
            // stdout is the JSON-RPC channel. Any accidental println from a
            // library must not corrupt the framing, so it goes to /dev/null.
            stdioOut = System.out;
            System.setOut(new PrintStream(OutputStream.nullOutputStream(), true, StandardCharsets.UTF_8));
        }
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

    public static String resolveMode(String[] args) {
        return Arrays.stream(args)
                .filter(a -> a.startsWith("--kb.mode="))
                .map(a -> a.substring("--kb.mode=".length()))
                .findFirst()
                .orElseGet(() -> property("KB_MODE", "serve"));
    }

    public static boolean isWebMode(String mode) {
        return !"batch".equals(mode) && !"rebuild-index".equals(mode) && !"backup".equals(mode)
                && !"eval".equals(mode) && !"stdio".equals(mode);
    }

    private static String property(String key, String defaultValue) {
        String value = System.getenv(key);
        if (value == null || value.isBlank()) {
            value = System.getProperty(key);
        }
        return value == null || value.isBlank() ? defaultValue : value;
    }
}
