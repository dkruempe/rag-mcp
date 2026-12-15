package io.github.dkruempe.kb.ops;

import java.time.Instant;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.domain.DuplicateContentGroup;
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

    /**
     * Review action for one document. Nothing in the report executes an
     * action; {@code DROP} and {@code DISABLE} are recommendations for a
     * reviewed, backed-up run on a copy.
     */
    public enum Action {
        KEEP, DROP, DISABLE, INVESTIGATE
    }

    public record DocumentAction(long id, Action action, String reason) {
    }

    /**
     * @param removableChunks chunks that a reviewed {@code DROP} of this group
     *                        would remove from the next index rebuild
     */
    public record GroupPlan(String normalizedTitle, Action action, String reason,
            List<DocumentAction> documents, long removableChunks) {

        public GroupPlan {
            documents = documents == null ? List.of() : List.copyOf(documents);
        }
    }

    /** Dry-run impact of the recommended actions. */
    public record ActionSummary(int keep, int drop, int disable, int investigate,
            int removableDocuments, long removableChunks) {
    }

    /**
     * Review plan for documents whose raw content hash is identical. Different
     * products keep all copies (the same bytes may be deliberately published
     * under two products); within one product the extra copies are drops.
     */
    public record ContentPlan(String contentHash, Action action, String reason,
            List<DuplicateDocument> documents, List<DocumentAction> actions,
            long removableChunks) {

        public ContentPlan {
            documents = documents == null ? List.of() : List.copyOf(documents);
            actions = actions == null ? List.of() : List.copyOf(actions);
        }
    }

    public static List<ContentPlan> planContent(List<DuplicateContentGroup> groups) {
        List<ContentPlan> plans = new java.util.ArrayList<>(groups.size());
        for (DuplicateContentGroup group : groups) {
            List<DuplicateDocument> documents = group.documents();
            java.util.Set<String> products = new java.util.LinkedHashSet<>();
            for (DuplicateDocument document : documents) {
                if (document.product() != null && !document.product().isBlank()) {
                    products.add(document.product());
                }
            }
            List<DocumentAction> actions = new java.util.ArrayList<>(documents.size());
            long removableChunks = 0;
            if (products.size() > 1) {
                documents.forEach(document -> actions.add(new DocumentAction(document.id(),
                        Action.INVESTIGATE, "identical content, different product metadata")));
                plans.add(new ContentPlan(group.contentHash(), Action.INVESTIGATE,
                        "identical raw content under different products", documents, actions, 0));
                continue;
            }
            DuplicateDocument keep = documents.get(0);
            for (DuplicateDocument document : documents) {
                if (document.chunkCount() > keep.chunkCount()
                        || (document.chunkCount() == keep.chunkCount()
                                && document.id() < keep.id())) {
                    keep = document;
                }
            }
            for (DuplicateDocument document : documents) {
                if (document.id() == keep.id()) {
                    actions.add(new DocumentAction(document.id(), Action.KEEP,
                            "retained copy"));
                } else {
                    removableChunks += document.chunkCount();
                    actions.add(new DocumentAction(document.id(), Action.DROP,
                            "identical raw content to document " + keep.id()));
                }
            }
            plans.add(new ContentPlan(group.contentHash(), Action.DROP,
                    "identical raw content hash", documents, actions, removableChunks));
        }
        return plans;
    }

    public static ActionSummary summarizeContentActions(List<ContentPlan> plans) {
        int keep = 0;
        int drop = 0;
        int investigate = 0;
        long removableChunks = 0;
        for (ContentPlan plan : plans) {
            for (DocumentAction action : plan.actions()) {
                switch (action.action()) {
                    case KEEP -> keep++;
                    case DROP -> drop++;
                    case INVESTIGATE -> investigate++;
                    default -> {
                        // Content groups never disable; a zero-chunk copy is
                        // caught by the title plan's empty-document rule.
                    }
                }
            }
            removableChunks += plan.removableChunks();
        }
        return new ActionSummary(keep, drop, 0, investigate, drop, removableChunks);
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

    /**
     * Deterministic review plan. Rules, in order:
     * <ol>
     *   <li>a document without chunks is {@code DISABLE} (nothing to serve);</li>
     *   <li>different products → {@code KEEP} all (not duplicates);</li>
     *   <li>different versions → {@code KEEP} all (versioned documentation);</li>
     *   <li>equal non-null content hashes → keep one, {@code DROP} the rest;</li>
     *   <li>anything else → {@code INVESTIGATE} (same title, different content).</li>
     * </ol>
     * A missing product/version is not treated as a difference, so a metadata gap
     * can never hide a real duplicate. An equal first-chunk hash alone is never
     * enough for a drop: shared boilerplate ("About this information") and
     * navigation headers repeat across distinct pages.
     */
    public static List<GroupPlan> plan(List<DuplicateTitleGroup> groups) {
        List<GroupPlan> plans = new java.util.ArrayList<>(groups.size());
        for (DuplicateTitleGroup group : groups) {
            List<DuplicateDocument> documents = group.documents();
            List<DocumentAction> actions = new java.util.ArrayList<>(documents.size());
            java.util.Set<String> products = new java.util.LinkedHashSet<>();
            java.util.Set<String> versions = new java.util.LinkedHashSet<>();
            java.util.Set<String> contentHashes = new java.util.LinkedHashSet<>();
            boolean hasEmpty = false;
            boolean allContentHashes = true;
            boolean allFirstChunksEqual = true;
            String firstHash = null;
            for (DuplicateDocument document : documents) {
                if (document.product() != null && !document.product().isBlank()) {
                    products.add(document.product());
                }
                if (document.productVersion() != null && !document.productVersion().isBlank()) {
                    versions.add(document.productVersion());
                }
                if (document.chunkCount() == 0) {
                    hasEmpty = true;
                    actions.add(new DocumentAction(document.id(), Action.DISABLE,
                            "no chunks"));
                }
                if (document.contentHash() == null || document.contentHash().isBlank()) {
                    allContentHashes = false;
                } else {
                    contentHashes.add(document.contentHash());
                }
                if (document.firstChunkHash() == null) {
                    allFirstChunksEqual = false;
                } else if (firstHash == null) {
                    firstHash = document.firstChunkHash();
                } else if (!firstHash.equals(document.firstChunkHash())) {
                    allFirstChunksEqual = false;
                }
            }
            Action groupAction;
            String reason;
            long removableChunks = 0;
            if (hasEmpty) {
                groupAction = Action.DISABLE;
                reason = "at least one document has no chunks";
                for (DuplicateDocument document : documents) {
                    if (document.chunkCount() > 0) {
                        actions.add(new DocumentAction(document.id(), Action.KEEP,
                                "has content; the empty copy is the defect"));
                    }
                }
            } else if (products.size() > 1) {
                groupAction = Action.KEEP;
                reason = "same title, different products: not duplicates";
                documents.forEach(document -> actions.add(
                        new DocumentAction(document.id(), Action.KEEP, "different product")));
            } else if (versions.size() > 1) {
                groupAction = Action.KEEP;
                reason = "same title, different versions: versioned documentation";
                documents.forEach(document -> actions.add(
                        new DocumentAction(document.id(), Action.KEEP, "different version")));
            } else if (allContentHashes && contentHashes.size() == 1 && documents.size() > 1) {
                groupAction = Action.DROP;
                reason = "identical full content hash: keep one copy";
                DuplicateDocument keep = documents.get(0);
                for (DuplicateDocument document : documents) {
                    if (document.chunkCount() > keep.chunkCount()
                            || (document.chunkCount() == keep.chunkCount()
                                    && document.id() < keep.id())) {
                        keep = document;
                    }
                }
                for (DuplicateDocument document : documents) {
                    if (document.id() == keep.id()) {
                        actions.add(new DocumentAction(document.id(), Action.KEEP,
                                "retained copy"));
                    } else {
                        removableChunks += document.chunkCount();
                        actions.add(new DocumentAction(document.id(), Action.DROP,
                                "identical first chunk to document " + keep.id()));
                    }
                }
            } else {
                groupAction = Action.INVESTIGATE;
                reason = allFirstChunksEqual && firstHash != null
                        ? "identical first chunk only (possible shared boilerplate); "
                                + "compare the full content before removing"
                        : "same title, different or missing content hash";
                documents.forEach(document -> actions.add(new DocumentAction(document.id(),
                        Action.INVESTIGATE, "verify before removing")));
            }
            if (groupAction == Action.DROP && removableChunks == 0) {
                groupAction = Action.INVESTIGATE;
            }
            plans.add(new GroupPlan(group.normalizedTitle(), groupAction, reason,
                    actions, removableChunks));
        }
        return plans;
    }

    public static ActionSummary summarizeActions(List<GroupPlan> plans) {
        int keep = 0;
        int drop = 0;
        int disable = 0;
        int investigate = 0;
        long removableChunks = 0;
        for (GroupPlan plan : plans) {
            for (DocumentAction action : plan.documents()) {
                switch (action.action()) {
                    case KEEP -> keep++;
                    case DROP -> drop++;
                    case DISABLE -> disable++;
                    case INVESTIGATE -> investigate++;
                }
            }
            removableChunks += plan.removableChunks();
        }
        return new ActionSummary(keep, drop, disable, investigate, drop + disable,
                removableChunks);
    }

    /** Report without the exact-content section (callers that predate it). */
    public static String render(List<DuplicateTitleGroup> groups, Instant generatedAt, String home) {
        return render(groups, List.of(), generatedAt, home);
    }

    public static String render(List<DuplicateTitleGroup> groups,
            List<DuplicateContentGroup> contentGroups, Instant generatedAt, String home) {
        Summary summary = summarize(groups);
        List<GroupPlan> plans = plan(groups);
        ActionSummary actions = summarizeActions(plans);
        List<ContentPlan> contentPlans = planContent(contentGroups);
        ActionSummary contentActions = summarizeContentActions(contentPlans);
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

        out.append("\n## Review plan (dry run)\n\n");
        out.append("- keep: ").append(actions.keep()).append('\n');
        out.append("- drop: ").append(actions.drop()).append('\n');
        out.append("- disable: ").append(actions.disable()).append('\n');
        out.append("- investigate: ").append(actions.investigate()).append('\n');
        out.append("- Estimated impact if every DROP/DISABLE is applied: -")
                .append(actions.removableDocuments()).append(" documents, -")
                .append(actions.removableChunks()).append(" chunks before the next "
                        + "`rebuild-index`.\n");
        out.append("\nApply only on an isolated copy: back up, disable the documents, "
                + "rebuild the index, and compare retrieval metrics before and after. "
                + "This report never changes data.\n");

        out.append("\n## Exact content duplicates (all titles)\n\n");
        out.append("- content-hash groups: ").append(contentPlans.size()).append('\n');
        out.append("- drop: ").append(contentActions.drop()).append('\n');
        out.append("- investigate: ").append(contentActions.investigate()).append('\n');
        out.append("- Estimated impact: -").append(contentActions.removableDocuments())
                .append(" documents, -").append(contentActions.removableChunks())
                .append(" chunks before the next `rebuild-index`.\n");
        if (contentPlans.isEmpty()) {
            out.append("\nNo identical raw-content documents among ACTIVE documents.\n");
        }
        for (ContentPlan plan : contentPlans) {
            String shortHash = plan.contentHash().substring(0,
                    Math.min(12, plan.contentHash().length()));
            out.append("\n### ").append(shortHash).append("… (")
                    .append(plan.action()).append(")\n\n");
            out.append("Review action: **").append(plan.action()).append("** — ")
                    .append(cell(plan.reason())).append('\n');
            if (plan.removableChunks() > 0) {
                out.append("\nEstimated removal: ").append(plan.removableChunks())
                        .append(" chunks.\n");
            }
            out.append("\n| id | title | source | product | version | chunks | action |\n");
            out.append("|---|---|---|---|---|---|---|\n");
            Map<Long, DocumentAction> byId = new java.util.LinkedHashMap<>();
            plan.actions().forEach(action -> byId.put(action.id(), action));
            for (DuplicateDocument document : plan.documents()) {
                DocumentAction action = byId.get(document.id());
                out.append("| ").append(document.id())
                        .append(" | ").append(cell(document.title()))
                        .append(" | ").append(cell(document.source()))
                        .append(" | ").append(cell(document.product()))
                        .append(" | ").append(cell(document.productVersion()))
                        .append(" | ").append(document.chunkCount())
                        .append(" | ").append(action == null ? "?" : action.action())
                        .append(" |\n");
            }
        }

        if (groups.isEmpty()) {
            out.append("\nNo duplicate titles among ACTIVE documents.\n");
            return out.toString();
        }

        int index = 1;
        for (int groupIndex = 0; groupIndex < groups.size(); groupIndex++) {
            DuplicateTitleGroup group = groups.get(groupIndex);
            GroupPlan plan = plans.get(groupIndex);
            Map<Long, DocumentAction> byId = new java.util.LinkedHashMap<>();
            plan.documents().forEach(action -> byId.put(action.id(), action));
            out.append("\n## ").append(index++).append(". ").append(cell(group.normalizedTitle()))
                    .append(" (").append(group.documents().size()).append(" documents)\n\n");
            out.append("Group verdict: ").append(verdict(group.documents())).append('\n');
            out.append("Review action: **").append(plan.action()).append("** — ")
                    .append(cell(plan.reason())).append('\n');
            if (plan.removableChunks() > 0) {
                out.append("Estimated removal: ").append(plan.removableChunks())
                        .append(" chunks.\n");
            }
            out.append('\n');
            out.append("| id | title | source | product | version | uri | chunks | "
                    + "first chunk hash | action |\n");
            out.append("|---|---|---|---|---|---|---|---|---|\n");
            for (DuplicateDocument document : group.documents()) {
                DocumentAction action = byId.get(document.id());
                out.append("| ").append(document.id())
                        .append(" | ").append(cell(document.title()))
                        .append(" | ").append(cell(document.source()))
                        .append(" | ").append(cell(document.product()))
                        .append(" | ").append(cell(document.productVersion()))
                        .append(" | ").append(cell(document.uri()))
                        .append(" | ").append(document.chunkCount())
                        .append(" | ").append(cell(document.firstChunkHash()))
                        .append(" | ").append(action == null ? "?" : action.action())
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
