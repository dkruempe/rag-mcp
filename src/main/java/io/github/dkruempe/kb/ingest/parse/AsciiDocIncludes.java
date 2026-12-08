package io.github.dkruempe.kb.ingest.parse;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Resolves local AsciiDoc {@code include::} directives for file-based sources
 * (directory and git checkouts).
 *
 * <p>Only local files inside the configured source root are read. Remote
 * includes, URI schemes and attribute-based targets are dropped exactly like
 * before. Supported forms:</p>
 *
 * <ul>
 *   <li>{@code include::relative/path.adoc[]} and {@code ../path.adoc};</li>
 *   <li>{@code include::/repo-relative/path.adoc[]};</li>
 *   <li>Antora resource IDs {@code include::partial$x.adoc[]},
 *       {@code include::example$x.adoc[]} and {@code include::page$x.adoc[]},
 *       resolved inside the current {@code modules/<module>/} tree.</li>
 * </ul>
 *
 * <p>Cycles are cut by real path, nesting is limited to
 * {@value #MAX_DEPTH} levels and the expanded text to {@value #MAX_BYTES}
 * bytes, so a hostile tree cannot blow up ingestion. Line numbers in citations
 * refer to the expanded text, not the original file; the source viewer still
 * shows the main document only.</p>
 */
final class AsciiDocIncludes {

    static final int MAX_DEPTH = 8;
    static final int MAX_BYTES = 8 * 1024 * 1024;

    private static final Pattern INCLUDE_LINE = Pattern.compile(
            "^\\s*include::([^\\[\\s]+)\\[[^\\]]*]\\s*$");

    private AsciiDocIncludes() {
    }

    /** Expands includes, or returns the input unchanged when no paths are known. */
    static String expand(String content, Path sourcePath, Path assetRoot) {
        if (content == null || sourcePath == null || assetRoot == null) {
            return content;
        }
        Budget budget = new Budget();
        return expand(content, sourcePath, assetRoot.normalize(), new LinkedHashSet<>(),
                0, budget);
    }

    private static String expand(String content, Path currentFile, Path root,
            Set<Path> visiting, int depth, Budget budget) {
        Path realCurrent = realPath(currentFile);
        if (realCurrent == null || !visiting.add(realCurrent) || depth > MAX_DEPTH) {
            return "";
        }
        try {
            List<String> lines = new ArrayList<>(content.lines().toList());
            StringBuilder out = new StringBuilder(content.length());
            for (String line : lines) {
                Matcher matcher = INCLUDE_LINE.matcher(line);
                if (!matcher.matches()) {
                    out.append(line).append('\n');
                    continue;
                }
                Optional<Path> resolved = resolve(matcher.group(1), currentFile, root);
                if (resolved.isEmpty()) {
                    // Missing, remote or attribute-based include: drop the line.
                    continue;
                }
                String child;
                try {
                    child = read(resolved.get(), root, budget);
                } catch (IOException e) {
                    continue;
                }
                if (child == null) {
                    continue;
                }
                out.append(expand(child, resolved.get(), root, visiting, depth + 1, budget));
            }
            return out.toString();
        } finally {
            visiting.remove(realCurrent);
        }
    }

    private static String read(Path file, Path root, Budget budget) throws IOException {
        Path real = realPath(file);
        Path realRoot = realPath(root);
        if (real == null || realRoot == null || !real.startsWith(realRoot)) {
            return null;
        }
        long size = Files.size(real);
        if (size <= 0 || budget.remaining < size) {
            return null;
        }
        budget.remaining -= size;
        return Files.readString(real, StandardCharsets.UTF_8);
    }

    private static Path realPath(Path path) {
        try {
            return path.toRealPath();
        } catch (IOException e) {
            return null;
        }
    }

    static Optional<Path> resolve(String target, Path currentFile, Path root) {
        if (target == null || target.isBlank()) {
            return Optional.empty();
        }
        String value = target.strip();
        if (containsScheme(value) || value.startsWith("//") || value.contains("{")
                || value.contains("}")) {
            return Optional.empty();
        }
        if (value.startsWith("partial$")) {
            return antora(currentFile, root, "partials", value.substring("partial$".length()));
        }
        if (value.startsWith("example$")) {
            return antora(currentFile, root, "examples", value.substring("example$".length()));
        }
        if (value.startsWith("page$")) {
            return antora(currentFile, root, "pages", value.substring("page$".length()));
        }
        if (value.contains("$")) {
            // Unknown Antora family (attachment$, image$, ...): not resolvable here.
            return Optional.empty();
        }
        Path candidate;
        if (value.startsWith("/")) {
            candidate = root.resolve(value.substring(1));
        } else {
            Path parent = currentFile.getParent();
            if (parent == null) {
                return Optional.empty();
            }
            candidate = parent.resolve(value);
        }
        candidate = candidate.normalize();
        return within(root, candidate) && Files.isRegularFile(candidate)
                ? Optional.of(candidate) : Optional.empty();
    }

    private static Optional<Path> antora(Path currentFile, Path root, String family,
            String name) {
        if (name.isBlank()) {
            return Optional.empty();
        }
        Path moduleDir = antoraModuleDir(currentFile, root);
        if (moduleDir == null) {
            return Optional.empty();
        }
        Path candidate = moduleDir.resolve(family).resolve(name).normalize();
        return within(root, candidate) && Files.isRegularFile(candidate)
                ? Optional.of(candidate) : Optional.empty();
    }

    /**
     * Finds the {@code modules/<module>} directory that contains the current
     * page. Returns {@code null} when the file is not inside an Antora module.
     */
    private static Path antoraModuleDir(Path currentFile, Path root) {
        Path normalizedRoot = root.normalize();
        Path current = currentFile.normalize().getParent();
        while (current != null && current.startsWith(normalizedRoot)) {
            Path parent = current.getParent();
            if (parent != null && "modules".equals(fileName(parent))) {
                return current;
            }
            if (current.equals(normalizedRoot)) {
                break;
            }
            current = parent;
        }
        return null;
    }

    private static String fileName(Path path) {
        return path.getFileName() == null ? "" : path.getFileName().toString();
    }

    private static boolean within(Path root, Path candidate) {
        return candidate.normalize().startsWith(root.normalize());
    }

    private static boolean containsScheme(String value) {
        String lower = value.toLowerCase(Locale.ROOT);
        return lower.startsWith("http://") || lower.startsWith("https://")
                || lower.startsWith("file:") || lower.startsWith("ftp://");
    }

    private static final class Budget {
        private long remaining = MAX_BYTES;
    }
}
