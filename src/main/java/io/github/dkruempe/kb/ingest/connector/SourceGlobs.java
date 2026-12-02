package io.github.dkruempe.kb.ingest.connector;

import java.nio.file.FileSystems;
import java.nio.file.Path;
import java.nio.file.PathMatcher;
import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.ingest.SourceConfig;

/**
 * Shared include/exclude glob matching for source connectors.
 *
 * <p>A glob that contains {@code /} is matched against the slash-normalized
 * path; for Git that is the checkout-relative path including {@code subdir}.
 * A glob without {@code /} is matched against the last path segment only, so
 * {@code *} matches every file, including nested ones.</p>
 *
 * <p>{@link #compile(List)} precompiles the {@link PathMatcher}s once per
 * discovery pass; callers keep the returned {@link Compiled} instance for the
 * whole pass.</p>
 */
public final class SourceGlobs {

    private SourceGlobs() {
    }

    /**
     * A list of globs compiled once. An empty list matches nothing.
     */
    public static final class Compiled {

        private static final Compiled EMPTY = new Compiled(List.of());

        private final List<Glob> globs;

        private Compiled(List<Glob> globs) {
            this.globs = globs;
        }

        public boolean isEmpty() {
            return globs.isEmpty();
        }

        /** True when at least one compiled glob matches; null never matches. */
        public boolean matches(String slashNormalizedRelativePath) {
            if (slashNormalizedRelativePath == null || globs.isEmpty()) {
                return false;
            }
            for (Glob glob : globs) {
                if (glob.matches(slashNormalizedRelativePath)) {
                    return true;
                }
            }
            return false;
        }

        private record Glob(boolean hasSlash, PathMatcher matcher, String directoryPrefix) {

            boolean matches(String slashNormalizedRelativePath) {
                String candidate = hasSlash
                        ? slashNormalizedRelativePath
                        : lastSegment(slashNormalizedRelativePath);
                if (matcher.matches(Path.of(candidate))) {
                    return true;
                }
                // A glob ending in "/**" also covers the directory itself, so
                // "docs/**" matches the "docs" index page without synthesizing
                // a second path. "index" stays segment-scoped and cannot match
                // a directory.
                return directoryPrefix != null && candidate.equals(directoryPrefix);
            }
        }
    }

    /**
     * Compiles a glob list. {@code null} and an empty list match nothing; a
     * non-empty list that contains no usable glob is rejected instead of
     * silently behaving like "match nothing".
     */
    public static Compiled compile(List<String> globs) {
        if (globs == null || globs.isEmpty()) {
            return Compiled.EMPTY;
        }
        List<Compiled.Glob> compiled = new ArrayList<>(globs.size());
        for (String glob : globs) {
            if (glob == null || glob.isBlank()) {
                continue;
            }
            String stripped = glob.strip();
            PathMatcher matcher;
            try {
                matcher = FileSystems.getDefault().getPathMatcher("glob:" + stripped);
            } catch (RuntimeException e) {
                throw new ConnectorException("invalid glob '" + stripped + "'", e);
            }
            compiled.add(new Compiled.Glob(stripped.contains("/"), matcher,
                    directoryPrefix(stripped)));
        }
        if (compiled.isEmpty()) {
            throw new ConnectorException("invalid/empty glob list");
        }
        return new Compiled(List.copyOf(compiled));
    }

    /** {@code docs/**} also matches {@code docs}; the bare {@code **} has no prefix. */
    private static String directoryPrefix(String glob) {
        if (!glob.endsWith("/**")) {
            return null;
        }
        String prefix = glob.substring(0, glob.length() - 3);
        return prefix.isEmpty() ? null : prefix;
    }

    /**
     * True when the configured include/exclude globs narrow the default
     * selection, that is, a non-blank include other than {@code *} or any
     * non-blank exclude exists. Connectors use this to distinguish a genuinely
     * empty source from a filter that just matched nothing.
     */
    public static boolean hasExplicitFilter(SourceConfig config) {
        boolean narrowedInclude = config.includeGlobsOrDefault().stream()
                .map(glob -> glob == null ? "" : glob.strip())
                .filter(glob -> !glob.isEmpty())
                .anyMatch(glob -> !"*".equals(glob));
        boolean hasExclude = config.excludeGlobsOrDefault().stream()
                .map(glob -> glob == null ? "" : glob.strip())
                .anyMatch(glob -> !glob.isEmpty());
        return narrowedInclude || hasExclude;
    }

    private static String lastSegment(String path) {
        int slash = path.lastIndexOf('/');
        return slash < 0 ? path : path.substring(slash + 1);
    }
}
