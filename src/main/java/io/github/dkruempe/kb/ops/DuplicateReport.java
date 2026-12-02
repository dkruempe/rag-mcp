package io.github.dkruempe.kb.ops;

import java.time.Instant;
import java.util.List;

import io.github.dkruempe.kb.domain.DuplicateDocument;
import io.github.dkruempe.kb.domain.DuplicateTitleGroup;

/**
 * Renders the read-only duplicate-title report used by
 * {@code --kb.mode=duplicate-report}.
 *
 * <p>Pairs are compared on the first chunk's content hash. A pair counts as
 * identical only when both hashes exist and are equal; a missing hash (no
 * chunks) counts as different so an empty document is never silently treated as
 * a copy. The report is evidence for the P2 dedup rule, not an action: the mode
 * that writes it never modifies a document.</p>
 */
public final class DuplicateReport {

    /** Totals printed on stdout and in the report header. */
    public record Summary(int groups, int documents, int identicalPairs, int differentPairs) {
    }

    private DuplicateReport() {
    }

    public static Summary summarize(List<DuplicateTitleGroup> groups) {
        int documents = 0;
        int identicalPairs = 0;
        int differentPairs = 0;
        for (DuplicateTitleGroup group : groups) {
            List<DuplicateDocument> rows = group.documents();
            documents += rows.size();
            for (int i = 0; i < rows.size(); i++) {
                for (int j = i + 1; j < rows.size(); j++) {
                    if (identical(rows.get(i), rows.get(j))) {
                        identicalPairs++;
                    } else {
                        differentPairs++;
                    }
                }
            }
        }
        return new Summary(groups.size(), documents, identicalPairs, differentPairs);
    }

    public static String render(List<DuplicateTitleGroup> groups, Instant generatedAt, String home) {
        Summary summary = summarize(groups);
        StringBuilder out = new StringBuilder();
        out.append("# Duplicate report\n\n");
        out.append("- Generated: ").append(generatedAt).append('\n');
        out.append("- Home: `").append(cell(home)).append("`\n");
        out.append("- Scope: ACTIVE documents grouped by `LOWER(TRIM(title))`\n");
        out.append("- Duplicate groups: ").append(summary.groups()).append('\n');
        out.append("- Documents in groups: ").append(summary.documents()).append('\n');
        out.append("- Identical-first-chunk pairs: ").append(summary.identicalPairs())
                .append(" (first-chunk hash equal; not a whole-document claim)\n");
        out.append("- Different-content pairs: ").append(summary.differentPairs())
                .append(" (first-chunk hash differs or is missing)\n");
        out.append("\nRule: identical first-chunk hash -> likely the same text, verify before "
                + "removing; "
                + "different content -> keep the version-pinned one and drop the `main` one "
                + "after review. Nothing is deleted or modified by this report.\n");

        if (groups.isEmpty()) {
            out.append("\nNo duplicate titles among ACTIVE documents.\n");
            return out.toString();
        }

        int index = 1;
        for (DuplicateTitleGroup group : groups) {
            out.append("\n## ").append(index++).append(". ").append(cell(group.normalizedTitle()))
                    .append(" (").append(group.documents().size()).append(" documents)\n\n");
            out.append("Group verdict: ").append(verdict(group.documents())).append("\n\n");
            out.append("| id | title | source | version | uri | chunks | first chunk hash |\n");
            out.append("|---|---|---|---|---|---|---|\n");
            for (DuplicateDocument document : group.documents()) {
                out.append("| ").append(document.id())
                        .append(" | ").append(cell(document.title()))
                        .append(" | ").append(cell(document.source()))
                        .append(" | ").append(cell(document.productVersion()))
                        .append(" | ").append(cell(document.uri()))
                        .append(" | ").append(document.chunkCount())
                        .append(" | ").append(cell(document.firstChunkHash()))
                        .append(" |\n");
            }
        }
        return out.toString();
    }

    private static boolean identical(DuplicateDocument left, DuplicateDocument right) {
        return left.firstChunkHash() != null
                && left.firstChunkHash().equals(right.firstChunkHash());
    }

    private static String verdict(List<DuplicateDocument> documents) {
        int identical = 0;
        int different = 0;
        for (int i = 0; i < documents.size(); i++) {
            for (int j = i + 1; j < documents.size(); j++) {
                if (identical(documents.get(i), documents.get(j))) {
                    identical++;
                } else {
                    different++;
                }
            }
        }
        if (different == 0) {
            return "first chunk identical (not a whole-document claim)";
        }
        if (identical == 0) {
            return "different content (first-chunk hash differs or is missing)";
        }
        return "mixed content (" + identical + " identical, " + different + " different pairs)";
    }

    /** Keeps a Markdown table cell on one line and unescaped. */
    private static String cell(String value) {
        if (value == null || value.isBlank()) {
            return "n/a";
        }
        return value.replace("|", "\\|").replace("\r", " ").replace("\n", " ");
    }
}
