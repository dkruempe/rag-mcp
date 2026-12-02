package io.github.dkruempe.kb.eval;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Deterministic chunk-to-passage splitter for passage-level reranking.
 *
 * <p>Long chunks are a known weakness of the production rerank input, which is
 * only title plus heading. This splitter cuts a stored chunk at sentence
 * boundaries and packs the sentences into windows of two to three sentences or
 * roughly 80-120 whitespace tokens, so the cross-encoder sees a short, focused
 * piece of evidence instead of a whole section.
 *
 * <p>Code and table lines are never mixed with prose: an indented line, a line
 * with a tab or pipe, a SQL keyword line or a symbol-heavy line becomes its own
 * block. Blocks longer than the token budget are cut at word boundaries, never
 * mid-word. The result is a pure function of the input text: every
 * {@link Passage#text()} is exactly {@code text.substring(charStart, charEnd)}.
 */
public final class PassageSplitter {

    /** Upper bound per chunk; chunks are ~350 tokens, so the cap is rarely hit. */
    public static final int MAX_PASSAGES = 8;
    /** A window closes once it reaches this many whitespace tokens. */
    public static final int MIN_WINDOW_TOKENS = 80;
    /** Hard token budget per window; longer sentences are split at word boundaries. */
    public static final int MAX_WINDOW_TOKENS = 120;
    /** A window never holds more than this many sentences. */
    public static final int MAX_WINDOW_SENTENCES = 3;

    /** SQL-ish line starts; matched case-insensitively against the first token. */
    private static final Set<String> CODE_KEYWORDS = Set.of(
            "select", "insert", "update", "delete", "merge", "create", "alter", "drop",
            "truncate", "exec", "execute", "call", "declare", "begin", "commit",
            "rollback", "grant", "revoke", "values", "import", "package");

    /** Periods after these tokens do not end a sentence. */
    private static final Set<String> ABBREVIATIONS = Set.of(
            "e.g.", "i.e.", "etc.", "vs.", "cf.", "approx.", "fig.", "no.", "al.", "resp.");

    private static final String SYMBOLS = "{}[]()=<>|;";

    private PassageSplitter() {
    }

    /** One passage with half-open character offsets into the source text. */
    public record Passage(String text, int charStart, int charEnd) {
    }

    /**
     * Splits {@code text} into at most {@link #MAX_PASSAGES} windows. Empty or
     * blank input yields an empty list; the returned offsets always address the
     * original string.
     */
    public static List<Passage> split(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<Unit> units = units(text);
        List<Passage> passages = new ArrayList<>();
        List<Unit> window = new ArrayList<>();
        int windowTokens = 0;
        for (Unit unit : units) {
            if (unit.structural()) {
                flushWindow(text, window, passages);
                windowTokens = 0;
                appendBounded(text, unit.passage(), passages);
                continue;
            }
            if (unit.tokens() > MAX_WINDOW_TOKENS) {
                flushWindow(text, window, passages);
                windowTokens = 0;
                appendBounded(text, unit.passage(), passages);
                continue;
            }
            if (!window.isEmpty() && windowTokens + unit.tokens() > MAX_WINDOW_TOKENS) {
                flushWindow(text, window, passages);
                windowTokens = 0;
            }
            window.add(unit);
            windowTokens += unit.tokens();
            if (window.size() >= MAX_WINDOW_SENTENCES || windowTokens >= MIN_WINDOW_TOKENS) {
                flushWindow(text, window, passages);
                windowTokens = 0;
            }
        }
        flushWindow(text, window, passages);
        if (passages.size() <= MAX_PASSAGES) {
            return List.copyOf(passages);
        }
        return List.copyOf(passages.subList(0, MAX_PASSAGES));
    }

    /**
     * Atomic sentence/line blocks before windowing. Package-private so tests can
     * assert the sentence boundaries without depending on the packing.
     */
    static List<Passage> sentences(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<Passage> out = new ArrayList<>();
        for (Unit unit : units(text)) {
            out.add(unit.passage());
        }
        return List.copyOf(out);
    }

    private static List<Unit> units(String text) {
        List<Unit> out = new ArrayList<>();
        int lineStart = 0;
        while (lineStart <= text.length()) {
            int lineEnd = text.indexOf('\n', lineStart);
            if (lineEnd < 0) {
                lineEnd = text.length();
            }
            String line = text.substring(lineStart, lineEnd);
            if (!line.isBlank()) {
                if (isStructural(line)) {
                    Passage block = span(text, lineStart, lineEnd);
                    if (block != null) {
                        out.add(new Unit(block, tokens(block.text()), true));
                    }
                } else {
                    sentenceSpans(text, lineStart, lineEnd, out);
                }
            }
            if (lineEnd >= text.length()) {
                break;
            }
            lineStart = lineEnd + 1;
        }
        return out;
    }

    /** Splits one prose line at sentence terminators and at the line break. */
    private static void sentenceSpans(String text, int start, int end, List<Unit> out) {
        int sentenceStart = -1;
        int index = start;
        while (index < end) {
            char character = text.charAt(index);
            if (sentenceStart < 0) {
                if (!Character.isWhitespace(character)) {
                    sentenceStart = index;
                }
                index++;
                continue;
            }
            if (isTerminator(character)) {
                int terminatorEnd = index + 1;
                while (terminatorEnd < end && isTerminator(text.charAt(terminatorEnd))) {
                    terminatorEnd++;
                }
                boolean atBoundary = terminatorEnd >= end
                        || Character.isWhitespace(text.charAt(terminatorEnd));
                if (atBoundary
                        && !(character == '.' && isProtectedPeriod(text, sentenceStart, index))) {
                    Passage sentence = span(text, sentenceStart, terminatorEnd);
                    if (sentence != null) {
                        out.add(new Unit(sentence, tokens(sentence.text()), false));
                    }
                    sentenceStart = -1;
                }
                index = terminatorEnd;
                continue;
            }
            index++;
        }
        if (sentenceStart >= 0) {
            Passage tail = span(text, sentenceStart, end);
            if (tail != null) {
                out.add(new Unit(tail, tokens(tail.text()), false));
            }
        }
    }

    /**
     * True for periods that are part of an abbreviation or an initial, e.g.
     * "e.g." or "J. Smith", not a sentence end.
     */
    private static boolean isProtectedPeriod(String text, int sentenceStart, int dot) {
        int tokenStart = dot;
        while (tokenStart > sentenceStart) {
            char previous = text.charAt(tokenStart - 1);
            if (Character.isLetterOrDigit(previous) || previous == '.') {
                tokenStart--;
            } else {
                break;
            }
        }
        String token = text.substring(tokenStart, dot + 1);
        if (token.length() == 2 && Character.isUpperCase(token.charAt(0))) {
            return true;
        }
        return ABBREVIATIONS.contains(token.toLowerCase(Locale.ROOT));
    }

    private static boolean isTerminator(char character) {
        return character == '.' || character == '!' || character == '?';
    }

    /**
     * Code/table heuristic. Deliberately conservative: an indented line, a tab,
     * a leading pipe/brace/comment marker, a SQL keyword line or a high symbol
     * ratio is treated as structure and never merged with prose.
     */
    private static boolean isStructural(String line) {
        String trimmed = line.strip();
        if (trimmed.isEmpty()) {
            return false;
        }
        if (Character.isWhitespace(line.charAt(0))) {
            return true;
        }
        if (line.indexOf('\t') >= 0) {
            return true;
        }
        if (trimmed.startsWith("|") || trimmed.startsWith("{") || trimmed.startsWith("}")
                || trimmed.startsWith("//") || trimmed.startsWith("/*")
                || trimmed.startsWith("*/") || trimmed.startsWith("--")) {
            return true;
        }
        String first = firstToken(trimmed).toLowerCase(Locale.ROOT);
        if (CODE_KEYWORDS.contains(first)) {
            return true;
        }
        int symbols = 0;
        int visible = 0;
        for (int index = 0; index < trimmed.length(); index++) {
            char character = trimmed.charAt(index);
            if (Character.isWhitespace(character)) {
                continue;
            }
            visible++;
            if (SYMBOLS.indexOf(character) >= 0) {
                symbols++;
            }
        }
        return visible > 0 && symbols * 6 >= visible;
    }

    private static String firstToken(String line) {
        int end = 0;
        while (end < line.length() && !Character.isWhitespace(line.charAt(end))) {
            end++;
        }
        return line.substring(0, end);
    }

    /** Trimmed span with exact offsets; null when nothing but whitespace remains. */
    private static Passage span(String text, int start, int end) {
        int from = start;
        while (from < end && Character.isWhitespace(text.charAt(from))) {
            from++;
        }
        int to = end;
        while (to > from && Character.isWhitespace(text.charAt(to - 1))) {
            to--;
        }
        if (from >= to) {
            return null;
        }
        return new Passage(text.substring(from, to), from, to);
    }

    /**
     * Merges the queued sentences into one window. Offsets span the first to the
     * last sentence, so the window text is the verbatim source slice.
     */
    private static void flushWindow(String text, List<Unit> window, List<Passage> out) {
        if (window.isEmpty()) {
            return;
        }
        int start = window.get(0).passage().charStart();
        int end = window.get(window.size() - 1).passage().charEnd();
        out.add(new Passage(text.substring(start, end), start, end));
        window.clear();
    }

    /** Adds a block, cutting it at word boundaries when it exceeds the budget. */
    private static void appendBounded(String text, Passage block, List<Passage> out) {
        if (tokens(block.text()) <= MAX_WINDOW_TOKENS) {
            out.add(block);
            return;
        }
        List<int[]> words = wordSpans(text, block.charStart(), block.charEnd());
        int index = 0;
        while (index < words.size()) {
            int last = Math.min(words.size() - 1, index + MAX_WINDOW_TOKENS - 1);
            out.add(new Passage(text.substring(words.get(index)[0], words.get(last)[1]),
                    words.get(index)[0], words.get(last)[1]));
            index = last + 1;
        }
    }

    /** Half-open offsets of whitespace-delimited words inside {@code [start, end)}. */
    private static List<int[]> wordSpans(String text, int start, int end) {
        List<int[]> words = new ArrayList<>();
        int index = start;
        while (index < end) {
            while (index < end && Character.isWhitespace(text.charAt(index))) {
                index++;
            }
            if (index >= end) {
                break;
            }
            int wordStart = index;
            while (index < end && !Character.isWhitespace(text.charAt(index))) {
                index++;
            }
            words.add(new int[] {wordStart, index});
        }
        return words;
    }

    /** Whitespace token count, matching the rerank budget's word definition. */
    static int tokens(String text) {
        if (text == null || text.isBlank()) {
            return 0;
        }
        int count = 0;
        boolean inWord = false;
        for (int index = 0; index < text.length(); index++) {
            if (Character.isWhitespace(text.charAt(index))) {
                inWord = false;
            } else if (!inWord) {
                inWord = true;
                count++;
            }
        }
        return count;
    }

    /** Sentence/block plus the facts the packer needs. */
    private record Unit(Passage passage, int tokens, boolean structural) {
    }
}
