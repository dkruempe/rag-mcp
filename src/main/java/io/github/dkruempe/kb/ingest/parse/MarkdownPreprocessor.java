package io.github.dkruempe.kb.ingest.parse;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Removes Jekyll/Liquid templating from Markdown before CommonMark parsing.
 *
 * <p>The processor is stateless and fence-aware: fenced code blocks (``` and
 * ~~~) are copied verbatim, so Liquid tags and {@code #} comments inside them
 * stay untouched. Indented code blocks (four or more leading spaces) and inline
 * code spans (backtick runs) are likewise literal, so tags inside them are not
 * preprocessed. Only {@code {% ... %}} tags are handled; Jinja-style
 * {@code {{ ... }}} expressions outside fences are left intact.</p>
 *
 * <p>Single-line tags are replaced inline. Multi-line blocks (callouts,
 * details, configuration, raw) are detected at the start of a line and consume
 * their content up to the matching end tag; nesting is handled conservatively
 * so that no content is lost.</p>
 */
public final class MarkdownPreprocessor {

    private static final Set<String> CALLOUTS = Set.of("important", "note", "warning", "tip");

    /**
     * Upper bound for details/callout recursion. Deeper opening tags are
     * dropped and their content is kept at the current level, so a hostile
     * document cannot overflow the stack.
     */
    private static final int MAX_BLOCK_DEPTH = 32;

    /** Shared empty mask for lines without any backtick. */
    private static final boolean[] NO_CODE_SPANS = new boolean[0];

    private static final Pattern TITLE_ATTRIBUTE = Pattern.compile(
            "title\\s*=\\s*(?:\"([^\"]*)\"|'([^']*)')");

    private static final Pattern TAG_NAME = Pattern.compile(
            "\\{%-?\\s*([A-Za-z_][A-Za-z0-9_]*)\\s*-?%\\}");

    /** A Markdown list item marker at the start of a line (indent + marker + space). */
    private static final Pattern LIST_ITEM = Pattern.compile(
            "^( *)(?:[-*+]|\\d+[.)])[ \\t]+");

    private MarkdownPreprocessor() {
    }

    /** Replaces Liquid/Jekyll tags with their plain-text meaning. */
    public static String preprocess(String markdown) {
        if (markdown == null || markdown.isEmpty()) {
            return markdown;
        }
        if (markdown.indexOf("{%") < 0) {
            // No tag to transform: keep the exact bytes so unrelated Markdown
            // does not churn its chunk hash.
            return markdown;
        }
        List<String> lines = transform(Arrays.asList(markdown.split("\n", -1)));
        return String.join("\n", lines);
    }

    private static List<String> transform(List<String> lines) {
        return transform(lines, 0);
    }

    private static List<String> transform(List<String> lines, int depth) {
        List<String> out = new ArrayList<>(lines.size());
        // One pass over the document: an open tag with no matching end tag
        // after it must not trigger a scan to EOF, otherwise many unclosed
        // tags degrade to O(n^2).
        Map<String, Integer> lastTagLine = scanTagLines(lines);
        Character fenceMarker = null;
        int fenceLength = 0;
        Integer listIndent = null;
        int index = 0;
        while (index < lines.size()) {
            String line = lines.get(index);
            if (fenceMarker != null) {
                out.add(line);
                if (isFenceCloser(line, fenceMarker, fenceLength, listIndent)) {
                    fenceMarker = null;
                }
                index++;
                continue;
            }
            listIndent = nextListIndent(line, listIndent);
            FenceOpen fence = fenceOpen(line, listIndent);
            if (fence != null) {
                out.add(line);
                fenceMarker = fence.marker();
                fenceLength = fence.length();
                index++;
                continue;
            }
            if (isIndentedCode(line, listIndent)) {
                out.add(line);
                index++;
                continue;
            }
            BlockOpen block = blockOpen(line);
            if (block != null) {
                if (depth >= MAX_BLOCK_DEPTH) {
                    // Depth cap: drop only the opening tag, keep the content in
                    // this frame instead of recursing further.
                    index++;
                    continue;
                }
                Integer endLine = lastTagLine.get(block.endTag());
                if (endLine == null || endLine <= index) {
                    // Unclosed block: drop only the opening tag, keep the content.
                    index++;
                    continue;
                }
                BlockEnd end = findBlockEnd(lines, index + 1, block.endTag(), listIndent);
                if (end == null) {
                    // Unclosed block: drop only the opening tag, keep the content.
                    index++;
                    continue;
                }
                List<String> inner = new ArrayList<>(lines.subList(index + 1, end.lineIndex()));
                if (!end.prefix().isBlank()) {
                    inner.add(end.prefix());
                }
                emitBlock(block, inner, out, depth);
                index = end.lineIndex() + 1;
                if (!end.suffix().isBlank()) {
                    out.add(processInline(end.suffix()));
                }
                continue;
            }
            out.add(processInline(line));
            index++;
        }
        while (!out.isEmpty() && out.get(out.size() - 1).isBlank()) {
            out.remove(out.size() - 1);
        }
        return out;
    }

    // ------------------------------------------------------------------
    // Multi-line blocks
    // ------------------------------------------------------------------

    private static BlockOpen blockOpen(String line) {
        int start = leadingSpaces(line);
        if (start > 3 || !line.startsWith("{%", start)) {
            return null;
        }
        int close = line.indexOf("%}", start + 2);
        if (close < 0 || !line.substring(close + 2).isBlank()) {
            return null;
        }
        String tagText = stripDashes(line.substring(start + 2, close));
        String name = firstToken(tagText).toLowerCase(Locale.ROOT);
        String args = tagText.length() > name.length() ? tagText.substring(name.length()).strip() : "";
        String endTag = switch (name) {
            case "raw" -> "endraw";
            case "details" -> "enddetails";
            case "configuration" -> "endconfiguration";
            case "configuration_basic" -> "endconfiguration_basic";
            default -> CALLOUTS.contains(name) ? "end" + name : null;
        };
        return endTag == null ? null : new BlockOpen(name, args, endTag);
    }

    private static BlockEnd findBlockEnd(List<String> lines, int start, String endTag,
            Integer initialListIndent) {
        Pattern pattern = Pattern.compile("\\{%-?\\s*" + Pattern.quote(endTag) + "\\s*-?%\\}");
        Character fenceMarker = null;
        int fenceLength = 0;
        Integer listIndent = initialListIndent;
        for (int index = start; index < lines.size(); index++) {
            String line = lines.get(index);
            if (fenceMarker != null) {
                if (isFenceCloser(line, fenceMarker, fenceLength, listIndent)) {
                    fenceMarker = null;
                }
                continue;
            }
            listIndent = nextListIndent(line, listIndent);
            FenceOpen fence = fenceOpen(line, listIndent);
            if (fence != null) {
                fenceMarker = fence.marker();
                fenceLength = fence.length();
                continue;
            }
            if (isIndentedCode(line, listIndent)) {
                continue;
            }
            Matcher matcher = pattern.matcher(line);
            boolean[] codeSpan = codeSpanMask(line);
            while (matcher.find()) {
                if (isCodeSpan(codeSpan, matcher.start())) {
                    // A literal end tag inside a backtick span must not close
                    // the surrounding Liquid block.
                    continue;
                }
                return new BlockEnd(index, line.substring(0, matcher.start()).strip(),
                        line.substring(matcher.end()).strip());
            }
        }
        return null;
    }

    /**
     * Records the last line index of every tag name that occurs outside fenced
     * and indented code and outside inline code spans. A tag at or before the
     * opening line cannot close it.
     */
    private static Map<String, Integer> scanTagLines(List<String> lines) {
        Map<String, Integer> tagLines = new HashMap<>();
        Character fenceMarker = null;
        int fenceLength = 0;
        Integer listIndent = null;
        for (int index = 0; index < lines.size(); index++) {
            String line = lines.get(index);
            if (fenceMarker != null) {
                if (isFenceCloser(line, fenceMarker, fenceLength, listIndent)) {
                    fenceMarker = null;
                }
                continue;
            }
            listIndent = nextListIndent(line, listIndent);
            FenceOpen fence = fenceOpen(line, listIndent);
            if (fence != null) {
                fenceMarker = fence.marker();
                fenceLength = fence.length();
                continue;
            }
            if (isIndentedCode(line, listIndent)) {
                continue;
            }
            Matcher matcher = TAG_NAME.matcher(line);
            boolean[] codeSpan = codeSpanMask(line);
            while (matcher.find()) {
                if (!isCodeSpan(codeSpan, matcher.start())) {
                    tagLines.put(matcher.group(1), index);
                }
            }
        }
        return tagLines;
    }

    private static void emitBlock(BlockOpen block, List<String> inner, List<String> out, int depth) {
        switch (block.name()) {
            case "raw" -> {
                blank(out);
                out.addAll(inner);
                blank(out);
            }
            case "configuration", "configuration_basic" -> {
                // A longer fence keeps embedded ``` runs inside the block from
                // closing the YAML fence early.
                String fence = fenceFor(inner);
                blank(out);
                out.add(fence + "yaml");
                out.addAll(inner);
                out.add(fence);
                blank(out);
            }
            case "details" -> {
                String title = unquote(block.args());
                blank(out);
                if (!title.isBlank()) {
                    out.add("#### " + title);
                    blank(out);
                }
                out.addAll(transform(inner, depth + 1));
                blank(out);
            }
            default -> emitCallout(block.name(), transform(inner, depth + 1), out);
        }
    }

    private static void emitCallout(String name, List<String> content, List<String> out) {
        String label = name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
        blank(out);
        boolean first = true;
        for (String line : content) {
            if (line.isBlank()) {
                continue;
            }
            if (first) {
                out.add("> **" + label + ":** " + line);
                first = false;
            } else {
                out.add("> " + line);
            }
        }
        if (first) {
            out.add("> **" + label + ":**");
        }
        blank(out);
    }

    // ------------------------------------------------------------------
    // Inline tags
    // ------------------------------------------------------------------

    private static String processInline(String line) {
        if (line.indexOf("{%") < 0) {
            return line;
        }
        StringBuilder out = new StringBuilder(line.length());
        int index = 0;
        int length = line.length();
        while (index < length) {
            int open = line.indexOf("{%", index);
            int backtick = line.indexOf('`', index);
            if (backtick >= 0 && (open < 0 || backtick < open)) {
                // Code span content is literal; copy the whole span verbatim.
                int runEnd = backtick + 1;
                while (runEnd < length && line.charAt(runEnd) == '`') {
                    runEnd++;
                }
                int spanEnd = codeSpanEnd(line, runEnd, runEnd - backtick);
                out.append(line, index, spanEnd < 0 ? runEnd : spanEnd);
                index = spanEnd < 0 ? runEnd : spanEnd;
                continue;
            }
            if (open < 0) {
                out.append(line, index, length);
                break;
            }
            out.append(line, index, open);
            int close = line.indexOf("%}", open + 2);
            if (close < 0) {
                out.append(line.substring(open));
                break;
            }
            String tagText = stripDashes(line.substring(open + 2, close));
            String name = firstToken(tagText).toLowerCase(Locale.ROOT);
            String args = tagText.length() > name.length() ? tagText.substring(name.length()).strip() : "";
            int afterTag = close + 2;

            if ("raw".equals(name)) {
                Matcher end = endTag("endraw").matcher(line);
                end.region(afterTag, line.length());
                if (end.find()) {
                    out.append(line, afterTag, end.start());
                    afterTag = end.end();
                }
                index = afterTag;
            } else if (CALLOUTS.contains(name)) {
                Matcher end = endTag("end" + name).matcher(line);
                end.region(afterTag, line.length());
                if (end.find()) {
                    String content = line.substring(afterTag, end.start()).strip();
                    String label = name.substring(0, 1).toUpperCase(Locale.ROOT) + name.substring(1);
                    String prefix = out.toString().isBlank() ? "> " : "";
                    out.append(prefix).append("**").append(label).append(":**");
                    if (!content.isEmpty()) {
                        out.append(' ').append(content);
                    }
                    afterTag = end.end();
                }
                index = afterTag;
            } else if ("term".equals(name)) {
                out.append(unquote(args));
                index = afterTag;
            } else if ("my".equals(name)) {
                Matcher matcher = TITLE_ATTRIBUTE.matcher(args);
                if (matcher.find()) {
                    out.append(matcher.group(1) != null ? matcher.group(1) : matcher.group(2));
                }
                index = afterTag;
            } else {
                // icon, include, unknown tags and stray end tags carry no text.
                index = afterTag;
            }
        }
        return out.toString();
    }

    /**
     * Returns the index just past a closing backtick run of exactly
     * {@code runLength} starting at or after {@code from}, or {@code -1} when
     * the code span is never closed.
     */
    private static int codeSpanEnd(String line, int from, int runLength) {
        int index = from;
        while (index < line.length()) {
            if (line.charAt(index) != '`') {
                index++;
                continue;
            }
            int start = index;
            while (index < line.length() && line.charAt(index) == '`') {
                index++;
            }
            if (index - start == runLength) {
                return index;
            }
        }
        return -1;
    }

    /**
     * Marks every character that belongs to an inline backtick code span. A
     * tag whose opening delimiter starts inside such a span is literal text and
     * must not be treated as a block-delimiting tag.
     *
     * <p>All backtick runs are collected in one pass and indexed by run length,
     * so each opening run pairs with the next run of the same length without
     * rescanning the line. The previous repeated forward scan degraded to
     * O(n^2) on a single long line with many distinct run lengths.</p>
     */
    private static boolean[] codeSpanMask(String line) {
        if (line.indexOf('`') < 0) {
            return NO_CODE_SPANS;
        }
        int length = line.length();
        List<int[]> runs = new ArrayList<>();
        Map<Integer, List<Integer>> runsByLength = new HashMap<>();
        int index = 0;
        while (index < length) {
            if (line.charAt(index) != '`') {
                index++;
                continue;
            }
            int start = index;
            while (index < length && line.charAt(index) == '`') {
                index++;
            }
            runsByLength.computeIfAbsent(index - start, key -> new ArrayList<>()).add(runs.size());
            runs.add(new int[] {start, index});
        }
        boolean[] mask = new boolean[length];
        boolean[] consumed = new boolean[runs.size()];
        Map<Integer, Integer> cursors = new HashMap<>();
        for (int run = 0; run < runs.size(); run++) {
            if (consumed[run]) {
                continue;
            }
            int[] opener = runs.get(run);
            int runLength = opener[1] - opener[0];
            List<Integer> sameLength = runsByLength.get(runLength);
            int cursor = cursors.getOrDefault(runLength, 0);
            while (cursor < sameLength.size() && sameLength.get(cursor) <= run) {
                cursor++;
            }
            cursors.put(runLength, cursor);
            if (cursor >= sameLength.size()) {
                // No closing run of this exact length: the run stays literal.
                continue;
            }
            int closer = sameLength.get(cursor);
            int[] close = runs.get(closer);
            for (int mark = opener[0]; mark < close[1]; mark++) {
                mask[mark] = true;
            }
            for (int inner = run; inner <= closer; inner++) {
                consumed[inner] = true;
            }
            cursors.put(runLength, cursor + 1);
        }
        return mask;
    }

    /** A mask may be the shared empty array for lines without backticks. */
    private static boolean isCodeSpan(boolean[] mask, int index) {
        return index < mask.length && mask[index];
    }

    // ------------------------------------------------------------------
    // Fences
    // ------------------------------------------------------------------

    /** Fence just longer than the longest backtick run in {@code lines}. */
    private static String fenceFor(List<String> lines) {
        int longest = 0;
        for (String line : lines) {
            int run = 0;
            for (int index = 0; index < line.length(); index++) {
                if (line.charAt(index) == '`') {
                    run++;
                    longest = Math.max(longest, run);
                } else {
                    run = 0;
                }
            }
        }
        return "`".repeat(Math.max(3, longest + 1));
    }

    private static FenceOpen fenceOpen(String line, Integer listIndent) {
        int start = leadingSpaces(line);
        if (start > maxFenceIndent(listIndent) || start >= line.length()) {
            return null;
        }
        char marker = line.charAt(start);
        if (marker != '`' && marker != '~') {
            return null;
        }
        int run = 0;
        while (start + run < line.length() && line.charAt(start + run) == marker) {
            run++;
        }
        if (run < 3) {
            return null;
        }
        String info = line.substring(start + run);
        if (marker == '`' && info.indexOf('`') >= 0) {
            return null;
        }
        return new FenceOpen(marker, run);
    }

    private static boolean isFenceCloser(String line, char marker, int length,
            Integer listIndent) {
        int start = leadingSpaces(line);
        if (start > maxFenceIndent(listIndent)) {
            return false;
        }
        int run = 0;
        while (start + run < line.length() && line.charAt(start + run) == marker) {
            run++;
        }
        if (run < length) {
            return false;
        }
        return line.substring(start + run).isBlank();
    }

    /**
     * A fence may be indented up to three spaces past the current list item;
     * outside a list only three spaces are allowed.
     */
    private static int maxFenceIndent(Integer listIndent) {
        return listIndent == null ? 3 : listIndent + 3;
    }

    /**
     * Tracks the current list item indentation. A blank line ends the list
     * context, so a following four-space block is indented code again.
     */
    private static Integer nextListIndent(String line, Integer listIndent) {
        if (line.isBlank()) {
            return null;
        }
        Matcher matcher = LIST_ITEM.matcher(line);
        if (matcher.lookingAt()) {
            return matcher.group(1).length();
        }
        return listIndent;
    }

    private static int leadingSpaces(String line) {
        int spaces = 0;
        while (spaces < line.length() && line.charAt(spaces) == ' ') {
            spaces++;
        }
        return spaces;
    }

    /**
     * Four or more leading spaces start Markdown indented code, except on a
     * list continuation line: four spaces past the current item indent are
     * item content, not a code block.
     */
    private static boolean isIndentedCode(String line, Integer listIndent) {
        int spaces = leadingSpaces(line);
        if (spaces < 4) {
            return false;
        }
        return listIndent == null || spaces < listIndent + 4;
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static Pattern endTag(String name) {
        return Pattern.compile("\\{%-?\\s*" + Pattern.quote(name) + "\\s*-?%\\}");
    }

    private static String stripDashes(String tagText) {
        String text = tagText.strip();
        if (text.startsWith("-")) {
            text = text.substring(1).strip();
        }
        if (text.endsWith("-")) {
            text = text.substring(0, text.length() - 1).strip();
        }
        return text;
    }

    private static String firstToken(String text) {
        int end = 0;
        while (end < text.length() && !Character.isWhitespace(text.charAt(end))) {
            end++;
        }
        return text.substring(0, end);
    }

    private static String unquote(String value) {
        String text = value == null ? "" : value.strip();
        if (text.length() >= 2) {
            char first = text.charAt(0);
            char last = text.charAt(text.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return text.substring(1, text.length() - 1).strip();
            }
        }
        return text;
    }

    private static void blank(List<String> out) {
        if (!out.isEmpty() && !out.get(out.size() - 1).isBlank()) {
            out.add("");
        }
    }

    private record FenceOpen(char marker, int length) {
    }

    private record BlockOpen(String name, String args, String endTag) {
    }

    private record BlockEnd(int lineIndex, String prefix, String suffix) {
    }
}
