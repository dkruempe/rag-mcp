package org.example.kb.present;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.example.kb.domain.ChunkKind;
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

    /** Guard against a crafted wide table turning one chunk into huge HTML. */
    private static final int MAX_TABLE_COLUMNS = 64;
    private static final long MAX_TABLE_CELLS = 200_000L;

    private ChunkBodyRenderer() {
    }

    public static String render(String text, ChunkKind kind) {
        String body = normalizeLines(text);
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

    /** Renders a Markdown or space-aligned PDF table, or a preformatted fallback. */
    private static String renderTable(String text) {
        TableBlock block = tableBlock(text);
        List<List<String>> rows = block == null ? pdfTable(text) : block.rows();
        if (rows.isEmpty() || tooLarge(rows)) {
            // PDF layout tables are space-aligned, not Markdown. Keep the
            // columns visible instead of collapsing them.
            return "<pre class=\"table-block\">" + escape(text) + "</pre>\n";
        }
        return tableRows(rows);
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
            html.append(tableRows(table.rows()));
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
        if (block.size() >= 2 && block.stream().allMatch(line -> INDENTED.matcher(line).matches())) {
            html.append("<pre class=\"code-block source-code\"><code>")
                    .append(escape(String.join("\n", block)))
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
        int columns = rows.stream().mapToInt(List::size).max().orElse(1);
        List<String> header = rows.get(0);
        StringBuilder html = new StringBuilder(256);
        html.append("<div class=\"table-wrap\">\n")
                .append("<table class=\"data-table\">\n")
                .append("<thead><tr>\n");
        for (int i = 0; i < columns; i++) {
            html.append("<th>").append(escape(i < header.size() ? header.get(i) : ""))
                    .append("</th>\n");
        }
        html.append("</tr></thead>\n");
        if (rows.size() > 1) {
            html.append("<tbody>\n");
            for (int r = 1; r < rows.size(); r++) {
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

    private record TableBlock(List<List<String>> rows, int startLine, int endLine) {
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
                if (!cells.isEmpty() && cells.stream().allMatch(ChunkBodyRenderer::isSeparator)) {
                    separatorSeen = true;
                    continue;
                }
                rows.add(cells);
                if (rows.size() > MAX_TABLE_CELLS) {
                    return null;
                }
            }
            if (separatorSeen && !rows.isEmpty()) {
                return new TableBlock(List.copyOf(rows), start, end - 1);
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
     * dominates and the first row looks like a header; otherwise the caller
     * keeps the preformatted fallback.
     */
    private static List<List<String>> pdfTable(String text) {
        List<String> lines = new ArrayList<>();
        for (String raw : normalizeLines(text).split("\n")) {
            String line = raw.stripTrailing();
            if (!line.isBlank()) {
                lines.add(line.strip());
            }
        }
        if (lines.size() < 3) {
            return List.of();
        }

        List<List<String>> rawRows = new ArrayList<>();
        for (String line : lines) {
            String[] parts = line.split("\\s{2,}");
            if (parts.length < 2 || parts.length > MAX_TABLE_COLUMNS) {
                return List.of();
            }
            rawRows.add(List.of(parts));
            if (rawRows.size() > MAX_TABLE_CELLS) {
                return List.of();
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
        if (mode < 3 || best < Math.max(2, (int) Math.ceil(rawRows.size() * 0.6))) {
            return List.of();
        }
        if (rawRows.get(0).size() != mode || !looksLikeHeader(rawRows.get(0))) {
            return List.of();
        }

        List<List<String>> rows = new ArrayList<>();
        rows.add(rawRows.get(0));
        for (int i = 1; i < rawRows.size(); i++) {
            List<String> row = rawRows.get(i);
            if (row.size() == mode) {
                rows.add(row);
            } else if (row.size() < mode && !rows.isEmpty()) {
                List<String> last = new ArrayList<>(rows.get(rows.size() - 1));
                int index = last.size() - 1;
                last.set(index, (last.get(index) + " " + String.join(" ", row)).strip());
                rows.set(rows.size() - 1, last);
            } else {
                return List.of();
            }
        }
        return rows;
    }

    private static boolean looksLikeHeader(List<String> row) {
        if (row.isEmpty()) {
            return false;
        }
        String first = row.get(0).strip();
        if (first.isEmpty() || Character.isDigit(first.charAt(0))) {
            return false;
        }
        return first.chars().anyMatch(Character::isLetter);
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
