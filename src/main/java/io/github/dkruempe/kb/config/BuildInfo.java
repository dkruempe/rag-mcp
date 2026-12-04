package io.github.dkruempe.kb.config;

import java.io.IOException;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Properties;
import java.util.regex.Pattern;

/**
 * Build identity for provenance. The Maven build writes {@code git.properties}
 * through {@code git-commit-id-maven-plugin}; runtime containers may also set
 * {@code KB_BUILD_SHA} and {@code KB_BUILD_DIRTY}.
 *
 * <p>This is intentionally static and dependency-free: status/health calls must
 * not fail because a build stamp is missing.</p>
 */
public final class BuildInfo {

    private static final Properties GIT = load();
    private static final String WORKTREE_COMMIT = loadText("/git-commit.txt");
    private static final String WORKTREE_DIRTY = loadText("/git-dirty.txt");
    private static final String BUILD_TIME = loadText("/build-time.txt");
    private static final Pattern COMMIT_SHA = Pattern.compile("[0-9a-fA-F]{7,40}");

    private BuildInfo() {
    }

    public static String commit() {
        for (String value : new String[] {env("KB_BUILD_SHA"), WORKTREE_COMMIT,
                GIT.getProperty("git.commit.id.abbrev"), GIT.getProperty("git.commit.id")}) {
            if (value != null && COMMIT_SHA.matcher(value.strip()).matches()) {
                return value.strip();
            }
        }
        return "unknown";
    }

    public static boolean dirty() {
        String env = env("KB_BUILD_DIRTY");
        if (env != null && !env.isBlank()) {
            if ("true".equalsIgnoreCase(env)) {
                return true;
            }
            if ("false".equalsIgnoreCase(env)) {
                return false;
            }
            // An unset/unknown Docker build arg must fail closed, not look clean.
            return true;
        }
        if (WORKTREE_DIRTY != null) {
            String value = WORKTREE_DIRTY.strip();
            if (value.isEmpty() || value.startsWith("fatal:") || value.startsWith("git:")) {
                return false;
            }
            return true;
        }
        return "true".equalsIgnoreCase(GIT.getProperty("git.dirty"));
    }

    public static String builtAt() {
        String value = first(env("KB_BUILD_TIME"), BUILD_TIME,
                GIT.getProperty("git.build.time"));
        return value == null || value.isBlank() ? "unknown" : value;
    }

    /**
     * Application version: the Jar manifest, then Maven's packaged
     * {@code pom.properties}. Null in unbundled test/IDE runs, so callers keep
     * their own fallback.
     */
    public static String version() {
        Package pkg = BuildInfo.class.getPackage();
        String manifest = pkg == null ? null : pkg.getImplementationVersion();
        if (manifest != null && !manifest.isBlank()) {
            return manifest.strip();
        }
        return resourceProperty(
                "/META-INF/maven/io.github.dkruempe/kb/pom.properties", "version");
    }

    public static String branch() {
        String value = first(env("KB_BUILD_BRANCH"), GIT.getProperty("git.branch"));
        if (value == null || value.isBlank()
                || value.startsWith("fatal:") || value.startsWith("git:")) {
            return "unknown";
        }
        return value;
    }

    public static Map<String, Object> asMap() {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("build_sha", commit());
        map.put("build_dirty", dirty());
        map.put("build_time", builtAt());
        map.put("build_branch", branch());
        return map;
    }

    private static String first(String... values) {
        for (String value : values) {
            if (value != null && !value.isBlank()) {
                return value;
            }
        }
        return null;
    }

    private static String env(String name) {
        return System.getenv(name);
    }

    private static Properties load() {
        Properties properties = new Properties();
        try (InputStream stream = BuildInfo.class.getResourceAsStream("/git.properties")) {
            if (stream != null) {
                properties.load(stream);
            }
        } catch (IOException e) {
            // A missing or unreadable build stamp is informational only.
        }
        return properties;
    }

    private static String loadText(String resource) {
        try (InputStream stream = BuildInfo.class.getResourceAsStream(resource)) {
            if (stream == null) {
                return null;
            }
            return new String(stream.readAllBytes(), java.nio.charset.StandardCharsets.UTF_8).strip();
        } catch (IOException e) {
            return null;
        }
    }

    private static String resourceProperty(String resource, String key) {
        try (InputStream stream = BuildInfo.class.getResourceAsStream(resource)) {
            if (stream == null) {
                return null;
            }
            Properties properties = new Properties();
            properties.load(stream);
            String value = properties.getProperty(key);
            return value == null || value.isBlank() ? null : value.strip();
        } catch (IOException e) {
            return null;
        }
    }
}
