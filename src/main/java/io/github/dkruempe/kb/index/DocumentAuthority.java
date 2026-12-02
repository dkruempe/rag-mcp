package io.github.dkruempe.kb.index;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Cross-document authority prior for the hybrid ranking. The heading reranks
 * only separate sections <em>within</em> one manual; they cannot express that a
 * Language Reference is the authoritative place for a language question while a
 * Programming Guide is not. This class turns the manual title into a level and
 * a bounded score multiplier.
 *
 * <p>The levels are a hypothesis, not a measurement: Reference &gt; Guide &gt;
 * Redbook. They only take effect when
 * {@code kb.search.doc-authority-boost} is greater than zero (default 0.0), so
 * the default ranking is unchanged.</p>
 */
final class DocumentAuthority {

    /** Level of a neutral document; the multiplier leaves it untouched. */
    static final double NEUTRAL_LEVEL = 0.7;

    /** Language/command references carry the normative statement. */
    static final double REFERENCE_LEVEL = 1.0;

    /** Programming and user guides explain but do not define. */
    static final double GUIDE_LEVEL = 0.8;

    /** Redbooks are secondary, tutorial-style material. */
    static final double REDBOOK_LEVEL = 0.6;

    /**
     * Word-bounded patterns, so "preferences" is not a reference and
     * "guidebook" is not a guide.
     */
    private static final Pattern REFERENCE = Pattern.compile("\\breferences?\\b");
    private static final Pattern GUIDE = Pattern.compile("\\bguides?\\b");
    private static final Pattern REDBOOK = Pattern.compile("\\bredbooks?\\b");

    private DocumentAuthority() {
    }

    /**
     * Title heuristic. Reference is checked before guide so that a combined
     * title such as "Language Reference Guide" counts as a reference.
     *
     * @param title manual title as stored in Lucene; null/blank is neutral
     * @return {@link #REFERENCE_LEVEL}, {@link #GUIDE_LEVEL},
     *         {@link #REDBOOK_LEVEL} or {@link #NEUTRAL_LEVEL}
     */
    static double level(String title) {
        if (title == null || title.isBlank()) {
            return NEUTRAL_LEVEL;
        }
        String normalized = title.toLowerCase(Locale.ROOT);
        if (REFERENCE.matcher(normalized).find()) {
            return REFERENCE_LEVEL;
        }
        if (GUIDE.matcher(normalized).find()) {
            return GUIDE_LEVEL;
        }
        if (REDBOOK.matcher(normalized).find()) {
            return REDBOOK_LEVEL;
        }
        return NEUTRAL_LEVEL;
    }

    /**
     * {@code 1 + boost * (level - 0.7)}. A boost of zero, a negative or a
     * non-finite boost returns exactly {@code 1.0}; the same holds for a
     * non-finite level. A multiplier that would become non-positive is
     * clamped to {@code 1.0} instead of flipping the score sign.
     */
    static double multiplier(double level, double boost) {
        if (!Double.isFinite(boost) || boost <= 0.0 || !Double.isFinite(level)) {
            return 1.0;
        }
        double multiplier = 1.0 + boost * (level - NEUTRAL_LEVEL);
        return multiplier > 0.0 ? multiplier : 1.0;
    }
}
