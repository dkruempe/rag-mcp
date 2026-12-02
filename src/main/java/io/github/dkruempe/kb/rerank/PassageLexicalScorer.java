package io.github.dkruempe.kb.rerank;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Lexical prefilter score for passage-level reranking.
 *
 * <p>Shared by the production cascade ({@link PassageReranker}) and the
 * offline harness ({@code PassageRerankEvaluator}) so both keep exactly the
 * same passages. Distinct query content terms covered by the passage dominate,
 * heading overlap breaks ties, and capped term frequency keeps one repeated
 * identifier from outranking a real answer sentence.
 */
public final class PassageLexicalScorer {

    /** Query words that carry no lexical prefilter signal. */
    private static final Set<String> STOPWORDS = Set.of(
            "a", "an", "the", "of", "to", "and", "or", "in", "for", "with", "by",
            "on", "at", "from", "as", "is", "are", "be", "was", "were", "do",
            "does", "did", "how", "what", "when", "where", "which", "who", "why",
            "can", "could", "should", "would", "i", "we", "you", "it", "this",
            "that", "these", "those", "there", "their", "its", "use", "used",
            "using", "into", "via", "if", "then", "than", "so", "not", "no");

    private PassageLexicalScorer() {
    }

    /** Higher means the passage shares more of the query's content with the heading. */
    public static double score(String query, String heading, String passage) {
        Set<String> terms = contentTokens(query);
        if (terms.isEmpty()) {
            return 0.0;
        }
        Set<String> matched = new HashSet<>();
        int occurrences = 0;
        for (String token : tokens(passage)) {
            if (terms.contains(token)) {
                matched.add(token);
                occurrences++;
            }
        }
        Set<String> headingMatched = new HashSet<>();
        for (String token : tokens(heading)) {
            if (terms.contains(token)) {
                headingMatched.add(token);
            }
        }
        long cappedOccurrences = Math.min(occurrences, terms.size() * 3L);
        return matched.size() * 1000.0
                + headingMatched.size() * 100.0
                + cappedOccurrences;
    }

    /** Normalized, stopword-free content tokens of a text. */
    private static Set<String> contentTokens(String text) {
        Set<String> out = new LinkedHashSet<>();
        for (String token : tokens(text)) {
            if (token.length() >= 2 && !STOPWORDS.contains(token)) {
                out.add(token);
            }
        }
        return out;
    }

    private static List<String> tokens(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        List<String> out = new ArrayList<>();
        for (String word : text.strip().split("\\s+")) {
            String normalized = normalize(word);
            if (!normalized.isEmpty()) {
                out.add(normalized);
            }
        }
        return out;
    }

    private static String normalize(String word) {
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
