package io.github.dkruempe.kb.ingest.chunk;

import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;

/**
 * Computes one human-readable heading path per section.
 *
 * <p>Sections are hierarchical only by their {@code level}. A heading stack is
 * maintained while walking the document in order: every shallower-or-equal
 * level is popped before the current section is pushed. A blank heading still
 * pushes its level (so children keep their depth) but contributes no segment.
 */
public final class HeadingPaths {

    /** Hard cap on a heading path; protects index fields and logs. */
    static final int MAX_PATH_LENGTH = 2000;

    private static final String SEPARATOR = " > ";

    private HeadingPaths() {
    }

    /**
     * @return exactly one path per entry of {@code doc.sections()}, in the same
     *         order; empty if the document or its section list is missing
     */
    public static List<String> compute(NormDoc doc) {
        if (doc == null || doc.sections() == null || doc.sections().isEmpty()) {
            return List.of();
        }

        String title = doc.title() == null || doc.title().isBlank()
                ? "Untitled"
                : doc.title().strip();

        List<String> paths = new ArrayList<>(doc.sections().size());
        // Invariant: strictly increasing levels from bottom (index 0) to top.
        List<NormSection> stack = new ArrayList<>();
        String lastPath = title;

        for (NormSection section : doc.sections()) {
            if (section == null) {
                // Keep the result aligned with the section list.
                paths.add(lastPath);
                continue;
            }

            while (!stack.isEmpty() && stack.get(stack.size() - 1).level() >= section.level()) {
                stack.remove(stack.size() - 1);
            }
            stack.add(section);

            List<String> parts = new ArrayList<>(stack.size() + 1);
            parts.add(title);
            for (NormSection ancestor : stack) {
                String heading = ancestor.heading();
                if (heading == null || heading.isBlank()) {
                    continue;
                }
                String stripped = heading.strip();
                // A level-1 heading that repeats the document title is the page
                // title, not a separate breadcrumb segment.
                if (ancestor.level() == 1 && stripped.equalsIgnoreCase(title)) {
                    continue;
                }
                if (!parts.isEmpty() && parts.get(parts.size() - 1).equalsIgnoreCase(stripped)) {
                    continue;
                }
                parts.add(stripped);
            }

            lastPath = cap(String.join(SEPARATOR, parts));
            paths.add(lastPath);
        }

        return List.copyOf(paths);
    }

    /**
     * Truncates long paths and removes a dangling separator produced by the cut.
     */
    private static String cap(String path) {
        if (path.length() <= MAX_PATH_LENGTH) {
            return path;
        }
        String truncated = path.substring(0, MAX_PATH_LENGTH).stripTrailing();
        while (truncated.endsWith(SEPARATOR.stripTrailing())
                && truncated.length() > SEPARATOR.stripTrailing().length()) {
            truncated = truncated.substring(0, truncated.length() - 1).stripTrailing();
        }
        return truncated;
    }
}
