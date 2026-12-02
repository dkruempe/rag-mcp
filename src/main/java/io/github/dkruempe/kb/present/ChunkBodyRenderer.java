package io.github.dkruempe.kb.present;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.InlineSpan;
import io.github.dkruempe.kb.domain.norm.InlineSpans;
import org.springframework.web.util.HtmlUtils;

/**
 * Shared, dependency-free HTML renderer for one chunk body.
 *
 * <p>It is the fallback for old rows and the source for PDF presentation
 * fragments generated at ingest. Code keeps its exact indentation, tables use
 * Markdown or the conservative PDF column heuristic, and prose blocks with
 * bullet lines become real lists. All chunk text is escaped; this class never
 * emits source HTML.</p>
 */
public final class ChunkBodyRenderer {

    private static final Pattern LIST_ITEM =
            Pattern.compile("^(?:[-*+]|\\d+[.)])\\s+(.*)$");
    private static final Pattern INDENTED = Pattern.compile("^\\s{4,}\\S.*$");

    /** Same shape the PDF layout extractor uses for figure and table captions. */
    private static final Pattern CAPTION = Pattern.compile(
            "(?i)^(?:figure|fig\\.|table|listing)\\s+\\d+[.:]?\\s+\\S.*");

    /** All-caps token in a COBOL syntax diagram row. */
    private static final Pattern SYNTAX_TOKEN = Pattern.compile("\\b[A-Z][A-Z0-9-]{2,}\\b");
    /** Short all-caps-only row such as ON, NOT or END-COMPUTE. */
    private static final Pattern SYNTAX_SHORT_ROW = Pattern.compile("[A-Z][A-Z0-9-]{1,}");

    /** Guard against a crafted wide table turning one chunk into huge HTML. */
    private static final int MAX_TABLE_COLUMNS = 64;
    private static final long MAX_TABLE_CELLS = 200_000L;

    /** A single cell this long makes the PDF heuristic fall back to {@code <pre>}. */
    private static final int MAX_TABLE_CELL_CHARS = 300;

    private ChunkBodyRenderer() {
    }

    public static String render(String text, ChunkKind kind) {
        return render(text, kind, List.of(), false);
    }

    public static String render(String text, ChunkKind kind, List<InlineSpan> spans) {
        return render(text, kind, spans, false);
    }

    /**
     * Renders one chunk body.
     *
     * @param text        chunk text, the authoritative payload
     * @param kind        chunk kind
     * @param spans       optional styled runs; ignored unless their text equals
     *                    {@code text} and at least one run has a style
     * @param pdfCaptions when {@code true}, standalone figure/table caption
     *                    paragraphs become {@code <div class="caption">}
     */
    public static String render(String text, ChunkKind kind, List<InlineSpan> spans,
            boolean pdfCaptions) {
        String body = normalizeLines(text);
        if (kind == ChunkKind.PROSE && hasStyledSpans(spans, body)
                && tableBlock(body) == null) {
            return renderStyledProse(body, spans, pdfCaptions);
        }
        if (kind == ChunkKind.PROSE && pdfCaptions && isCaption(body.strip())) {
            return "<div class=\"caption\">" + escape(body.strip()) + "</div>\n";
        }
        if (kind == ChunkKind.TABLE) {
            return renderTable(body);
        }
        if (kind == ChunkKind.CODE) {
            return "<pre class=\"code-block\"><code>" + escape(body) + "</code></pre>\n";
        }
        if (kind == ChunkKind.LIST) {
            String list = renderList(body);
            if (list != null) {
                return list;
            }
        }
        if (kind == ChunkKind.PROSE) {
            return renderProse(body);
        }
        return "<p class=\"prose\">" + escape(body) + "</p>\n";
    }

    private static boolean hasStyledSpans(List<InlineSpan> spans, String text) {
        if (spans == null || spans.isEmpty()
                || !InlineSpans.text(spans).equals(text)) {
            return false;
        }
        return spans.stream().anyMatch(InlineSpan::styled);
    }

    private static boolean isCaption(String text) {
        return text != null && !text.isEmpty()
                && !text.contains("\n")
                && CAPTION.matcher(text).matches();
    }

    /**
     * Escapes every run and wraps it in the inline tags for its styles. This is
     * the only place that emits PDF bold/italic/monospace markup; the text
     * comes from spans that were verified against the chunk text.
     */
    private static String renderSpans(List<InlineSpan> spans) {
        StringBuilder html = new StringBuilder();
        for (InlineSpan span : spans) {
            String value = escape(span.text());
            if (span.monospaced()) {
                html.append("<code>");
            }
            if (span.bold()) {
                html.append("<strong>");
            }
            if (span.italic()) {
                html.append("<em>");
            }
            html.append(value);
            if (span.italic()) {
                html.append("</em>");
            }
            if (span.bold()) {
                html.append("</strong>");
            }
            if (span.monospaced()) {
                html.append("</code>");
            }
        }
        return html.toString();
    }

    /**
     * Styled counterpart of {@link #renderProseWithoutTable(String, String)}.
     * Paragraph and list boundaries are detected from the same text, then the
     * matching span slice is rendered so that the visible characters stay
     * identical to the retrievable chunk text.
     */
    private static String renderStyledProse(String text, List<InlineSpan> spans,
            boolean pdfCaptions) {
        String[] lines = text.split("\n", -1);
        int[] starts = new int[lines.length];
        int offset = 0;
        for (int i = 0; i < lines.length; i++) {
            starts[i] = offset;
            offset += lines[i].length() + 1;
        }

        StringBuilder html = new StringBuilder(text.length() + 128);
        List<StyledLine> paragraph = new ArrayList<>();
        List<StyledLine> items = new ArrayList<>();
        for (int i = 0; i < lines.length; i++) {
            String line = lines[i];
            String stripped = line.strip();
            if (stripped.isEmpty()) {
                appendStyledParagraph(html, paragraph, pdfCaptions);
                appendStyledItems(html, items);
                continue;
            }
            Matcher list = LIST_ITEM.matcher(stripped);
            if (list.matches()) {
                appendStyledParagraph(html, paragraph, pdfCaptions);
                int leading = line.length() - line.stripLeading().length();
                int itemStart = stripped.indexOf(list.group(1));
                if (itemStart < 0) {
                    itemStart = 0;
                }
                items.add(styledLine(list.group(1), spans,
                        starts[i] + leading + itemStart,
                        starts[i] + leading + itemStart + list.group(1).length()));
                continue;
            }
            if (!items.isEmpty() && Character.isWhitespace(line.charAt(0))) {
                StyledLine last = items.remove(items.size() - 1);
                int leading = line.length() - line.stripLeading().length();
                List<InlineSpan> continuation = InlineSpans.slice(spans,
                        starts[i] + leading, starts[i] + leading + stripped.length());
                List<InlineSpan> joined = InlineSpans.concat(last.spans(),
                        InlineSpans.concat(List.of(InlineSpan.plain(" ")), continuation));
                items.add(styledLine(last.text() + " " + stripped, joined, 0,
                        last.text().length() + 1 + stripped.length()));
                continue;
            }
            appendStyledItems(html, items);
            paragraph.add(styledLine(line, spans, starts[i], starts[i] + line.length()));
        }
        appendStyledParagraph(html, paragraph, pdfCaptions);
        appendStyledItems(html, items);
        return html.toString();
    }

    /**
     * One visual line of styled prose. {@code spans} already cover exactly
     * {@code text}, so slicing and joining needs no further offset tracking.
     */
    private record StyledLine(String text, List<InlineSpan> spans) {
    }

    private static StyledLine styledLine(String text, List<InlineSpan> spans, int from, int to) {
        return new StyledLine(text,
                InlineSpans.verified(InlineSpans.slice(spans, from, to), text));
    }

    private static void appendStyledParagraph(StringBuilder html, List<StyledLine> paragraph,
            boolean pdfCaptions) {
        if (paragraph.isEmpty()) {
            return;
        }
        String text = String.join("\n", paragraph.stream().map(StyledLine::text).toList());
        List<InlineSpan> paragraphSpans = styledLinesSpans(paragraph, "\n");
        if (paragraph.size() == 1 && pdfCaptions && isCaption(text)) {
            html.append("<div class=\"caption\">").append(renderSpans(paragraphSpans))
                    .append("</div>\n");
        } else if (paragraph.stream()
                .allMatch(line -> LIST_ITEM.matcher(line.text().strip()).matches())) {
            html.append("<ul class=\"chunk-list\">\n");
            for (StyledLine line : paragraph) {
                Matcher matcher = LIST_ITEM.matcher(line.text().strip());
                if (matcher.matches()) {
                    String item = matcher.group(1);
                    int leading = line.text().length() - line.text().stripLeading().length();
                    int itemStart = leading + line.text().strip().indexOf(item);
                    List<InlineSpan> itemSpans = InlineSpans.verified(
                            InlineSpans.slice(line.spans(),
                                    Math.max(0, itemStart),
                                    Math.max(0, itemStart) + item.length()),
                            item);
                    html.append("<li>").append(renderSpans(itemSpans)).append("</li>\n");
                }
            }
            html.append("</ul>\n");
        } else if (isSyntaxLayout(text)) {
            html.append("<pre class=\"code-block syntax-block\"><code>")
                    .append(renderSpans(paragraphSpans)).append("</code></pre>\n");
        } else if (paragraph.stream().allMatch(ChunkBodyRenderer::isMonospacedCodeLine)
                || (paragraph.size() >= 2
                && paragraph.stream().allMatch(line -> INDENTED.matcher(line.text()).matches()))) {
            html.append("<pre class=\"code-block source-code\"><code>")
                    .append(escape(text)).append("</code></pre>\n");
        } else {
            html.append("<p class=\"prose\">").append(renderSpans(paragraphSpans))
                    .append("</p>\n");
        }
        paragraph.clear();
    }

    /**
     * True when every non-whitespace character of the line came from a
     * monospaced PDF font. COBOL examples use a two-space indent, which the
     * plain {@link #INDENTED} heuristic (4+ spaces) does not catch; the font
     * signal makes them render as a code block instead of flowing prose.
     */
    private static boolean isMonospacedCodeLine(StyledLine line) {
        if (line == null || line.text().isBlank() || line.spans().isEmpty()) {
            return false;
        }
        boolean sawNonWhitespace = false;
        for (InlineSpan span : line.spans()) {
            if (span.text().isBlank()) {
                continue;
            }
            sawNonWhitespace = true;
            if (!span.monospaced()) {
                return false;
            }
        }
        return sawNonWhitespace;
    }

    /**
     * Detects a COBOL syntax diagram: several short rows in the smaller
     * diagram font, each carrying an all-caps keyword and usually wide gaps.
     * Rendering it as a paragraph would merge the rows and change the meaning.
     */
    private static boolean isSyntaxLayout(String text) {
        if (text == null || text.isBlank()) {
            return false;
        }
        String[] lines = text.split("\n", -1);
        int rows = 0;
        int syntaxRows = 0;
        for (String line : lines) {
            String stripped = line.strip();
            if (stripped.isEmpty()) {
                continue;
            }
            rows++;
            boolean shortRow = SYNTAX_SHORT_ROW.matcher(stripped).matches();
            boolean tokenRow = stripped.contains("  ") && SYNTAX_TOKEN.matcher(stripped).find();
            if (shortRow || tokenRow) {
                syntaxRows++;
            }
        }
        return rows >= 2 && syntaxRows == rows;
    }

    private static void appendStyledItems(StringBuilder html, List<StyledLine> items) {
        if (items.isEmpty()) {
            return;
        }
        html.append("<ul class=\"chunk-list\">\n");
        for (StyledLine item : items) {
            html.append("<li>").append(renderSpans(item.spans())).append("</li>\n");
        }
        html.append("</ul>\n");
        items.clear();
    }

    private static List<InlineSpan> styledLinesSpans(List<StyledLine> lines, String separator) {
        List<InlineSpan> joined = List.of();
        for (StyledLine line : lines) {
            if (!joined.isEmpty()) {
                joined = InlineSpans.concat(joined, List.of(InlineSpan.plain(separator)));
            }
            joined = InlineSpans.concat(joined, line.spans());
        }
        return InlineSpans.verified(joined, String.join(separator,
                lines.stream().map(StyledLine::text).toList()));
    }

    /** Renders a Markdown or space-aligned PDF table, or a preformatted fallback. */
    private static String renderTable(String text) {
        TableBlock block = tableBlock(text);
        if (block != null) {
            // Markdown table rows bypassed the space-aligned grid guard. A
            // character/EBCDIC raster must stay preformatted, not become a
            // meaningless 10+ column data table.
            if (tooLarge(block.rows())
                    || looksLikeCharacterGrid(block.rows(), true)) {
                return preformattedTable(text);
            }
            return tableRows(block.rows(), block.header());
        }
        PdfTable table = pdfTable(text);
        if (table == null || tooLarge(table.rows())) {
            // PDF layout tables are space-aligned, not Markdown. Keep the
            // columns visible instead of collapsing them.
            return preformattedTable(text);
        }
        return tableRows(table.rows(), table.header());
    }

    private static String preformattedTable(String text) {
        return "<pre class=\"table-block\">" + escape(text) + "</pre>\n";
    }

    /**
     * Splits prose into paragraphs and bullet blocks. A table embedded in a
     * non-IBM prose chunk is still rendered as a real table.
     */
    private static String renderProse(String text) {
        String normalized = normalizeLines(text);
        TableBlock table = tableBlock(normalized);
        if (table == null) {
            return renderProseWithoutTable(normalized, text);
        }
        String[] lines = normalized.split("\n", -1);
        String before = String.join("\n", java.util.Arrays.copyOfRange(lines, 0,
                table.startLine()));
        String after = String.join("\n", java.util.Arrays.copyOfRange(lines,
                table.endLine() + 1, lines.length));
        StringBuilder html = new StringBuilder(normalized.length() + 64);
        html.append(renderProseWithoutTable(before, ""));
        if (tooLarge(table.rows())) {
            String tableText = String.join("\n", java.util.Arrays.copyOfRange(lines,
                    table.startLine(), table.endLine() + 1));
            html.append("<pre class=\"table-block\">").append(escape(tableText))
                    .append("</pre>\n");
        } else {
            html.append(tableRows(table.rows(), table.header()));
        }
        html.append(renderProseWithoutTable(after, ""));
        return html.toString();
    }

    /**
     * Paragraph/list state machine for prose without a Markdown table. A list
     * can directly follow a paragraph without a blank line, as IBM PDF text
     * often does.
     */
    private static String renderProseWithoutTable(String text, String fallback) {
        String normalized = normalizeLines(text);
        if (normalized.isBlank()) {
            return "";
        }
        String[] lines = normalized.split("\n", -1);
        StringBuilder html = new StringBuilder(text == null ? 64 : text.length() + 64);
        List<String> paragraph = new ArrayList<>();
        List<StringBuilder> items = new ArrayList<>();
        for (String line : lines) {
            String stripped = line.strip();
            if (stripped.isEmpty()) {
                appendParagraph(html, paragraph);
                appendItems(html, items);
                continue;
            }
            Matcher list = LIST_ITEM.matcher(stripped);
            if (list.matches()) {
                appendParagraph(html, paragraph);
                items.add(new StringBuilder(list.group(1)));
                continue;
            }
            if (!items.isEmpty() && Character.isWhitespace(line.charAt(0))) {
                items.get(items.size() - 1).append(' ').append(stripped);
                continue;
            }
            appendItems(html, items);
            paragraph.add(line);
        }
        appendParagraph(html, paragraph);
        appendItems(html, items);
        if (html.isEmpty()) {
            String value = fallback == null || fallback.isBlank() ? text : fallback;
            return "<p class=\"prose\">" + escape(value) + "</p>\n";
        }
        return html.toString();
    }

    private static void appendParagraph(StringBuilder html, List<String> paragraph) {
        if (paragraph.isEmpty()) {
            return;
        }
        appendProseBlock(html, paragraph);
        paragraph.clear();
    }

    private static void appendItems(StringBuilder html, List<StringBuilder> items) {
        if (items.isEmpty()) {
            return;
        }
        html.append("<ul class=\"chunk-list\">\n");
        for (StringBuilder item : items) {
            html.append("<li>").append(escape(item.toString())).append("</li>\n");
        }
        html.append("</ul>\n");
        items.clear();
    }

    private static void appendProseBlock(StringBuilder html, List<String> block) {
        if (block.isEmpty()) {
            return;
        }
        if (block.stream().allMatch(line -> LIST_ITEM.matcher(line.strip()).matches())) {
            html.append(renderList(block));
            return;
        }
        String syntaxText = String.join("\n", block);
        if (isSyntaxLayout(syntaxText)) {
            html.append("<pre class=\"code-block syntax-block\"><code>")
                    .append(escape(syntaxText))
                    .append("</code></pre>\n");
            return;
        }
        if (block.size() >= 2 && block.stream().allMatch(line -> INDENTED.matcher(line).matches())) {
            html.append("<pre class=\"code-block source-code\"><code>")
                    .append(escape(syntaxText))
                    .append("</code></pre>\n");
            return;
        }
        html.append("<p class=\"prose\">").append(escape(String.join("\n", block)))
                .append("</p>\n");
    }

    /** Renders all lines as one list when every non-blank line is an item. */
    private static String renderList(String text) {
        List<String> items = new ArrayList<>();
        for (String rawLine : normalizeLines(text).split("\n")) {
            String line = rawLine.strip();
            if (line.isEmpty()) {
                continue;
            }
            Matcher matcher = LIST_ITEM.matcher(line);
            if (!matcher.matches()) {
                return null;
            }
            items.add(matcher.group(1));
        }
        if (items.isEmpty()) {
            return null;
        }
        return renderListItems(items);
    }

    private static String renderList(List<String> lines) {
        List<String> items = new ArrayList<>();
        for (String rawLine : lines) {
            Matcher matcher = LIST_ITEM.matcher(rawLine.strip());
            if (matcher.matches()) {
                items.add(matcher.group(1));
            }
        }
        return renderListItems(items);
    }

    private static String renderListItems(List<String> items) {
        StringBuilder html = new StringBuilder(64);
        html.append("<ul class=\"chunk-list\">\n");
        for (String item : items) {
            html.append("<li>").append(escape(item)).append("</li>\n");
        }
        html.append("</ul>\n");
        return html.toString();
    }

    private static boolean tooLarge(List<List<String>> rows) {
        if (rows == null || rows.isEmpty()) {
            return false;
        }
        long columns = rows.stream().mapToInt(List::size).max().orElse(0);
        return columns > MAX_TABLE_COLUMNS || columns * rows.size() > MAX_TABLE_CELLS;
    }

    private static String tableRows(List<List<String>> rows) {
        return tableRows(rows, true);
    }

    private static String tableRows(List<List<String>> rows, boolean header) {
        int columns = rows.stream().mapToInt(List::size).max().orElse(1);
        StringBuilder html = new StringBuilder(256);
        html.append("<div class=\"table-wrap\">\n")
                .append("<table class=\"data-table\">\n");
        int bodyStart = 0;
        if (header && !rows.isEmpty()) {
            List<String> head = rows.get(0);
            html.append("<thead><tr>\n");
            for (int i = 0; i < columns; i++) {
                html.append("<th>").append(escape(i < head.size() ? head.get(i) : ""))
                        .append("</th>\n");
            }
            html.append("</tr></thead>\n");
            bodyStart = 1;
        }
        if (rows.size() > bodyStart) {
            html.append("<tbody>\n");
            for (int r = bodyStart; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                html.append("<tr>");
                for (int i = 0; i < columns; i++) {
                    html.append("<td>")
                            .append(escape(i < row.size() ? row.get(i) : ""))
                            .append("</td>");
                }
                html.append("</tr>\n");
            }
            html.append("</tbody>\n");
        }
        html.append("</table>\n</div>\n");
        return html.toString();
    }

    private record TableBlock(List<List<String>> rows, int startLine, int endLine,
            boolean header) {
    }

    /**
     * Finds the first contiguous Markdown table in a chunk. Used both for pure
     * TABLE chunks and for non-IBM prose chunks that keep their table for
     * retrieval context.
     */
    private static TableBlock tableBlock(String text) {
        String[] lines = normalizeLines(text).split("\n", -1);
        for (int start = 0; start < lines.length; start++) {
            if (!isTableLine(lines[start])) {
                continue;
            }
            int end = start;
            List<String> tableLines = new ArrayList<>();
            while (end < lines.length && isTableLine(lines[end])) {
                tableLines.add(lines[end].strip());
                end++;
            }
            if (tableLines.size() < 2) {
                start = end;
                continue;
            }
            List<List<String>> rows = new ArrayList<>();
            boolean separatorSeen = false;
            for (String line : tableLines) {
                List<String> cells = splitTableRow(line);
                if (cells.size() > MAX_TABLE_COLUMNS) {
                    return null;
                }
                List<String> nonBlank = cells.stream().filter(cell -> !cell.isBlank()).toList();
                if (!nonBlank.isEmpty()
                        && nonBlank.stream().allMatch(ChunkBodyRenderer::isSeparator)) {
                    separatorSeen = true;
                    continue;
                }
                rows.add(cells);
                if (rows.size() > MAX_TABLE_CELLS) {
                    return null;
                }
            }
            if (separatorSeen && !rows.isEmpty()) {
                boolean header = true;
                // The PDF extractor writes an all-empty first row for a table
                // without a header. Drop it and emit a headerless <tbody>.
                if (rows.size() > 1 && rows.get(0).stream().allMatch(String::isBlank)) {
                    rows.remove(0);
                    header = false;
                }
                return new TableBlock(List.copyOf(rows), start, end - 1, header);
            }
            start = end - 1;
        }
        return null;
    }

    private static boolean isTableLine(String line) {
        String value = line == null ? "" : line.strip();
        return value.startsWith("|") && value.endsWith("|");
    }

    /**
     * Conservative converter for PDF column text. The extractor separates cells
     * with two or more spaces. We only build a table when one column count
     * dominates and the block is not clearly a character grid; otherwise the
     * caller keeps the preformatted fallback.
     */
    private static PdfTable pdfTable(String text) {
        List<String> lines = new ArrayList<>();
        boolean ruleBelowFirst = false;
        for (String raw : normalizeLines(text).split("\n")) {
            String line = raw.stripTrailing();
            if (line.isBlank()) {
                continue;
            }
            String stripped = line.strip();
            if (isRuleLine(stripped)) {
                ruleBelowFirst = ruleBelowFirst || lines.size() == 1;
                continue;
            }
            lines.add(stripped);
        }
        if (lines.size() < 2) {
            return null;
        }

        List<List<String>> rawRows = new ArrayList<>();
        for (String line : lines) {
            String[] parts = line.split("\\s{2,}");
            if (parts.length < 2 || parts.length > MAX_TABLE_COLUMNS) {
                return null;
            }
            rawRows.add(List.of(parts));
            if (rawRows.size() > MAX_TABLE_CELLS) {
                return null;
            }
        }

        Map<Integer, Integer> frequencies = new HashMap<>();
        for (List<String> row : rawRows) {
            frequencies.merge(row.size(), 1, Integer::sum);
        }
        int mode = 0;
        int best = 0;
        for (Map.Entry<Integer, Integer> entry : frequencies.entrySet()) {
            if (entry.getValue() > best) {
                best = entry.getValue();
                mode = entry.getKey();
            }
        }
        // A 3+ column table is usable with a single header and one data row; a
        // 2-column table needs three rows to avoid treating two-line prose with
        // a wide gap as a table.
        int minRows = mode >= 3 ? 2 : 3;
        if (mode < 2 || rawRows.size() < minRows
                || best < Math.max(2, (int) Math.ceil(rawRows.size() * 0.6))) {
            return null;
        }
        if (looksLikeCharacterGrid(rawRows)) {
            return null;
        }

        List<List<String>> rows = new ArrayList<>();
        for (List<String> row : rawRows) {
            if (row.size() == mode) {
                rows.add(row);
            } else if (row.size() < mode && !rows.isEmpty()) {
                List<String> last = new ArrayList<>(rows.get(rows.size() - 1));
                int index = last.size() - 1;
                last.set(index, (last.get(index) + " " + String.join(" ", row)).strip());
                rows.set(rows.size() - 1, last);
            } else {
                return null;
            }
        }
        for (List<String> row : rows) {
            for (String cell : row) {
                if (cell.length() > MAX_TABLE_CELL_CHARS) {
                    return null;
                }
            }
        }

        List<String> first = rows.get(0);
        boolean header = first.size() == mode
                && (ruleBelowFirst || looksLikeHeader(first));
        return new PdfTable(List.copyOf(rows), header);
    }

    private static boolean isRuleLine(String line) {
        String value = line == null ? "" : line.strip();
        if (value.isEmpty()) {
            return false;
        }
        String[] parts = value.split("\\s{2,}");
        for (String part : parts) {
            String cell = part.strip();
            if (cell.isEmpty()) {
                continue;
            }
            if (!RULE_CELL.matcher(cell).matches()) {
                return false;
            }
        }
        return true;
    }

    /** A layout rule is a run of dashes, equals or underscores in every cell. */
    private static final Pattern RULE_CELL = Pattern.compile("[-=_]{2,}");

    private static boolean looksLikeCharacterGrid(List<List<String>> rows) {
        return looksLikeCharacterGrid(rows, false);
    }

    /**
     * @param requireSingleFirstColumn when true, a wide single-character grid
     *        must also start every row with a one-character cell. A DB2 feature
     *        matrix has a label column (CHAR, VARCHAR, DROP TABLE) and is a
     *        real table even when most other cells are Y/- markers.
     */
    private static boolean looksLikeCharacterGrid(List<List<String>> rows,
            boolean requireSingleFirstColumn) {
        int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        if (columns < 10) {
            return false;
        }
        int cells = 0;
        int single = 0;
        int singleFirst = 0;
        int nonEmptyRows = 0;
        for (List<String> row : rows) {
            if (!row.isEmpty()) {
                nonEmptyRows++;
                if (row.get(0).length() == 1) {
                    singleFirst++;
                }
            }
            for (String cell : row) {
                cells++;
                if (cell.length() == 1) {
                    single++;
                }
            }
        }
        if (cells == 0 || single * 5 < cells * 3) {
            return false;
        }
        return !requireSingleFirstColumn
                || singleFirst * 5 >= nonEmptyRows * 4;
    }

    private static boolean looksLikeHeader(List<String> row) {
        if (row == null || row.isEmpty()) {
            return false;
        }
        String first = row.get(0).strip();
        boolean firstStartsDigit = !first.isEmpty() && Character.isDigit(first.charAt(0));
        int letterCells = 0;
        int nonLetterCells = 0;
        for (String cell : row) {
            String value = cell.strip();
            if (value.isEmpty()) {
                continue;
            }
            if (value.chars().anyMatch(Character::isLetter)) {
                letterCells++;
            } else {
                nonLetterCells++;
            }
        }
        return letterCells > 0 && !firstStartsDigit && letterCells >= nonLetterCells;
    }

    private record PdfTable(List<List<String>> rows, boolean header) {
    }

    private static List<String> splitTableRow(String line) {
        String body = line.strip();
        if (body.startsWith("|")) {
            body = body.substring(1);
        }
        if (body.endsWith("|") && !body.endsWith("\\|")) {
            body = body.substring(0, body.length() - 1);
        }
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

    private static boolean isSeparator(String cell) {
        return cell.matches(":?-{3,}:?");
    }

    private static String normalizeLines(String text) {
        return (text == null ? "" : text).replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value);
    }
}
