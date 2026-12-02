package io.github.dkruempe.kb.ingest.parse;

import java.text.Normalizer;
import java.util.regex.Pattern;

/**
 * Small, dependency-free text clean-up helpers shared by the parsers.
 *
 * <p>All methods are null-safe and return an empty string for {@code null}.
 * They never throw. Character-level clean-up (Unicode form, ligatures,
 * non-breaking spaces, line endings) is identical for every method; the
 * methods differ only in how they treat whitespace.</p>
 */
public final class TextNormalizer {

    /** Horizontal whitespace that is not a line break. */
    private static final Pattern HORIZONTAL_WHITESPACE = Pattern.compile("[ \\t\\f\\x0B]+");

    /** A hyphen at the end of a line between two letters: a soft line break. */
    private static final Pattern SOFT_HYPHENATION =
            Pattern.compile("(?<=\\p{L})-[ \\t]*\\n[ \\t]*(?=\\p{L})");

    /** Any run of whitespace, including line breaks. */
    private static final Pattern ANY_WHITESPACE = Pattern.compile("\\s+");

    /** Trailing spaces/tabs in front of a line break or at the end of text. */
    private static final Pattern TRAILING_SPACES = Pattern.compile("[ \\t]+(?=\\n|$)");

    /** Three or more consecutive line breaks (i.e. two or more blank lines). */
    private static final Pattern EXCESS_BLANK_LINES = Pattern.compile("\\n{3,}");

    /** Leading blank lines of a block. */
    private static final Pattern LEADING_BLANK_LINES = Pattern.compile("^(?:[ \\t]*\\n)+");

    private TextNormalizer() {
    }

    /**
     * Generic single-line normalization used for headings, titles and
     * metadata: NFKC, ligature expansion, non-breaking spaces to plain
     * spaces, collapsed runs of spaces/tabs and trimmed ends.
     *
     * @param text input text, may be {@code null}
     * @return normalized text, never {@code null}
     */
    public static String normalize(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String value = cleanCharacters(text);
        value = HORIZONTAL_WHITESPACE.matcher(value).replaceAll(" ");
        value = TRAILING_SPACES.matcher(value).replaceAll("");
        return value.strip();
    }

    /**
     * Normalization for running prose: everything {@link #normalize(String)}
     * does, plus soft end-of-line hyphenation is joined
     * ({@code "word-\nword" -> "wordword"}) and all remaining line breaks are
     * folded into single spaces.
     *
     * <p>The hyphen is only removed when it sits between two letters at a line
     * break. Hyphens in the middle of a line or followed by punctuation are
     * left alone, which keeps compound words such as {@code "state-of-the-art"}
     * intact.</p>
     *
     * @param text input text, may be {@code null}
     * @return one normalized line, never {@code null}
     */
    public static String normalizeProse(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String value = cleanCharacters(text);
        value = SOFT_HYPHENATION.matcher(value).replaceAll("");
        value = ANY_WHITESPACE.matcher(value).replaceAll(" ");
        return value.strip();
    }

    /**
     * Normalization for multi-line blocks (code, preformatted text, tables):
     * keeps line breaks and leading indentation, strips trailing whitespace on
     * every line and collapses runs of three or more line breaks into a single
     * blank line.
     *
     * <p>No hyphenation is applied here: a trailing hyphen in code is
     * significant.</p>
     *
     * @param text input text, may be {@code null}
     * @return normalized block text with preserved newlines, never {@code null}
     */
    public static String normalizeBlock(String text) {
        if (text == null || text.isEmpty()) {
            return "";
        }
        String value = cleanCharacters(text);
        value = TRAILING_SPACES.matcher(value).replaceAll("");
        value = EXCESS_BLANK_LINES.matcher(value).replaceAll("\n\n");
        value = LEADING_BLANK_LINES.matcher(value).replaceAll("");
        return value.stripTrailing();
    }

    /**
     * Unicode-level clean-up shared by all normalization flavours.
     */
    private static String cleanCharacters(String text) {
        String value = Normalizer.normalize(text, Normalizer.Form.NFKC);
        // NFKC already expands most compatibility ligatures, but do it
        // explicitly so the behaviour does not depend on the Unicode table
        // shipped with the JVM.
        value = value
                .replace("\uFB00", "ff")
                .replace("\uFB01", "fi")
                .replace("\uFB02", "fl")
                .replace("\uFB03", "ffi")
                .replace("\uFB04", "ffl")
                .replace("\uFB05", "st")
                .replace("\uFB06", "st");
        value = value
                .replace('\u00A0', ' ')   // no-break space
                .replace('\u2007', ' ')   // figure space
                .replace('\u2009', ' ')   // thin space
                .replace('\u202F', ' ');  // narrow no-break space
        return value.replace("\r\n", "\n").replace('\r', '\n');
    }
}
