package io.github.dkruempe.kb.ingest.parse;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.springframework.stereotype.Component;

/**
 * Lightweight AsciiDoc reader for public documentation repositories.
 *
 * <p>It deliberately does not embed a full Asciidoctor runtime. The parser covers
 * the constructs used by technical handbooks: document/section titles, anchors,
 * source/literal blocks, tables, lists, admonitions, includes/macros (which are
 * resolved to their visible text or dropped) and common inline markup.</p>
 */
@Component
public class AsciiDocParser implements DocumentParser {

    private static final Pattern DOCUMENT_TITLE = Pattern.compile("^=\\s+(.+)$");
    private static final Pattern HEADING = Pattern.compile("^(={2,6})\\s+(.+)$");
    private static final Pattern ANCHOR = Pattern.compile("^\\[\\[([^\\]]+)]]$|^\\[#([^\\]]+)].*$");
    private static final Pattern LIST_ITEM = Pattern.compile("^(\\s*)([*\\-]+|\\.+)\\s+(.+)$");
    private static final Pattern ADMONITION = Pattern.compile(
            "^(NOTE|TIP|IMPORTANT|WARNING|CAUTION):\\s*(.*)$", Pattern.CASE_INSENSITIVE);
    private static final Pattern SOURCE_ATTRIBUTE = Pattern.compile(
            "^\\[source(?:,\\s*([^,\\]]+))?[^\\]]*]$");
    private static final Pattern INCLUDE = Pattern.compile("^include(?:-code)?::.*$");
    private static final Pattern IMAGE = Pattern.compile("^image::([^\\[]+)\\[([^\\]]*)]$");

    @Override
    public boolean supports(String mime, String uri) {
        String normalized = mime == null ? "" : mime.toLowerCase(Locale.ROOT).split(";", 2)[0].strip();
        if ("text/asciidoc".equals(normalized) || "text/x-asciidoc".equals(normalized)) {
            return true;
        }
        String lowerUri = uri == null ? "" : uri.toLowerCase(Locale.ROOT);
        return lowerUri.endsWith(".adoc") || lowerUri.endsWith(".asciidoc") || lowerUri.endsWith(".ad");
    }

    @Override
    public NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config) {
        String content = new String(raw.content(), StandardCharsets.UTF_8)
                .replace("\r\n", "\n").replace('\r', '\n');
        if (content.startsWith("\uFEFF")) {
            content = content.substring(1);
        }
        // File-based sources can resolve local includes/partials; remote and
        // attribute-based includes stay dropped like before.
        if (raw.sourcePath() != null && raw.assetRoot() != null) {
            content = AsciiDocIncludes.expand(content, raw.sourcePath(), raw.assetRoot());
        }

        Builder builder = new Builder(candidate);
        List<String> lines = content.lines().toList();

        boolean inCommentBlock = false;
        boolean inCode = false;
        String fence = "";
        StringBuilder code = new StringBuilder();
        String pendingLanguage = "";
        int codeStartLine = -1;

        boolean inTable = false;
        List<String> tableLines = new ArrayList<>();
        Integer pendingTableColumns = null;
        int tableStartLine = -1;

        String pendingAnchor = null;
        int pendingBlockStart = -1;

        for (int lineIndex = 0; lineIndex < lines.size(); lineIndex++) {
            int lineNo = lineIndex + 1;
            String rawLine = lines.get(lineIndex);
            String line = rawLine.stripTrailing();
            String trimmed = line.strip();

            if (inCommentBlock) {
                if (trimmed.equals("////") || trimmed.equals("/////")) {
                    inCommentBlock = false;
                }
                continue;
            }
            if (inCode) {
                if (isClosingFence(trimmed, fence)) {
                    builder.addCode(code.toString(), pendingLanguage, codeStartLine, lineNo);
                    code.setLength(0);
                    inCode = false;
                    pendingLanguage = "";
                    codeStartLine = -1;
                } else {
                    code.append(line).append('\n');
                }
                continue;
            }
            if (inTable) {
                if (trimmed.startsWith("|===")) {
                    builder.addTable(tableLines, pendingTableColumns, tableStartLine, lineNo);
                    tableLines.clear();
                    pendingTableColumns = null;
                    tableStartLine = -1;
                    inTable = false;
                } else {
                    tableLines.add(rawLine);
                }
                continue;
            }

            if (trimmed.isEmpty()) {
                builder.flushAll();
                pendingBlockStart = -1;
                continue;
            }
            if (trimmed.startsWith("////")) {
                inCommentBlock = true;
                builder.flushAll();
                pendingBlockStart = -1;
                continue;
            }
            if (trimmed.startsWith("//")) {
                continue;
            }
            if (trimmed.startsWith("|===")) {
                builder.flushAll();
                inTable = true;
                tableStartLine = pendingBlockStart > 0 ? pendingBlockStart : lineNo;
                pendingBlockStart = -1;
                tableLines.clear();
                continue;
            }
            if (isFence(trimmed)) {
                builder.flushAll();
                inCode = true;
                fence = trimmed;
                codeStartLine = pendingBlockStart > 0 ? pendingBlockStart : lineNo;
                pendingBlockStart = -1;
                code.setLength(0);
                continue;
            }
            Matcher sourceAttribute = SOURCE_ATTRIBUTE.matcher(trimmed);
            if (sourceAttribute.matches()) {
                pendingLanguage = sourceAttribute.group(1) == null ? "" : sourceAttribute.group(1).strip();
                if (pendingBlockStart < 0) {
                    pendingBlockStart = lineNo;
                }
                continue;
            }
            if (INCLUDE.matcher(trimmed).matches()) {
                continue;
            }

            Matcher documentTitle = DOCUMENT_TITLE.matcher(trimmed);
            if (documentTitle.matches()) {
                if (builder.documentTitle == null) {
                    builder.documentTitle = cleanInline(documentTitle.group(1));
                    pendingAnchor = null;
                } else {
                    builder.startSection(1, cleanInline(documentTitle.group(1)), pendingAnchor);
                    pendingAnchor = null;
                }
                pendingBlockStart = -1;
                continue;
            }
            Matcher heading = HEADING.matcher(trimmed);
            if (heading.matches()) {
                int level = Math.max(1, heading.group(1).length() - 1);
                builder.startSection(level, cleanInline(heading.group(2)), pendingAnchor);
                pendingAnchor = null;
                pendingBlockStart = -1;
                continue;
            }
            Matcher anchor = ANCHOR.matcher(trimmed);
            if (anchor.matches()) {
                pendingAnchor = anchor.group(1) != null ? anchor.group(1) : anchor.group(2);
                continue;
            }
            if (trimmed.startsWith("[") && trimmed.endsWith("]")) {
                Integer columns = parseColumnCount(trimmed);
                if (columns != null) {
                    pendingTableColumns = columns;
                }
                if (pendingBlockStart < 0) {
                    pendingBlockStart = lineNo;
                }
                continue; // block attribute (role, cols, options, ...)
            }
            if (isAttributeLine(trimmed) || isConditional(trimmed)) {
                continue;
            }
            if (trimmed.equals("'''") || trimmed.equals("***") || trimmed.equals("---")) {
                builder.flushAll();
                pendingBlockStart = -1;
                continue;
            }

            Matcher image = IMAGE.matcher(trimmed);
            if (image.matches()) {
                String alt = cleanInline(image.group(2));
                if (!alt.isBlank()) {
                    int from = pendingBlockStart > 0 ? pendingBlockStart : lineNo;
                    builder.addProse("Image: " + alt, from, lineNo);
                }
                pendingBlockStart = -1;
                continue;
            }

            Matcher listItem = LIST_ITEM.matcher(line);
            if (listItem.matches()) {
                builder.flushProse();
                String item = cleanInline(listItem.group(3));
                if (!item.isBlank()) {
                    builder.addListItem(item, !listItem.group(1).isEmpty(), lineNo, lineNo);
                }
                pendingBlockStart = -1;
                continue;
            }
            if (builder.hasList() && !line.isEmpty() && Character.isWhitespace(line.charAt(0))) {
                builder.appendToLastListItem(cleanInline(trimmed), lineNo);
                continue;
            }

            Matcher admonition = ADMONITION.matcher(trimmed);
            if (admonition.matches()) {
                builder.flushList();
                builder.addProse(admonition.group(1).toUpperCase(Locale.ROOT) + ": "
                        + cleanInline(admonition.group(2)), lineNo, lineNo);
                pendingBlockStart = -1;
                continue;
            }
            if (trimmed.startsWith("+") && trimmed.length() == 1) {
                continue;
            }
            if (trimmed.startsWith(".") && trimmed.length() > 1
                    && !Character.isWhitespace(trimmed.charAt(1))
                    && Character.isUpperCase(trimmed.charAt(1))) {
                if (pendingBlockStart < 0) {
                    pendingBlockStart = lineNo;
                }
                continue; // block title
            }

            builder.addProse(cleanInline(trimmed), lineNo, lineNo);
            pendingBlockStart = -1;
        }

        // Deliberately keep the old behaviour for an unterminated fence/table:
        // dropping the partial block preserves the existing chunk text, hash
        // and embedding for malformed documents. The source viewer still shows
        // the raw file.
        builder.finish(raw, config);
        if (builder.documentTitle == null && builder.sections.isEmpty()) {
            throw new MalformedDocumentException("AsciiDoc document contains no readable content");
        }
        return builder.toNormDoc(raw, config);
    }

    private static boolean isFence(String line) {
        return line.matches("^-{4,}$") || line.matches("^\\.{4,}$") || line.matches("^`{3,}$");
    }

    private static boolean isClosingFence(String line, String opening) {
        if (opening.isEmpty() || line.isEmpty() || line.charAt(0) != opening.charAt(0)) {
            return false;
        }
        return line.matches("^" + Pattern.quote(String.valueOf(opening.charAt(0))) + "{"
                + opening.length() + ",}$");
    }

    private static boolean isAttributeLine(String line) {
        return line.startsWith(":") && line.length() > 2 && line.indexOf(':', 1) > 0;
    }

    private static boolean isConditional(String line) {
        return line.startsWith("ifdef::") || line.startsWith("ifndef::")
                || line.startsWith("ifeval::") || line.startsWith("endif::");
    }

    private static Integer parseColumnCount(String attributeLine) {
        Matcher matcher = Pattern.compile("\\bcols\\s*=\\s*[\"']([^\"']+)[\"']")
                .matcher(attributeLine);
        if (!matcher.find()) {
            return null;
        }
        int columns = 0;
        for (String part : matcher.group(1).split(",")) {
            if (!part.isBlank()) {
                columns++;
            }
        }
        return columns > 0 ? columns : null;
    }

    static String cleanInline(String value) {
        if (value == null) {
            return "";
        }
        String text = value;
        text = replace(text, Pattern.compile("\\{[^{}\\s]+}\\[([^\\]]*)]"), m -> m.group(1));
        text = replace(text, Pattern.compile("\\{[^{}]+}"), m -> "");
        text = replace(text, Pattern.compile("javadoc:([^\\[\\s]+)\\[([^\\]]*)]"),
                m -> simpleClassName(m.group(1)));
        text = replace(text, Pattern.compile("xref:([^\\[\\s]+)\\[([^\\]]*)]"),
                m -> m.group(2).isBlank() ? pathLabel(m.group(1)) : m.group(2));
        text = replace(text, Pattern.compile("link:([^\\[\\s]+)\\[([^\\]]*)]"),
                m -> m.group(2).isBlank() ? m.group(1) : m.group(2));
        text = replace(text, Pattern.compile("https?://[^\\s\\[]+\\[([^\\]]*)]"),
                m -> m.group(1).isBlank() ? m.group().replaceFirst("\\[.*]$", "") : m.group(1));
        text = replace(text, Pattern.compile("<<([^,>]+)(?:,([^>]+))?>>"),
                m -> m.group(2) == null || m.group(2).isBlank() ? m.group(1) : m.group(2));
        text = replace(text, Pattern.compile("footnote:\\[([^\\]]*)]"), m -> m.group(1));
        text = replace(text, Pattern.compile("pass:\\[([^\\]]*)]"), m -> m.group(1));
        text = replace(text, Pattern.compile("\\*\\*([^*]+)\\*\\*"), m -> m.group(1));
        text = replace(text, Pattern.compile("\\*([^*]+)\\*"), m -> m.group(1));
        text = replace(text, Pattern.compile("__([^_]+)__"), m -> m.group(1));
        text = replace(text, Pattern.compile("_([^_]+)_"), m -> m.group(1));
        text = replace(text, Pattern.compile("\\+([^+]+)\\+"), m -> m.group(1));
        text = text.replace("`", "");
        text = text.replaceAll("\\[\\[[^\\]]+]]", "");
        return text.replaceAll("\\s+", " ").strip();
    }

    private static String replace(String input, Pattern pattern, Function<Matcher, String> replacement) {
        Matcher matcher = pattern.matcher(input);
        StringBuilder result = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(result, Matcher.quoteReplacement(replacement.apply(matcher)));
        }
        matcher.appendTail(result);
        return result.toString();
    }

    private static String simpleClassName(String className) {
        String cleaned = className.strip();
        int lastDot = cleaned.lastIndexOf('.');
        return lastDot >= 0 ? cleaned.substring(lastDot + 1) : cleaned;
    }

    private static String pathLabel(String path) {
        String label = path;
        int hash = label.indexOf('#');
        if (hash >= 0) {
            label = label.substring(hash + 1);
        }
        int slash = label.lastIndexOf('/');
        if (slash >= 0) {
            label = label.substring(slash + 1);
        }
        return label.replaceAll("\\.(adoc|asciidoc|html?)$", "");
    }

    private static final class Builder {

        private final IngestCandidate candidate;
        private final List<NormSection> sections = new ArrayList<>();
        private final List<NormBlock> blocks = new ArrayList<>();
        private final List<NormSection.BlockSource> blockSources = new ArrayList<>();
        private final List<String> prose = new ArrayList<>();
        private final List<String> listItems = new ArrayList<>();

        private int proseFrom = -1;
        private int proseTo = -1;
        private int listFrom = -1;
        private int listTo = -1;

        private String documentTitle;
        private int sectionLevel = 1;
        private String sectionHeading = "";
        private String sectionAnchor;

        private Builder(IngestCandidate candidate) {
            this.candidate = candidate;
        }

        private void addProse(String text, int from, int to) {
            if (text == null || text.isBlank()) {
                return;
            }
            prose.add(text);
            proseFrom = proseFrom < 0 ? from : Math.min(proseFrom, from);
            proseTo = Math.max(proseTo, to);
        }

        private void flushProse() {
            if (!prose.isEmpty()) {
                blocks.add(new NormBlock.Prose(String.join(" ", prose)));
                blockSources.add(new NormSection.BlockSource(
                        proseFrom < 0 ? null : proseFrom, proseTo < 0 ? null : proseTo));
                prose.clear();
                proseFrom = -1;
                proseTo = -1;
            }
        }

        private void addListItem(String item, boolean nested, int from, int to) {
            if (nested && !listItems.isEmpty()) {
                listItems.set(listItems.size() - 1, listItems.get(listItems.size() - 1) + " " + item);
            } else {
                listItems.add(item);
            }
            listFrom = listFrom < 0 ? from : Math.min(listFrom, from);
            listTo = Math.max(listTo, to);
        }

        private void appendToLastListItem(String continuation, int line) {
            if (!listItems.isEmpty() && !continuation.isBlank()) {
                listItems.set(listItems.size() - 1,
                        listItems.get(listItems.size() - 1) + " " + continuation);
                listTo = Math.max(listTo, line);
            }
        }

        private boolean hasList() {
            return !listItems.isEmpty();
        }

        private void flushList() {
            if (!listItems.isEmpty()) {
                blocks.add(new NormBlock.ListItems(List.copyOf(listItems)));
                blockSources.add(new NormSection.BlockSource(
                        listFrom < 0 ? null : listFrom, listTo < 0 ? null : listTo));
                listItems.clear();
                listFrom = -1;
                listTo = -1;
            }
        }

        private void flushAll() {
            flushProse();
            flushList();
        }

        private void addCode(String code, String language, int from, int to) {
            String text = code.stripTrailing();
            if (!text.isBlank()) {
                blocks.add(new NormBlock.Code(text, language == null ? "" : language));
                blockSources.add(new NormSection.BlockSource(from, to));
            }
        }

        private void addTable(List<String> tableLines, Integer requestedColumns, int from, int to) {
            int columns = requestedColumns != null && requestedColumns > 0
                    ? requestedColumns
                    : inferColumns(tableLines);
            List<List<String>> rows = parseTableRows(tableLines, columns);
            if (rows.isEmpty()) {
                return;
            }
            columns = rows.stream().mapToInt(List::size).max().orElse(0);
            if (columns == 0) {
                return;
            }
            StringBuilder markdown = new StringBuilder();
            appendRow(markdown, rows.get(0), columns);
            markdown.append("|");
            for (int i = 0; i < columns; i++) {
                markdown.append(" --- |");
            }
            markdown.append('\n');
            for (int i = 1; i < rows.size(); i++) {
                appendRow(markdown, rows.get(i), columns);
            }
            flushAll();
            blocks.add(new NormBlock.Table(markdown.toString().strip()));
            blockSources.add(new NormSection.BlockSource(from, to));
        }

        /**
         * AsciiDoc tables allow multiple cells on one line ({@code |A |B}) and
         * one cell per line. The old line-by-line split treated every physical
         * line as a row, so Spring's one-cell-per-line tables became a column
         * of single-cell rows. This parser keeps a cell open across line breaks
         * and only starts a new row when the column budget is full.
         */
        private static List<List<String>> parseTableRows(List<String> tableLines, int columns) {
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
                List<Integer> bars = unescapedBars(line);
                int position = 0;
                for (int i = 0; i < bars.size(); i++) {
                    int bar = bars.get(i);
                    String segment = line.substring(position, bar);
                    if (cell == null) {
                        cell = new StringBuilder(stripCellSpecifier(segment));
                    } else {
                        cell.append(segment);
                        row.add(cleanInline(cell.toString()));
                        cell = null;
                        if (row.size() >= width) {
                            rows.add(row);
                            row = new ArrayList<>();
                        }
                    }
                    position = bar + 1;
                    boolean lastBar = i == bars.size() - 1
                            && line.substring(position).isBlank();
                    if (cell == null && !lastBar) {
                        cell = new StringBuilder();
                    }
                }
                if (cell != null) {
                    cell.append(line.substring(position));
                } else if (position < line.length() && !row.isEmpty()) {
                    int last = row.size() - 1;
                    row.set(last, (row.get(last) + " " + line.substring(position)).strip());
                }
            }
            if (cell != null) {
                row.add(cleanInline(cell.toString()));
            }
            if (!row.isEmpty()) {
                while (row.size() < width) {
                    row.add("");
                }
                rows.add(row);
            }
            return rows;
        }

        private static int inferColumns(List<String> tableLines) {
            for (String raw : tableLines) {
                String line = raw.strip();
                if (line.isEmpty() || !line.contains("|")) {
                    continue;
                }
                int bars = unescapedBars(line).size();
                if (line.endsWith("|")) {
                    bars--;
                }
                return Math.max(1, bars);
            }
            return 1;
        }

        private static List<Integer> unescapedBars(String line) {
            List<Integer> bars = new ArrayList<>();
            for (int i = 0; i < line.length(); i++) {
                if (line.charAt(i) == '|' && (i == 0 || line.charAt(i - 1) != '\\')) {
                    bars.add(i);
                }
            }
            return bars;
        }

        private static String stripCellSpecifier(String segment) {
            String value = segment.strip();
            if (value.matches("\\d+\\+?") || value.matches("\\.\\d+\\+?")
                    || value.matches("[a-zA-Z]")) {
                return "";
            }
            return value;
        }

        private static void appendRow(StringBuilder target, List<String> row, int columns) {
            target.append("|");
            for (int i = 0; i < columns; i++) {
                String cell = i < row.size() ? row.get(i) : "";
                target.append(' ').append(cell.replace("|", "\\|").replace('\n', ' ')).append(" |");
            }
            target.append('\n');
        }

        private void startSection(int level, String heading, String anchor) {
            flushAll();
            addSectionIfNotEmpty();
            sectionLevel = Math.max(1, Math.min(6, level));
            sectionHeading = heading;
            sectionAnchor = anchor;
        }

        private void addSectionIfNotEmpty() {
            if (!blocks.isEmpty() || (sectionHeading != null && !sectionHeading.isBlank())) {
                sections.add(new NormSection(sectionLevel, sectionHeading, sectionAnchor,
                        null, null, List.copyOf(blocks), List.of(), List.copyOf(blockSources)));
                blocks.clear();
                blockSources.clear();
            }
        }

        private void finish(RawDocument raw, SourceConfig config) {
            flushAll();
            addSectionIfNotEmpty();
            if (sections.isEmpty()) {
                String heading = documentTitle != null ? documentTitle : candidate.title();
                sections.add(new NormSection(1, heading, null, null, null, List.of()));
            }
        }

        private NormDoc toNormDoc(RawDocument raw, SourceConfig config) {
            String title = documentTitle;
            if (title == null || title.isBlank()) {
                title = candidate != null && candidate.title() != null ? candidate.title() : "Untitled";
            }
            return new NormDoc(
                    candidate != null ? candidate.externalId() : raw.uri(),
                    candidate != null ? candidate.uri() : raw.uri(),
                    title,
                    candidate != null ? candidate.product()
                            : config.product() != null ? config.product() : null,
                    candidate != null ? candidate.productVersion()
                            : config.version() != null ? config.version() : null,
                    candidate != null && candidate.lang() != null
                            ? candidate.lang() : config.lang(),
                    null,
                    raw.mime(),
                    sections);
        }
    }
}
