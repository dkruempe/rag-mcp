package io.github.dkruempe.kb.index;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Extracts short technical phrases from a natural-language question. Exact
 * phrases in headings ("LOCK TABLE", "EXEC CICS LINK", "program object") are
 * the strongest section signal in IBM manuals, but BM25 tokenizes them away.
 * The extracted phrases are indexed as adjacent 2- and 3-token phrases.
 */
public final class TechnicalPhraseExtractor {

    /** Question words and generic verbs that carry no section-level signal. */
    private static final Set<String> STOPWORDS = Set.of(
            "how", "do", "does", "i", "a", "an", "the", "is", "are", "what",
            "to", "in", "of", "for", "with", "and", "or", "on", "at", "by",
            "from", "as", "work", "works", "explicitly", "control", "data",
            "pass", "managed", "mean", "means",
            // German question words; the corpus is English, so they only
            // dilute heading overlap and produce meaningless phrase boosts.
            "wie", "wer", "wo", "wann", "warum", "welche", "welchen",
            "welcher", "welches", "ich", "du", "sie", "wir",
            "ein", "eine", "einen", "einem", "einer", "eines", "der",
            "das", "den", "dem", "des", "und", "oder", "aber", "mit", "ohne",
            "für", "von", "zu", "zum", "zur", "im", "am", "auf",
            "aus", "bei", "beim", "nach", "über", "unter", "zwischen", "um",
            "ist", "sind", "wird", "werden", "kann", "können", "muss",
            "soll", "sich", "nicht", "nur", "auch", "mehr", "als",
            "habe", "haben", "mir", "mich", "mein", "meine", "wenn",
            "dann", "dort", "hier", "diese", "dieser", "dieses", "diesem");

    /** Anything that is not a letter or digit separates tokens (dots, slashes, dashes). */
    private static final Pattern SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}]+");

    private static final int MAX_PHRASE_TOKENS = 3;

    private TechnicalPhraseExtractor() {
    }

    /**
     * Returns unique adjacent two- and three-token phrases in query order.
     * Single tokens are skipped: they are already covered by the term query.
     */
    public static List<String> extract(String query) {
        List<String> tokens = contentTokens(query);
        Set<String> phrases = new LinkedHashSet<>();
        for (int size = 2; size <= MAX_PHRASE_TOKENS; size++) {
            for (int start = 0; start + size <= tokens.size(); start++) {
                phrases.add(String.join(" ", tokens.subList(start, start + size)));
            }
        }
        return List.copyOf(phrases);
    }

    /**
     * NFKC/lowercase tokens of the question with question words removed. This is
     * the same token stream that feeds phrase extraction, exposed so heading
     * overlap and phrase boosts agree on what counts as content.
     */
    public static List<String> contentTokens(String text) {
        List<String> tokens = new ArrayList<>();
        for (String token : tokens(text)) {
            if (!STOPWORDS.contains(token)) {
                tokens.add(token);
            }
        }
        return tokens;
    }

    /** NFKC/lowercase word tokens without stopword removal. */
    public static List<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String normalized = Normalizer.normalize(text, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        List<String> tokens = new ArrayList<>();
        for (String token : SEPARATOR.split(normalized)) {
            if (!token.isEmpty()) {
                tokens.add(token);
            }
        }
        return tokens;
    }
}
