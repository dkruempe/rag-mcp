package io.github.dkruempe.kb.rerank;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Pure passage builders for the cross-encoder. The production input is only
 * title plus heading path, which is short but carries no body evidence; the
 * alternatives here trade that for a bounded slice of the chunk. Kept free of
 * ONNX/Spring so the formats can be unit-tested without a model.
 *
 * <p>"Tokens" are whitespace-delimited words, not tokenizer ids. The tokenizer
 * truncates at {@code kb.rerank.max-length}, so the builders bound the input
 * before it reaches the model; 200 words is roughly 250-300 model tokens.
 */
public final class RerankInputs {

    /** Passage body budget used by the IBM input-format experiment. */
    public static final int DEFAULT_PASSAGE_TOKENS = 200;

    /** Sliding-window step for {@link #bestWindow}; a quarter of the window. */
    public static final int DEFAULT_WINDOW_STEP = 50;

    /**
     * Query words that carry no retrieval signal for window selection. The
     * cross-encoder still sees them; only the window choice ignores them.
     */
    private static final Set<String> WINDOW_STOPWORDS = Set.of(
            "a", "an", "the", "of", "to", "and", "or", "in", "for", "with", "by",
            "on", "at", "from", "as", "is", "are", "be", "was", "were", "do",
            "does", "did", "how", "what", "when", "where", "which", "who", "why",
            "can", "could", "should", "would", "i", "we", "you", "it", "this",
            "that", "these", "those", "there", "their", "its", "use", "used",
            "using", "into", "via", "if", "then", "than", "so", "not", "no");

    private RerankInputs() {
    }

    /** Current production input: title, then heading path. */
    public static String production(String title, String heading) {
        StringBuilder text = new StringBuilder(256);
        if (title != null && !title.isBlank()) {
            text.append(title.strip()).append(". ");
        }
        if (heading != null && !heading.isBlank()) {
            text.append(heading.strip());
        }
        return text.toString();
    }

    /** Format A: the first {@code limit} words of the chunk body. */
    public static String firstTokens(String body, int limit) {
        return join(firstWords(body, limit));
    }

    /** Format B: heading path, then the first {@code limit} words of the body. */
    public static String headingThenTokens(String heading, String body, int limit) {
        List<String> words = firstWords(body, limit);
        String joined = join(words);
        if (heading == null || heading.isBlank()) {
            return joined;
        }
        if (joined.isEmpty()) {
            return heading.strip();
        }
        return heading.strip() + ". " + joined;
    }

    /**
     * Format C: the {@code windowTokens}-word window of the body that covers the
     * most distinct query terms, ties broken by term frequency and then by the
     * earliest window. Bodies shorter than the window are returned whole.
     */
    public static String bestWindow(String body, String query, int windowTokens, int stepTokens) {
        List<String> words = words(body);
        int window = Math.max(1, windowTokens);
        if (words.size() <= window) {
            return join(words);
        }
        Set<String> terms = queryTerms(query);
        if (terms.isEmpty()) {
            return join(words.subList(0, window));
        }
        int step = Math.max(1, stepTokens);
        int lastStart = words.size() - window;
        int bestStart = 0;
        long bestScore = Long.MIN_VALUE;
        for (int start = 0; start <= lastStart; start += step) {
            long score = windowScore(words, start, window, terms);
            if (score > bestScore) {
                bestScore = score;
                bestStart = start;
            }
        }
        // The final window is not aligned to the step; it often holds the tail
        // of a section, so score it explicitly instead of dropping it.
        long tailScore = windowScore(words, lastStart, window, terms);
        if (tailScore > bestScore) {
            bestStart = lastStart;
        }
        return join(words.subList(bestStart, bestStart + window));
    }

    /** Content words of a query used for window selection, normalized. */
    static Set<String> queryTerms(String query) {
        Set<String> terms = new LinkedHashSet<>();
        for (String word : words(query)) {
            String normalized = normalizeWord(word);
            if (normalized.length() < 2 || WINDOW_STOPWORDS.contains(normalized)) {
                continue;
            }
            terms.add(normalized);
        }
        return terms;
    }

    /**
     * Coverage dominates: the window with the most distinct query terms wins.
     * Occurrences are capped per term so one repeated identifier cannot pull
     * the window away from a passage that answers the question.
     */
    private static long windowScore(List<String> words, int start, int window,
            Set<String> terms) {
        Set<String> covered = new LinkedHashSet<>();
        int occurrences = 0;
        int end = Math.min(words.size(), start + window);
        for (int index = start; index < end; index++) {
            String word = normalizeWord(words.get(index));
            if (terms.contains(word)) {
                covered.add(word);
                occurrences++;
            }
        }
        long capped = Math.min(occurrences, terms.size() * 3L);
        return covered.size() * 1_000_000L + capped;
    }

    static List<String> words(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        String stripped = text.strip();
        if (stripped.isEmpty()) {
            return List.of();
        }
        List<String> words = new ArrayList<>();
        for (String word : stripped.split("\\s+")) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }

    private static List<String> firstWords(String body, int limit) {
        List<String> words = words(body);
        int bounded = Math.max(0, limit);
        return words.size() <= bounded ? words : words.subList(0, bounded);
    }

    private static String join(List<String> words) {
        return String.join(" ", words);
    }

    private static String normalizeWord(String word) {
        StringBuilder normalized = new StringBuilder(word.length());
        for (int index = 0; index < word.length(); index++) {
            char character = word.charAt(index);
            if (Character.isLetterOrDigit(character)) {
                normalized.append(Character.toLowerCase(character));
            }
        }
        return normalized.toString();
    }
}
