package io.github.dkruempe.kb.search;

import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.index.TermVocabulary;

/**
 * One spelling-correction attempt for a query that found nothing. Tokens that
 * are too short to be a reliable word are ignored, and only a single
 * unambiguous candidate is accepted: when two candidates are equally close and
 * equally frequent, the query stays untouched rather than guessing.
 */
public final class QueryCorrector {

    private static final Pattern TOKEN = Pattern.compile("[\\p{L}\\p{N}]+");
    private static final int MIN_TOKEN_LENGTH = 4;
    /** Below this length one edit is allowed, at or above it two. */
    private static final int LONG_TOKEN_LENGTH = 8;
    private static final int MAX_CANDIDATES = 5;

    private final TermVocabulary vocabulary;

    public QueryCorrector(TermVocabulary vocabulary) {
        this.vocabulary = vocabulary;
    }

    /**
     * A rewritten query plus the replacement terms it introduced. The terms are
     * lower-case, the same form the vocabulary uses, so callers can check
     * whether a correction actually surfaced in a hit.
     */
    public record Correction(String query, Set<String> terms) {
    }

    /**
     * Rewrites every token that has exactly one best vocabulary candidate.
     * Returns empty when nothing would change, so callers do not retry the same
     * query twice.
     */
    public Optional<String> correct(String query) {
        return correction(query).map(Correction::query);
    }

    /** Same rewrite as {@link #correct}, also reporting the replaced terms. */
    public Optional<Correction> correction(String query) {
        if (query == null || query.isBlank()) {
            return Optional.empty();
        }
        Matcher matcher = TOKEN.matcher(query);
        StringBuilder corrected = new StringBuilder();
        Set<String> replacements = new LinkedHashSet<>();
        while (matcher.find()) {
            String token = matcher.group();
            String replacement = correctionFor(token);
            if (replacement != null) {
                replacements.add(replacement);
            }
            matcher.appendReplacement(corrected, Matcher.quoteReplacement(
                    replacement == null ? token : replacement));
        }
        matcher.appendTail(corrected);
        return replacements.isEmpty()
                ? Optional.empty()
                : Optional.of(new Correction(corrected.toString(), Set.copyOf(replacements)));
    }

    /**
     * True when at least one content token is absent from the index. This is
     * the trigger for a correction attempt: waiting for zero hits misses the
     * common hybrid case where a typo still matches some passage.
     */
    public boolean hasUnknownToken(String query) {
        if (query == null || query.isBlank()) {
            return false;
        }
        Matcher matcher = TOKEN.matcher(query);
        while (matcher.find()) {
            String token = matcher.group();
            if (token.length() < MIN_TOKEN_LENGTH || token.chars().allMatch(Character::isDigit)) {
                continue;
            }
            if (!vocabulary.knows(token.toLowerCase(Locale.ROOT))) {
                return true;
            }
        }
        return false;
    }

    private String correctionFor(String token) {
        if (token.length() < MIN_TOKEN_LENGTH) {
            return null;
        }
        String normalized = token.toLowerCase(Locale.ROOT);
        int maxDistance = normalized.length() < LONG_TOKEN_LENGTH ? 1 : 2;
        List<String> suggestions = vocabulary.suggest(List.of(normalized));
        if (suggestions == null || suggestions.isEmpty()) {
            return null;
        }
        int bestDistance = Integer.MAX_VALUE;
        Set<String> closest = new LinkedHashSet<>();
        for (String suggestion : suggestions) {
            if (suggestion == null || suggestion.isBlank()) {
                continue;
            }
            String candidate = suggestion.toLowerCase(Locale.ROOT);
            if (candidate.equals(normalized)) {
                // The token is already a known term; there is nothing to fix.
                return null;
            }
            int distance = distance(normalized, candidate);
            if (distance > maxDistance) {
                continue;
            }
            if (distance < bestDistance) {
                bestDistance = distance;
                closest.clear();
                closest.add(candidate);
            } else if (distance == bestDistance) {
                closest.add(candidate);
            }
        }
        if (closest.isEmpty()) {
            return null;
        }
        List<String> ranked = closest.stream()
                .sorted(Comparator.comparingInt(vocabulary::docFreq).reversed())
                .limit(MAX_CANDIDATES)
                .toList();
        if (ranked.size() == 1) {
            return ranked.get(0);
        }
        // Two candidates with the same frequency are a tie; do not guess.
        return vocabulary.docFreq(ranked.get(0)) > vocabulary.docFreq(ranked.get(1))
                ? ranked.get(0)
                : null;
    }

    /** Plain Levenshtein distance; no dependency, no transposition shortcut. */
    static int distance(String left, String right) {
        if (left.equals(right)) {
            return 0;
        }
        int[] previous = new int[right.length() + 1];
        int[] current = new int[right.length() + 1];
        for (int j = 0; j <= right.length(); j++) {
            previous[j] = j;
        }
        for (int i = 1; i <= left.length(); i++) {
            current[0] = i;
            for (int j = 1; j <= right.length(); j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                current[j] = Math.min(Math.min(current[j - 1] + 1, previous[j] + 1),
                        previous[j - 1] + cost);
            }
            int[] swap = previous;
            previous = current;
            current = swap;
        }
        return previous[right.length()];
    }
}
