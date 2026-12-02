package io.github.dkruempe.kb.ingest.present;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.DocumentAsset;
import org.springframework.stereotype.Component;

/**
 * Renders one source-line window of an AsciiDoc file into a small, safe HTML
 * fragment. This is not a full Asciidoctor implementation; it covers the block
 * constructs used by the Spring reference manuals: headings, paragraphs, code,
 * literal/example blocks, lists, tables, admonitions and images.
 *
 * <p>Everything from the source is escaped. Inline formatting is applied only
 * by the narrow rules below, so a malicious document cannot inject HTML or
 * script into the read-only UI.</p>
 */
@Component
public class AsciiDocPresentationRenderer {

    private static final Pattern HEADING = Pattern.compile("^={1,6}\\s+(.+)$");
    private static final Pattern LIST_ITEM = Pattern.compile("^(\\s*)([*\\-]+|\\.+)\\s+(.+)$");
    private static final Pattern ADMONITION = Pattern.compile(
            "^(NOTE|TIP|IMPORTANT|WARNING|CAUTION):\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern IMAGE = Pattern.compile("^image::([^\\[]+)\\[([^\\]]*)]$");
    private static final Pattern COLUMNS = Pattern.compile("\\bcols\\s*=\\s*[\"']([^\"']+)[\"']");

    public String render(String source, int fromLine, int toLine, long docId,
            Map<String, DocumentAsset> assets) {
        if (source == null || fromLine < 1 || toLine < fromLine) {
            return "";
        }
        String[] lines = source.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        int start = Math.min(lines.length, fromLine - 1);
        int end = Math.min(lines.length, toLine);
        if (start >= end) {
            return "";
        }
        Renderer renderer = new Renderer(docId, assets == null ? Map.of() : assets, lines, start, end);
        return renderer.render().strip();
    }

    private static final class Renderer {

        private final long docId;
        private final Map<String, DocumentAsset> assets;
        private final String[] lines;
        private final int end;
        private final StringBuilder html = new StringBuilder(2048);
        private int index;

        private Renderer(long docId, Map<String, DocumentAsset> assets, String[] lines, int start,
                int end) {
            this.docId = docId;
            this.assets = assets;
            this.lines = lines;
            this.index = start;
            this.end = end;
        }

        private String render() {
            String pendingCaption = null;
            String pendingLanguage = "";
            Integer pendingColumns = null;
            while (index < end) {
                String raw = lines[index];
                String trimmed = raw.strip();
                if (trimmed.isEmpty()) {
                    index++;
                    continue;
                }
                if (trimmed.startsWith("////")) {
                    skipCommentBlock();
                    continue;
                }
                if (trimmed.startsWith("//")) {
                    index++;
                    continue;
                }
                if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                    Matcher columns = COLUMNS.matcher(trimmed);
                    if (columns.find()) {
                        pendingColumns = countColumns(columns.group(1));
                    }
                    if (trimmed.matches("^\\[source(?:,.*)?]$")) {
                        Matcher language = Pattern.compile("^\\[source(?:,\\s*([^,\\]]+))?.*]$")
                                .matcher(trimmed);
                        if (language.matches()) {
                            pendingLanguage = language.group(1) == null ? ""
                                    : language.group(1).strip();
                        }
                    }
                    index++;
                    continue;
                }
                if (isBlockTitle(trimmed)) {
                    pendingCaption = trimmed.substring(1).strip();
                    index++;
                    continue;
                }
                Matcher heading = HEADING.matcher(trimmed);
                if (heading.matches()) {
                    int markerLength = 0;
                    while (markerLength < trimmed.length()
                            && trimmed.charAt(markerLength) == '=') {
                        markerLength++;
                    }
                    int level = Math.max(1, Math.min(6, markerLength));
                    int htmlLevel = Math.min(6, level + 2);
                    html.append("<h").append(htmlLevel).append(" class=\"source-heading\">")
                            .append(inline(heading.group(1)))
                            .append("</h").append(htmlLevel).append(">\n");
                    index++;
                    continue;
                }
                Matcher image = IMAGE.matcher(trimmed);
                if (image.matches()) {
                    renderImage(image.group(1).strip(), image.group(2), pendingCaption);
                    pendingCaption = null;
                    index++;
                    continue;
                }
                if (trimmed.startsWith("|===")) {
                    index++;
                    List<String> tableLines = new ArrayList<>();
                    while (index < end && !lines[index].strip().startsWith("|===")) {
                        tableLines.add(lines[index]);
                        index++;
                    }
                    if (index < end) {
                        index++;
                    }
                    renderTable(tableLines, pendingColumns, pendingCaption);
                    pendingColumns = null;
                    pendingCaption = null;
                    continue;
                }
                if (isDelimited(trimmed)) {
                    String fence = trimmed;
                    index++;
                    List<String> body = new ArrayList<>();
                    while (index < end && !lines[index].strip().equals(fence)) {
                        body.add(lines[index]);
                        index++;
                    }
                    if (index < end) {
                        index++;
                    }
                    renderDelimited(fence, body, pendingLanguage, pendingCaption);
                    pendingLanguage = "";
                    pendingCaption = null;
                    continue;
                }
                if (trimmed.startsWith("include::") || trimmed.startsWith("include-code::")) {
                    html.append("<div class=\"source-directive\"><code>")
                            .append(escape(trimmed)).append("</code></div>\n");
                    index++;
                    continue;
                }
                Matcher admonition = ADMONITION.matcher(trimmed);
                if (admonition.matches()) {
                    html.append("<div class=\"source-admonition\"><strong>")
                            .append(escape(admonition.group(1).toUpperCase(Locale.ROOT)))
                            .append("</strong> <span>").append(inline(admonition.group(2)))
                            .append("</span></div>\n");
                    index++;
                    continue;
                }
                Matcher list = LIST_ITEM.matcher(raw);
                if (list.matches()) {
                    renderList();
                    continue;
                }
                if (trimmed.contains("::") && !trimmed.startsWith("::")) {
                    int separator = trimmed.indexOf("::");
                    if (separator > 0 && separator + 2 < trimmed.length()) {
                        html.append("<dl class=\"source-description\"><dt>")
                                .append(inline(trimmed.substring(0, separator)))
                                .append("</dt><dd>")
                                .append(inline(trimmed.substring(separator + 2).strip()))
                                .append("</dd></dl>\n");
                        index++;
                        continue;
                    }
                }
                renderParagraph();
            }
            return html.toString();
        }

        private void skipCommentBlock() {
            index++;
            while (index < end && !lines[index].strip().startsWith("////")) {
                index++;
            }
            if (index < end) {
                index++;
            }
        }

        private void renderList() {
            html.append("<div class=\"source-list\">\n");
            while (index < end) {
                String raw = lines[index];
                String trimmed = raw.strip();
                if (trimmed.isEmpty() || trimmed.startsWith("[") || trimmed.startsWith("//")
                        || isDelimited(trimmed) || trimmed.startsWith("|===")
                        || IMAGE.matcher(trimmed).matches()) {
                    break;
                }
                Matcher item = LIST_ITEM.matcher(raw);
                if (!item.matches()) {
                    break;
                }
                int depth = Math.max(1, Math.min(6,
                        item.group(1).length() / 2 + item.group(2).length()));
                String marker = item.group(2).substring(0, 1);
                html.append("<div class=\"source-list-item\" data-source-depth=\"")
                        .append(depth).append("\"><span class=\"source-list-marker\">")
                        .append(escape(marker)).append("</span><span>")
                        .append(inline(item.group(3))).append("</span></div>\n");
                index++;
            }
            html.append("</div>\n");
        }

        private void renderParagraph() {
            List<String> paragraph = new ArrayList<>();
            while (index < end) {
                String raw = lines[index];
                String trimmed = raw.strip();
                if (trimmed.isEmpty() || isBlockStart(raw, trimmed)) {
                    break;
                }
                paragraph.add(trimmed);
                index++;
            }
            if (!paragraph.isEmpty()) {
                html.append("<p class=\"source-paragraph\">")
                        .append(inline(String.join(" ", paragraph))).append("</p>\n");
            }
        }

        private static boolean isBlockStart(String raw, String trimmed) {
            return trimmed.startsWith("//") || (trimmed.startsWith("[") && trimmed.endsWith("]"))
                    || isBlockTitle(trimmed) || HEADING.matcher(trimmed).matches()
                    || IMAGE.matcher(trimmed).matches() || trimmed.startsWith("|===")
                    || isDelimited(trimmed) || trimmed.startsWith("include::")
                    || trimmed.startsWith("include-code::")
                    || ADMONITION.matcher(trimmed).matches()
                    || LIST_ITEM.matcher(raw).matches();
        }

        private void renderDelimited(String fence, List<String> body, String language,
                String caption) {
            String text = String.join("\n", body);
            if (fence.startsWith("-")) {
                html.append("<pre class=\"code-block source-code\"><code");
                if (!language.isBlank()) {
                    html.append(" class=\"language-").append(escape(language)).append("\"");
                }
                html.append('>').append(escape(text)).append("</code></pre>\n");
                return;
            }
            if (fence.startsWith(".")) {
                html.append("<pre class=\"source-literal\"><code>").append(escape(text))
                        .append("</code></pre>\n");
                return;
            }
            String css = fence.startsWith("*") ? "source-sidebar"
                    : fence.startsWith("_") ? "source-quote" : "source-example";
            html.append("<div class=\"").append(css).append("\">");
            if (caption != null && !caption.isBlank()) {
                html.append("<p class=\"source-caption\">").append(inline(caption)).append("</p>");
            }
            html.append("<pre>").append(escape(text)).append("</pre></div>\n");
        }

        private void renderImage(String target, String attributes, String caption) {
            String alt = imageAlt(attributes);
            String key = SourceAssetService.normalizeTarget(target);
            DocumentAsset asset = key == null ? null : assets.get(key);
            if (asset == null) {
                html.append("<div class=\"source-image-missing\"><span>Image: ")
                        .append(escape(alt.isBlank() ? target : alt))
                        .append("</span> <code>").append(escape(target)).append("</code></div>\n");
                return;
            }
            String label = caption == null || caption.isBlank() ? alt : caption;
            String url = "/document/" + docId + "/asset?path="
                    + URLEncoder.encode(asset.logicalPath(), StandardCharsets.UTF_8)
                            .replace("+", "%20");
            html.append("<figure class=\"source-figure\"><img src=\"").append(escape(url))
                    .append("\" alt=\"").append(escape(label)).append("\" loading=\"lazy\">");
            if (!label.isBlank()) {
                html.append("<figcaption>").append(inline(label)).append("</figcaption>");
            }
            html.append("</figure>\n");
        }

        private void renderTable(List<String> tableLines, Integer requestedColumns,
                String caption) {
            int columns = requestedColumns != null && requestedColumns > 0
                    ? requestedColumns
                    : inferColumns(tableLines);
            List<List<String>> rows = parseRows(tableLines, Math.max(1, columns));
            if (rows.isEmpty()) {
                html.append("<pre class=\"source-literal\"><code>")
                        .append(escape(String.join("\n", tableLines))).append("</code></pre>\n");
                return;
            }
            int width = rows.stream().mapToInt(List::size).max().orElse(1);
            html.append("<div class=\"table-wrap source-table-wrap\"><table class=\"data-table\">\n");
            List<String> header = rows.get(0);
            html.append("<thead><tr>");
            for (int i = 0; i < width; i++) {
                html.append("<th>").append(inline(i < header.size() ? header.get(i) : ""))
                        .append("</th>");
            }
            html.append("</tr></thead>\n");
            if (rows.size() > 1) {
                html.append("<tbody>\n");
                for (int r = 1; r < rows.size(); r++) {
                    List<String> row = rows.get(r);
                    html.append("<tr>");
                    for (int i = 0; i < width; i++) {
                        html.append("<td>").append(inline(i < row.size() ? row.get(i) : ""))
                                .append("</td>");
                    }
                    html.append("</tr>\n");
                }
                html.append("</tbody>\n");
            }
            html.append("</table>");
            if (caption != null && !caption.isBlank()) {
                html.append("<p class=\"source-caption\">").append(inline(caption)).append("</p>");
            }
            html.append("</div>\n");
        }

        private static int inferColumns(List<String> tableLines) {
            for (String raw : tableLines) {
                String line = raw.strip();
                if (line.isEmpty() || !line.contains("|")) {
                    continue;
                }
                List<String> cells = splitCells(line);
                if (cells.size() > 1) {
                    return cells.size();
                }
            }
            return 1;
        }

        /**
         * Handles both one-row-per-line tables and Spring's one-cell-per-line
         * form. A cell stays open until the inferred column budget is full.
         */
        private static List<List<String>> parseRows(List<String> tableLines, int columns) {
            List<List<String>> rows = new ArrayList<>();
            List<String> row = new ArrayList<>();
            StringBuilder cell = null;
            int width = Math.max(1, columns);
            for (String raw : tableLines) {
                String line = raw.strip();
                if (line.isEmpty()) {
                    if (cell != null) {
                        cell.append(' ');
                    }
                    continue;
                }
                if (!line.startsWith("|")) {
                    if (cell != null) {
                        cell.append(' ').append(line);
                    }
                    continue;
                }
                List<Integer> bars = bars(line);
                int position = 0;
                for (int i = 0; i < bars.size(); i++) {
                    int bar = bars.get(i);
                    String segment = line.substring(position, bar);
                    if (cell == null) {
                        cell = new StringBuilder(segment);
                    } else {
                        cell.append(segment);
                        row.add(inlineText(cell.toString()));
                        cell = null;
                        if (row.size() >= width) {
                            rows.add(row);
                            row = new ArrayList<>();
                        }
                    }
                    position = bar + 1;
                    boolean last = i == bars.size() - 1 && line.substring(position).isBlank();
                    if (cell == null && !last) {
                        cell = new StringBuilder();
                    }
                }
                if (cell != null) {
                    cell.append(line.substring(position));
                }
            }
            if (cell != null) {
                row.add(inlineText(cell.toString()));
            }
            if (!row.isEmpty()) {
                while (row.size() < width) {
                    row.add("");
                }
                rows.add(row);
            }
            return rows;
        }

        private static List<Integer> bars(String line) {
            List<Integer> bars = new ArrayList<>();
            for (int i = 0; i < line.length(); i++) {
                if (line.charAt(i) == '|' && (i == 0 || line.charAt(i - 1) != '\\')) {
                    bars.add(i);
                }
            }
            return bars;
        }

        private static List<String> splitCells(String line) {
            List<Integer> bars = bars(line);
            List<String> cells = new ArrayList<>();
            int position = 0;
            for (int bar : bars) {
                String cell = line.substring(position, bar).strip();
                if (!cell.isEmpty()) {
                    cells.add(cell);
                }
                position = bar + 1;
            }
            String tail = line.substring(position).strip();
            if (!tail.isEmpty()) {
                cells.add(tail);
            }
            return cells;
        }

        private static String inlineText(String value) {
            return value == null ? "" : value.strip();
        }

        private static boolean isBlockTitle(String trimmed) {
            return trimmed.startsWith(".") && trimmed.length() > 1
                    && !Character.isWhitespace(trimmed.charAt(1))
                    && Character.isUpperCase(trimmed.charAt(1));
        }

        private static boolean isDelimited(String trimmed) {
            return trimmed.matches("^-{4,}$") || trimmed.matches("^\\.{4,}$")
                    || trimmed.matches("^={4,}$") || trimmed.matches("^\\*{4,}$")
                    || trimmed.matches("^_{4,}$") || trimmed.matches("^\\+{4,}$");
        }

        private static int countColumns(String raw) {
            int count = 0;
            for (String part : raw.split(",")) {
                if (!part.isBlank()) {
                    count++;
                }
            }
            return count;
        }

        private static String imageAlt(String attributes) {
            if (attributes == null || attributes.isBlank()) {
                return "";
            }
            String first = attributes.split(",", 2)[0].strip();
            return first.replaceAll("[\"'\\[\\]]", "");
        }
    }

    static String inline(String value) {
        if (value == null || value.isBlank()) {
            return "";
        }
        String text = escape(value);
        text = text.replaceAll("`([^`]+)`", "<code>$1</code>");
        text = text.replaceAll("\\*\\*([^*]+)\\*\\*", "<strong>$1</strong>");
        text = text.replaceAll("\\*([^*]+)\\*", "<strong>$1</strong>");
        text = text.replaceAll("__([^_]+)__", "<em>$1</em>");
        text = text.replaceAll("_([^_]+)_", "<em>$1</em>");
        text = text.replaceAll("\\+([^+]+)\\+", "<code>$1</code>");
        text = replaceLinks(text);
        text = text.replaceAll("<<[^,>]+(?:,([^>]+))?>>", "$1");
        text = text.replaceAll("\\[\\[[^\\]]+]]", "");
        return text;
    }

    /**
     * Only absolute http(s) targets become links. Relative targets stay plain
     * text so a source file cannot smuggle a {@code javascript:} URL into the
     * page.
     */
    private static String replaceLinks(String text) {
        Matcher matcher = Pattern.compile(
                "(?:link:)?(https?://[^\\s\\[]+)\\[([^\\]]*)]").matcher(text);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            String url = matcher.group(1);
            String label = matcher.group(2).isBlank() ? url : matcher.group(2);
            matcher.appendReplacement(result, Matcher.quoteReplacement(
                    "<a href=\"" + url + "\" rel=\"nofollow noopener\">" + label + "</a>"));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    static String escape(String value) {
        if (value == null) {
            return "";
        }
        StringBuilder out = new StringBuilder(value.length() + 16);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '&' -> out.append("&amp;");
                case '<' -> out.append("&lt;");
                case '>' -> out.append("&gt;");
                case '"' -> out.append("&quot;");
                case '\'' -> out.append("&#39;");
                default -> out.append(c);
            }
        }
        return out.toString();
    }
}
