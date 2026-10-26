package org.example.kb.ingest.parse;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentCatalog;
import org.apache.pdfbox.pdmodel.PDDocumentNameDictionary;
import org.apache.pdfbox.pdmodel.PDDestinationNameTreeNode;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.interactive.action.PDActionGoTo;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDNamedDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline;
import org.apache.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem;
import org.example.kb.domain.norm.NormBlock;
import org.example.kb.domain.norm.NormSection;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Turns a PDF outline (bookmarks) into hierarchical {@link NormSection}s.
 *
 * <p>The outline is the primary heading source for PDFs. Only when it is
 * missing or unusable the caller falls back to one {@code "Page N"} section per
 * page.</p>
 *
 * <p>Rules that are not obvious from the code:
 * <ul>
 *   <li>Entries without a resolvable {@link PDPageDestination} (URLs, external
 *       targets, broken links) are skipped and only logged on {@code DEBUG}.
 *       Their children are still visited: a broken parent must not hide a
 *       usable child.</li>
 *   <li>Missing outline levels become empty sections ({@code blocks = []}), so
 *       the heading stack in {@code HeadingPaths} keeps the ancestor titles.
 *       Such sections never produce chunks.</li>
 *   <li>A level-1 title that repeats the document title is dropped, which
 *       prevents paths like {@code SQL Reference > SQL Reference > ...}.</li>
 *   <li>Page text is assigned page-wise to the deepest outline entry that is
 *       in effect on that page. When several entries start on the same page
 *       (for example a chapter and its first section) the last/deepest one
 *       owns the page and the ancestors keep their (empty) section.</li>
 *   <li>Pages no outline entry covers (cover, table of contents before the
 *       first bookmark) stay {@code "Page N"} level 1.</li>
 *   <li>{@code pageTo} is the page before the next entry at the same or a
 *       shallower level, never less than {@code pageFrom}.</li>
 * </ul>
 */
final class PdfOutlineParser {

    /** Outline depth is capped at the level range of {@link NormSection}. */
    static final int MAX_LEVEL = 6;

    /** Outline titles are foreign text and capped before they reach the index. */
    static final int MAX_TITLE_LENGTH = 300;

    /** A level-1 title must at least fill this many characters to count as a title repeat. */
    private static final int MIN_REPEAT_LENGTH = 8;

    private static final Logger log = LoggerFactory.getLogger(PdfOutlineParser.class);

    /** Trailing leader dots, optionally followed by a page number. */
    private static final Pattern LEADER_SUFFIX = Pattern.compile(
            "[\\s.\\u00B7\\u2022\\u2026_-]*(?:\\.{2,}|\\u00B7{2,}|\\u2026)\\s*\\d{0,5}\\s*$");

    /** Trailing page number separated by at least two spaces (table-of-contents style). */
    private static final Pattern SPACED_PAGE_SUFFIX = Pattern.compile("\\s{2,}\\d{1,5}\\s*$");

    private static final Pattern NON_ALPHANUMERIC = Pattern.compile("[^\\p{L}\\p{N}]+");

    private PdfOutlineParser() {
    }

    /** One usable outline entry in document order. */
    record OutlineEntry(int level, String title, int page) {
    }

    /**
     * Reads all resolvable outline entries in document order.
     *
     * @return entries with a normalized title and a 1-based page number; empty
     *         if the PDF has no outline or none of its entries resolves
     */
    static List<OutlineEntry> readEntries(PDDocument pdf) {
        if (pdf == null) {
            return List.of();
        }
        PDDocumentOutline outline;
        try {
            outline = pdf.getDocumentCatalog() == null
                    ? null
                    : pdf.getDocumentCatalog().getDocumentOutline();
        } catch (RuntimeException ex) {
            log.debug("Cannot read PDF outline: {}", ex.getMessage());
            return List.of();
        }
        if (outline == null) {
            return List.of();
        }

        List<OutlineEntry> entries = new ArrayList<>();
        collect(pdf, outline.getFirstChild(), 1, entries);
        return List.copyOf(entries);
    }

    private static void collect(PDDocument pdf, PDOutlineItem first, int depth, List<OutlineEntry> out) {
        PDOutlineItem item = first;
        while (item != null) {
            int level = Math.min(MAX_LEVEL, Math.max(1, depth));
            String title = normalizeTitle(item.getTitle());
            int page = resolvePage(pdf, item);

            if (page < 1) {
                log.debug("Skipping PDF outline entry without resolvable page destination: '{}'", title);
            } else if (title.isEmpty()) {
                log.debug("Skipping PDF outline entry without a title on page {}", page);
            } else {
                out.add(new OutlineEntry(level, title, page));
            }

            PDOutlineItem child = item.getFirstChild();
            if (child != null) {
                collect(pdf, child, depth + 1, out);
            }
            item = item.getNextSibling();
        }
    }

    private static int resolvePage(PDDocument pdf, PDOutlineItem item) {
        try {
            PDDestination destination = item.getDestination();
            if (destination == null && item.getAction() instanceof PDActionGoTo goTo) {
                destination = goTo.getDestination();
            }
            if (destination instanceof PDNamedDestination named) {
                destination = resolveNamedDestination(pdf, named.getNamedDestination());
            }
            if (!(destination instanceof PDPageDestination pageDestination)) {
                return -1;
            }
            PDPage page = pageDestination.getPage();
            if (page == null) {
                return -1;
            }
            int index = pdf.getPages().indexOf(page);
            return index < 0 ? -1 : index + 1;
        } catch (IOException | RuntimeException ex) {
            log.debug("Cannot resolve PDF outline destination: {}", ex.getMessage());
            return -1;
        }
    }

    /**
     * Resolves a named destination through the document name tree. Many IBM
     * manuals use GoTo actions with named destinations instead of direct page
     * destinations; without this step every bookmark would be skipped.
     */
    private static PDDestination resolveNamedDestination(PDDocument pdf, String name)
            throws IOException {
        if (name == null || name.isBlank()) {
            return null;
        }
        PDDocumentCatalog catalog = pdf.getDocumentCatalog();
        if (catalog == null) {
            return null;
        }
        PDDocumentNameDictionary names = catalog.getNames();
        if (names == null) {
            return null;
        }
        PDDestinationNameTreeNode destinations = names.getDests();
        if (destinations == null) {
            return null;
        }
        return destinations.getValue(name);
    }

    /**
     * NFKC + whitespace normalization, trailing page numbers/leader dots
     * removed, length capped. Leading numbering is intentionally kept: it is
     * part of the manual's title.
     */
    static String normalizeTitle(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        String value = raw.replace("\r\n", "\n").replace('\r', '\n');
        value = LEADER_SUFFIX.matcher(value).replaceFirst("");
        value = SPACED_PAGE_SUFFIX.matcher(value).replaceFirst("");
        value = TextNormalizer.normalizeProse(value);
        if (value.length() > MAX_TITLE_LENGTH) {
            value = value.substring(0, MAX_TITLE_LENGTH).stripTrailing();
        }
        return value;
    }

    /**
     * @return {@code true} if a level-1 outline title equals the document title
     *         or only repeats a phrase from it (case/format-insensitive)
     */
    static boolean repeatsDocumentTitle(String title, String documentTitle) {
        if (title == null || title.isBlank() || documentTitle == null || documentTitle.isBlank()) {
            return false;
        }
        String heading = squash(title);
        String document = squash(documentTitle);
        if (heading.isEmpty() || document.isEmpty()) {
            return false;
        }
        return heading.equals(document)
                || (heading.length() >= MIN_REPEAT_LENGTH && document.contains(heading));
    }

    private static String squash(String text) {
        String lower = TextNormalizer.normalizeProse(text).toLowerCase(Locale.ROOT);
        return NON_ALPHANUMERIC.matcher(lower).replaceAll("");
    }

    /**
     * Builds outline sections and mixes in {@code "Page N"} sections for pages
     * without an outline entry.
     *
     * @param pageBlocks normalized blocks per page, index 0 = page 1; empty
     *                   lists mark scanned or unusable pages
     */
    static List<NormSection> toSections(
            List<OutlineEntry> entries,
            String documentTitle,
            int pageCount,
            List<List<NormBlock>> pageBlocks) {

        if (entries == null || entries.isEmpty() || pageCount < 1) {
            return List.of();
        }

        List<Draft> drafts = buildDrafts(entries, documentTitle, pageCount);
        if (drafts.isEmpty()) {
            return List.of();
        }

        assignPageRanges(drafts, pageCount);
        int[] ownerByPage = assignOwnership(drafts, pageCount);
        assignPageText(drafts, ownerByPage, pageCount, pageBlocks);

        return assemble(drafts, ownerByPage, pageCount, pageBlocks);
    }

    private static List<Draft> buildDrafts(
            List<OutlineEntry> entries, String documentTitle, int pageCount) {

        List<Draft> drafts = new ArrayList<>();
        int previousLevel = 0;
        for (OutlineEntry entry : entries) {
            if (entry.page() < 1 || entry.page() > pageCount) {
                log.debug("Skipping PDF outline entry on invalid page {}: '{}'",
                        entry.page(), entry.title());
                continue;
            }
            int level = Math.min(MAX_LEVEL, Math.max(1, entry.level()));
            String heading = entry.title() == null ? "" : entry.title();

            if (level == 1 && repeatsDocumentTitle(heading, documentTitle)) {
                // Keep the level as satisfied: children stay at their depth.
                previousLevel = 1;
                continue;
            }

            for (int missing = previousLevel + 1; missing < level; missing++) {
                drafts.add(new Draft(missing, "", entry.page()));
            }
            drafts.add(new Draft(level, heading, entry.page()));
            previousLevel = level;
        }
        return drafts;
    }

    private static void assignPageText(
            List<Draft> drafts,
            int[] ownerByPage,
            int pageCount,
            List<List<NormBlock>> pageBlocks) {

        Map<Integer, List<Integer>> startsByPage = new HashMap<>();
        for (int i = 0; i < drafts.size(); i++) {
            startsByPage.computeIfAbsent(drafts.get(i).pageFrom, ignored -> new ArrayList<>())
                    .add(i);
        }

        int limit = Math.min(pageCount, pageBlocks == null ? 0 : pageBlocks.size());
        for (int page = 1; page <= limit; page++) {
            int owner = ownerByPage[page];
            if (owner == 0) {
                continue;
            }
            List<NormBlock> blocks = pageBlocks.get(page - 1);
            if (blocks == null || blocks.isEmpty()) {
                continue;
            }
            List<Integer> starts = startsByPage.getOrDefault(page, List.of());
            List<HeadingMatch> matches = new ArrayList<>();
            java.util.Set<Integer> usedBlocks = new java.util.HashSet<>();
            for (Integer draftIndex : starts) {
                Draft draft = drafts.get(draftIndex);
                int block = findHeadingBlock(blocks, draft.heading, usedBlocks);
                if (block >= 0) {
                    usedBlocks.add(block);
                    matches.add(new HeadingMatch(draftIndex, block));
                }
            }
            if (matches.isEmpty()) {
                appendBlocks(drafts.get(owner - 1), blocks);
                continue;
            }
            matches.sort(java.util.Comparator.comparingInt(HeadingMatch::block));
            int firstBlock = matches.get(0).block;
            if (firstBlock > 0 && page > 1) {
                int previousOwner = ownerByPage[page - 1];
                if (previousOwner > 0) {
                    appendBlocks(drafts.get(previousOwner - 1), blocks.subList(0, firstBlock));
                }
            }
            for (int i = 0; i < matches.size(); i++) {
                HeadingMatch match = matches.get(i);
                int end = i + 1 < matches.size() ? matches.get(i + 1).block : blocks.size();
                appendBlocks(drafts.get(match.draft()), blocks.subList(match.block, end));
            }
        }
    }

    private record HeadingMatch(int draft, int block) {
    }

    /**
     * A section that starts in the middle of a page owns only the text from its
     * heading onward. The layout parser marks headings explicitly; without the
     * split the previous section's tail (often a code example) pollutes the new
     * section and its chunks.
     */
    private static int findHeadingBlock(List<NormBlock> blocks, String heading,
            java.util.Set<Integer> usedBlocks) {
        if (blocks == null || blocks.isEmpty() || heading == null || heading.isBlank()) {
            return -1;
        }
        String expected = TextNormalizer.normalizeProse(heading).toLowerCase(Locale.ROOT);
        if (expected.isEmpty()) {
            return -1;
        }
        for (int i = 0; i < blocks.size(); i++) {
            if (usedBlocks.contains(i)) {
                continue;
            }
            NormBlock block = blocks.get(i);
            if (!(block instanceof NormBlock.Heading headingBlock)) {
                continue;
            }
            String actual = TextNormalizer.normalizeProse(headingBlock.text()).toLowerCase(Locale.ROOT);
            if (headingMatches(actual, expected)) {
                return i;
            }
        }
        // Some PDFs render a heading in a font that the layout extractor does
        // not classify as HEADING, so the heading and its first paragraph end up
        // in one PROSE block. The outline is still authoritative: split at that
        // block only when it starts with the full outline title. The reverse
        // prefix relation is intentionally not used here: a short prose fragment
        // must not be mistaken for a heading.
        for (int i = 0; i < blocks.size(); i++) {
            if (usedBlocks.contains(i) || !(blocks.get(i) instanceof NormBlock.Prose prose)) {
                continue;
            }
            String actual = TextNormalizer.normalizeProse(prose.text()).toLowerCase(Locale.ROOT);
            if (proseStartsWithHeading(actual, expected)) {
                return i;
            }
        }
        return -1;
    }

    private static boolean headingMatches(String actual, String expected) {
        return actual.equals(expected)
                || actual.startsWith(expected + " ")
                || actual.startsWith(expected + ":")
                || expected.startsWith(actual + " ");
    }

    private static boolean proseStartsWithHeading(String actual, String expected) {
        return actual.equals(expected)
                || actual.startsWith(expected + " ")
                || actual.startsWith(expected + ":");
    }

    private static void appendBlocks(Draft draft, List<NormBlock> blocks) {
        List<NormBlock> merged = new ArrayList<>(draft.blocks.size() + blocks.size());
        merged.addAll(draft.blocks);
        merged.addAll(blocks);
        draft.blocks = List.copyOf(merged);
    }

    /**
     * @return index+1 of the owning draft per page, {@code 0} if no outline
     *         section covers the page
     */
    private static int[] assignOwnership(List<Draft> drafts, int pageCount) {
        int[] ownerByPage = new int[pageCount + 1];
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            int from = Math.max(1, draft.pageFrom);
            int to = Math.min(pageCount, draft.pageTo);
            for (int page = from; page <= to; page++) {
                int current = ownerByPage[page] - 1;
                // Deeper wins; on the same level the later entry wins.
                if (current < 0
                        || draft.level > drafts.get(current).level
                        || (draft.level == drafts.get(current).level && i > current)) {
                    ownerByPage[page] = i + 1;
                }
            }
        }
        return ownerByPage;
    }

    private static List<NormSection> assemble(
            List<Draft> drafts,
            int[] ownerByPage,
            int pageCount,
            List<List<NormBlock>> pageBlocks) {

        List<NormSection> sections = new ArrayList<>();
        boolean[] fallbackAdded = new boolean[pageCount + 1];

        // Cover, imprint or table of contents before the first bookmark.
        int firstOutlinePage = drafts.get(0).pageFrom;
        for (int page = 1; page < firstOutlinePage && page <= pageCount; page++) {
            if (ownerByPage[page] == 0) {
                addPageSection(sections, page, pageBlocks);
            }
            fallbackAdded[page] = true;
        }

        for (Draft draft : drafts) {
            int ordinal = sections.size() + 1;
            sections.add(new NormSection(
                    draft.level,
                    draft.heading,
                    "outline-" + ordinal,
                    draft.pageFrom,
                    draft.pageTo,
                    draft.blocks));
        }

        // Pages the outline does not cover at all (for example a truncated outline).
        for (int page = 1; page <= pageCount; page++) {
            if (ownerByPage[page] == 0 && !fallbackAdded[page]) {
                addPageSection(sections, page, pageBlocks);
            }
        }
        return List.copyOf(sections);
    }

    private static void assignPageRanges(List<Draft> drafts, int pageCount) {
        for (int i = 0; i < drafts.size(); i++) {
            Draft draft = drafts.get(i);
            int pageTo = pageCount;
            // Outline order is not guaranteed to be page order (IBM manuals often
            // put "Contents" before "Notices" even though the pages are reversed).
            // Find the nearest later page at the same or a shallower level.
            for (int j = 0; j < drafts.size(); j++) {
                if (i == j) {
                    continue;
                }
                Draft other = drafts.get(j);
                if (other.pageFrom > draft.pageFrom && other.level <= draft.level) {
                    pageTo = Math.min(pageTo, other.pageFrom - 1);
                }
            }
            draft.pageTo = Math.max(draft.pageFrom, Math.min(pageCount, pageTo));
        }
    }

    private static void addPageSection(
            List<NormSection> sections, int page, List<List<NormBlock>> pageBlocks) {

        if (page < 1 || pageBlocks == null || page > pageBlocks.size()) {
            return;
        }
        List<NormBlock> blocks = pageBlocks.get(page - 1);
        if (blocks == null || blocks.isEmpty()) {
            return;
        }
        sections.add(new NormSection(1, "Page " + page, "page-" + page, page, page, blocks));
    }

    /** Mutable outline section while page text and page ranges are assigned. */
    private static final class Draft {

        private final int level;
        private final String heading;
        private final int pageFrom;
        private int pageTo;
        private List<NormBlock> blocks = List.of();

        private Draft(int level, String heading, int pageFrom) {
            this.level = level;
            this.heading = heading;
            this.pageFrom = pageFrom;
            this.pageTo = pageFrom;
        }
    }
}
