package io.github.dkruempe.kb.ingest.parse;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Merges {@link PdfBlockKind#TABLE} blocks that a page break split into
 * separate blocks.
 *
 * <p>The layout extractor classifies one page at a time, so a table that
 * continues on the next page arrives as two blocks. A repeated header row or a
 * {@code "Table 5 ... (continued)"} caption usually sits between them. Without
 * merging, the chunker emits one TABLE chunk per page and the reader shows two
 * unrelated tables.</p>
 *
 * <p>The merge is deliberately conservative:</p>
 * <ul>
 *   <li>Only table blocks on the immediately following page, or on the same
 *       page with a recognised gap or caption between them, are considered. A
 *       blank or plain-text page ends the table.</li>
 *   <li>All leading repeated header rows up to
 *       {@value #MAX_HEADER_ROWS} are removed from the continuation.</li>
 *   <li>A repeated caption for the same table is dropped. A caption for a
 *       different table stops the merge.</li>
 *   <li>Only page furniture (page numbers, running footers) and short wrapped
 *       cell fragments may stand between the fragments. Headings, note-like
 *       text and anything longer than a wrapped cell stop the merge, so a
 *       table is never joined across a real paragraph.</li>
 * </ul>
 *
 * <p>Stateless and package-private: {@link PdfLayoutExtractor#classify} runs it
 * as the final pass over a page range.</p>
 */
final class PdfTableMerger {

    /** Leading rows that can be remembered as a repeated header. */
    private static final int MAX_HEADER_ROWS = 8;

    /**
     * A wrapped cell fragment is never a whole paragraph. Normalized prose has
     * already lost its line breaks, so the caps also keep a short unrecognised
     * table fragment from being glued into the last cell.
     */
    private static final int MAX_FRAGMENT_LENGTH = 40;

    private static final int MAX_FRAGMENT_WORDS = 6;

    private static final Pattern TABLE_CAPTION = Pattern.compile(
            "(?i)^table\\s+([0-9]+(?:[.\\-][0-9]+)*[a-z]?)\\s*[.:]?\\s*(.*)$");

    private static final Pattern CONTINUED = Pattern.compile("(?i)\\(?\\bcontinued\\b\\)?");

    /** A figure or listing caption between table fragments ends the table. */
    private static final Pattern OTHER_CAPTION = Pattern.compile(
            "(?i)^(?:figure|fig\\.|listing|example)\\s+\\d+.*");

    private static final Pattern CELL_SEPARATOR = Pattern.compile("\\s{2,}");

    /** "18 IBM Db2 V11.5: Configuration Parameters" (running footer). */
    private static final Pattern LEADING_PAGE_NUMBER = Pattern.compile("^\\d{1,5}\\s+\\p{L}.*");

    /** "Chapter 1. Configuration parameters 7". */
    private static final Pattern CHAPTER_FOOTER = Pattern.compile(
            "(?i)^(?:chapter|section|appendix|part)\\s+\\d+\\b.*\\d{1,5}$");

    /** A note or warning is content, not a table gap. */
    private static final Pattern NOTE_START = Pattern.compile(
            "(?i)^(?:note|important|tip|attention|remember|warning|exception|example)\\b.*");

    private static final Pattern BARE_PAGE_NUMBER = Pattern.compile("^\\d{1,5}$");

    private PdfTableMerger() {
    }

    /**
     * @param blocks classified blocks in document order
     * @return the same blocks with multi-page table fragments merged
     */
    static List<PdfBlock> merge(List<PdfBlock> blocks) {
        if (blocks == null || blocks.size() < 2) {
            return blocks == null ? List.of() : List.copyOf(blocks);
        }

        List<PdfBlock> merged = new ArrayList<>(blocks.size());
        int index = 0;
        while (index < blocks.size()) {
            PdfBlock block = blocks.get(index);
            if (block.kind() != PdfBlockKind.TABLE) {
                merged.add(block);
                index++;
                continue;
            }

            TableBuilder table = new TableBuilder(block, precedingCaption(merged));
            int scan = index + 1;
            int resume = index + 1;
            List<Gap> gaps = new ArrayList<>();
            while (scan < blocks.size()) {
                PdfBlock next = blocks.get(scan);
                if (next.kind() == PdfBlockKind.TABLE) {
                    if (!table.canContinue(next, !gaps.isEmpty())) {
                        break;
                    }
                    table.append(next, gaps);
                    gaps.clear();
                    resume = scan + 1;
                    scan++;
                    continue;
                }
                if (next.kind() == PdfBlockKind.CAPTION) {
                    Caption caption = tableCaption(next.text());
                    if (caption == null || !table.acceptsCaption(caption)) {
                        break;
                    }
                    gaps.add(new Gap(next, GapAction.DROP));
                    scan++;
                    continue;
                }
                Gap gap = table.gap(next);
                if (gap == null) {
                    break;
                }
                gaps.add(gap);
                scan++;
            }

            merged.add(table.build());
            // Gaps are only skipped when they really sat between two merged
            // fragments. Otherwise they belong to the surrounding document.
            index = table.merged() ? resume : index + 1;
        }
        return List.copyOf(merged);
    }

    /**
     * A table can only inherit a caption when that caption is the immediately
     * preceding block. Anything else would be guessing.
     */
    private static Caption precedingCaption(List<PdfBlock> blocks) {
        if (blocks.isEmpty()) {
            return null;
        }
        PdfBlock previous = blocks.get(blocks.size() - 1);
        return previous.kind() == PdfBlockKind.CAPTION ? tableCaption(previous.text()) : null;
    }

    private static Caption tableCaption(String text) {
        String value = TextNormalizer.normalizeProse(text);
        Matcher matcher = TABLE_CAPTION.matcher(value);
        if (!matcher.matches()) {
            return null;
        }
        String title = matcher.group(2);
        boolean continued = CONTINUED.matcher(title).find();
        return new Caption("table " + matcher.group(1), continued);
    }

    private record Caption(String label, boolean continued) {
    }

    private enum GapAction {
        DROP,
        APPEND
    }

    private record Gap(PdfBlock block, GapAction action) {
    }

    /** Accumulates table rows and the metadata needed by the merge rules. */
    private static final class TableBuilder {

        private final PdfBlock original;
        private final List<String> rows;
        private final List<String> firstFragmentRows;
        private final Set<String> headerKeys = new HashSet<>();
        private final int pageFrom;
        private int pageTo;
        private String label;
        private boolean merged;
        private boolean captionAllowsContinuation;

        private TableBuilder(PdfBlock block, Caption caption) {
            this.original = block;
            this.rows = rows(block.text());
            this.firstFragmentRows = List.copyOf(this.rows);
            this.pageFrom = block.pageFrom();
            this.pageTo = block.pageTo();
            if (caption != null) {
                this.label = caption.label();
            }
            rememberHeaders(rows);
        }

        private boolean merged() {
            return merged;
        }

        private boolean canContinue(PdfBlock next, boolean hasGap) {
            // A table may continue on the same page (a wrapped block split by a
            // note or a stray footer) or on the immediately following page.
            if (next.pageFrom() < pageFrom || next.pageFrom() > pageTo + 1) {
                return false;
            }
            List<String> nextRows = rows(next.text());
            if (nextRows.isEmpty()) {
                return false;
            }
            if (next.pageFrom() <= pageTo) {
                // On the same page a repeated header alone proves nothing: two
                // independent tables can share the same columns. A recognised
                // gap or an accepted caption is required, and the column shape
                // must still fit the current table.
                if (!hasGap && !captionAllowsContinuation) {
                    return false;
                }
                int currentColumns = dominantColumns(rows);
                int nextColumns = cellCount(nextRows.get(0));
                if (currentColumns >= 2 && nextColumns >= 2) {
                    return currentColumns == nextColumns
                            || (captionAllowsContinuation
                                    && Math.abs(currentColumns - nextColumns) <= 1);
                }
                return false;
            }
            int currentColumns = dominantColumns(rows);
            int nextColumns = cellCount(nextRows.get(0));
            if (repeatedHeaderPrefix(nextRows) > 0
                    && currentColumns >= 2 && nextColumns >= 2
                    && currentColumns == nextColumns) {
                return true;
            }
            if (currentColumns < 2 || nextColumns < 2) {
                return false;
            }
            if (currentColumns == nextColumns) {
                return true;
            }
            // A matching caption is a stronger signal than a slightly
            // different cell count caused by a wrapped or missing cell.
            return captionAllowsContinuation && Math.abs(currentColumns - nextColumns) <= 1;
        }

        private boolean acceptsCaption(Caption caption) {
            if (caption == null) {
                return false;
            }
            if (label == null) {
                if (!caption.continued()) {
                    return false;
                }
                label = caption.label();
                captionAllowsContinuation = true;
                return true;
            }
            if (!label.equals(caption.label())) {
                return false;
            }
            captionAllowsContinuation = true;
            return true;
        }

        /**
         * @return a gap that may be skipped, or {@code null} when the block is
         *         real content and must stop the merge
         */
        private Gap gap(PdfBlock block) {
            if (block.kind() != PdfBlockKind.PROSE) {
                return null;
            }
            String text = TextNormalizer.normalizeProse(block.text());
            if (text.isEmpty()) {
                return new Gap(block, GapAction.DROP);
            }
            if (BARE_PAGE_NUMBER.matcher(text).matches()) {
                return new Gap(block, endsWithPageWord() ? GapAction.APPEND : GapAction.DROP);
            }
            Caption caption = tableCaption(text);
            if (caption != null) {
                return acceptsCaption(caption) ? new Gap(block, GapAction.DROP) : null;
            }
            if (OTHER_CAPTION.matcher(text).matches()) {
                return null;
            }
            if (isSingleLineHeader(block)) {
                return new Gap(block, GapAction.DROP);
            }
            if (isPageFurniture(text)) {
                return new Gap(block, GapAction.DROP);
            }
            // A wrapped cell is one short line. A multi-line block with
            // column-shaped rows is a table fragment that the classifier did
            // not recognise; appending it to the last cell would corrupt the
            // table, so let it stay separate prose.
            if (hasTableShape(block.text())) {
                return null;
            }
            return isContinuationFragment(text) ? new Gap(block, GapAction.APPEND) : null;
        }

        private void append(PdfBlock next, List<Gap> gaps) {
            for (Gap gap : gaps) {
                if (gap.action() == GapAction.APPEND) {
                    appendFragment(TextNormalizer.normalizeProse(gap.block().text()));
                }
            }

            List<String> nextRows = rows(next.text());
            int start = repeatedHeaderPrefix(nextRows);
            for (int i = start; i < nextRows.size(); i++) {
                rows.add(nextRows.get(i));
            }
            pageTo = Math.max(pageTo, next.pageTo());
            merged = true;
            captionAllowsContinuation = false;
        }

        /**
         * Number of leading continuation rows that repeat the first fragment's
         * prefix. Positional comparison is stricter than a row set: a data row
         * that happens to equal any earlier row is never skipped on its own.
         * Only the remembered header window is considered.
         */
        private int repeatedHeaderPrefix(List<String> nextRows) {
            int length = Math.min(nextRows.size(),
                    Math.min(firstFragmentRows.size(), MAX_HEADER_ROWS));
            int matched = 0;
            while (matched < length
                    && rowKey(nextRows.get(matched)).equals(rowKey(firstFragmentRows.get(matched)))) {
                matched++;
            }
            return matched;
        }

        private PdfBlock build() {
            if (!merged) {
                return original;
            }
            List<String> outputRows = normalizeMarkdownRows(rows);
            return new PdfBlock(
                    PdfBlockKind.TABLE,
                    TextNormalizer.normalizeBlock(String.join("\n", outputRows)),
                    pageFrom,
                    pageTo);
        }

        private void appendFragment(String fragment) {
            if (fragment.isEmpty() || rows.isEmpty()) {
                return;
            }
            int last = rows.size() - 1;
            String row = rows.get(last).stripTrailing();
            if (isMarkdownRow(row)) {
                int close = row.lastIndexOf('|');
                rows.set(last, row.substring(0, close).stripTrailing()
                        + " " + fragment + " |");
                return;
            }
            rows.set(last, row.isEmpty() ? fragment : row + " " + fragment);
        }

        private boolean endsWithPageWord() {
            if (rows.isEmpty()) {
                return false;
            }
            String last = rows.get(rows.size() - 1).stripTrailing()
                    .toLowerCase(Locale.ROOT);
            return last.endsWith("page") || last.endsWith("pages");
        }

        private void rememberHeaders(List<String> tableRows) {
            for (int i = 0; i < tableRows.size() && i < MAX_HEADER_ROWS; i++) {
                headerKeys.add(rowKey(tableRows.get(i)));
            }
        }

        private boolean isRepeatedHeader(String row) {
            return headerKeys.contains(rowKey(row));
        }

        private boolean isSingleLineHeader(PdfBlock block) {
            boolean singleLine = block.text().lines().filter(line -> !line.isBlank()).count() == 1;
            return singleLine && isRepeatedHeader(block.text());
        }
    }

    private static boolean isPageFurniture(String text) {
        if (text.length() > 160 || NOTE_START.matcher(text).matches()) {
            return false;
        }
        Matcher leadingNumber = LEADING_PAGE_NUMBER.matcher(text);
        if (leadingNumber.matches()) {
            // A page-number prefix must not turn a real note into furniture.
            return !NOTE_START.matcher(leadingNumber.replaceFirst("")).matches();
        }
        return CHAPTER_FOOTER.matcher(text).matches();
    }

    private static boolean hasTableShape(String text) {
        int nonBlank = 0;
        for (String line : (text == null ? "" : text).split("\\R")) {
            String value = line.strip();
            if (value.isEmpty()) {
                continue;
            }
            nonBlank++;
            if (CELL_SEPARATOR.split(value).length >= 2 || isMarkdownRow(value)) {
                return true;
            }
        }
        return nonBlank > 1;
    }

    private static boolean isContinuationFragment(String text) {
        if (text.length() > MAX_FRAGMENT_LENGTH
                || NOTE_START.matcher(text).matches()
                || OTHER_CAPTION.matcher(text).matches()
                || wordCount(text) > MAX_FRAGMENT_WORDS
                || cellCount(text) >= 3) {
            return false;
        }
        return true;
    }

    private static List<String> rows(String text) {
        List<String> rows = new ArrayList<>();
        for (String line : (text == null ? "" : text).split("\\R")) {
            if (!line.isBlank()) {
                rows.add(line.stripTrailing());
            }
        }
        return rows;
    }

    private static int dominantColumns(List<String> rows) {
        Map<Integer, Integer> counts = new HashMap<>();
        int best = 0;
        int bestCount = 0;
        for (String row : rows) {
            int cells = cellCount(row);
            if (cells < 2) {
                continue;
            }
            int count = counts.merge(cells, 1, Integer::sum);
            if (count > bestCount) {
                best = cells;
                bestCount = count;
            }
        }
        return best;
    }

    private static int cellCount(String row) {
        String value = row == null ? "" : row.strip();
        if (value.isEmpty()) {
            return 0;
        }
        if (isMarkdownRow(value)) {
            return markdownCells(value).size();
        }
        int cells = 0;
        for (String cell : CELL_SEPARATOR.split(value)) {
            if (!cell.isBlank()) {
                cells++;
            }
        }
        return cells;
    }

    private static boolean isMarkdownRow(String row) {
        return row.startsWith("|") && row.endsWith("|");
    }

    /**
     * A page-break continuation can have one column fewer when its last cell
     * was empty. Pad every merged Markdown row to the widest row so the reader
     * never sees shifted columns.
     */
    private static List<String> normalizeMarkdownRows(List<String> rows) {
        if (rows.stream().noneMatch(PdfTableMerger::isMarkdownRow)) {
            return rows;
        }
        int columns = rows.stream().mapToInt(PdfTableMerger::cellCount).max().orElse(0);
        List<String> normalized = new ArrayList<>(rows.size());
        for (String row : rows) {
            if (!isMarkdownRow(row)) {
                normalized.add(row);
                continue;
            }
            List<String> cells = new ArrayList<>(markdownCells(row));
            while (cells.size() < columns) {
                cells.add("");
            }
            normalized.add(markdownRow(cells));
        }
        return normalized;
    }

    private static String markdownRow(List<String> cells) {
        StringBuilder row = new StringBuilder("|");
        for (String cell : cells) {
            row.append(' ').append(cell.replace("|", "\\|")).append(" |");
        }
        return row.toString();
    }

    /** Parses one Markdown row, honoring the {@code \|} escape. */
    private static List<String> markdownCells(String row) {
        String body = row.substring(1, row.length() - 1);
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\' && i + 1 < body.length() && body.charAt(i + 1) == '|') {
                cell.append('|');
                i++;
            } else if (c == '|') {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().strip());
        return cells;
    }

    private static String rowKey(String row) {
        return TextNormalizer.normalizeProse(row).toLowerCase(Locale.ROOT);
    }

    private static int wordCount(String text) {
        int words = 0;
        boolean inWord = false;
        for (int i = 0; i < text.length(); i++) {
            boolean whitespace = Character.isWhitespace(text.charAt(i));
            if (!whitespace && !inWord) {
                words++;
            }
            inWord = !whitespace;
        }
        return words;
    }
}
