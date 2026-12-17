package io.github.dkruempe.kb.eval;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import io.github.dkruempe.kb.domain.SearchHit;

/**
 * Section-level gold matching: a hit counts only if it belongs to an expected
 * document and its heading path contains the expected section. Without a
 * heading, document-level matching is used.
 */
public final class HitMatcher {

    private HitMatcher() {
    }

    /**
     * @return 1-based rank of the first matching hit, or 0 if none matched
     */
    public static int firstMatchingRank(List<SearchHit> hits, Set<Long> expectedDocIds,
            String headingContains) {
        if (hits == null || expectedDocIds == null || expectedDocIds.isEmpty()) {
            return 0;
        }
        String expectedHeading = normalize(headingContains);
        for (int index = 0; index < hits.size(); index++) {
            SearchHit hit = hits.get(index);
            if (!expectedDocIds.contains(hit.docId())) {
                continue;
            }
            if (expectedHeading == null) {
                return index + 1;
            }
            String actualHeading = normalize(hit.headingPath());
            if (actualHeading != null && headingMatches(actualHeading, expectedHeading)) {
                return index + 1;
            }
        }
        return 0;
    }

    /**
     * Strict variant of {@link #firstMatchingRank}: only an exact substring of
     * the heading path counts. Kept as a second metric so a more tolerant
     * section matcher can never silently inflate the reported quality.
     */
    public static int firstMatchingRankStrict(List<SearchHit> hits, Set<Long> expectedDocIds,
            String headingContains) {
        if (hits == null || expectedDocIds == null || expectedDocIds.isEmpty()) {
            return 0;
        }
        String expectedHeading = normalize(headingContains);
        for (int index = 0; index < hits.size(); index++) {
            SearchHit hit = hits.get(index);
            if (!expectedDocIds.contains(hit.docId())) {
                continue;
            }
            if (expectedHeading == null) {
                return index + 1;
            }
            String actualHeading = normalize(hit.headingPath());
            if (actualHeading != null && actualHeading.contains(expectedHeading)) {
                return index + 1;
            }
        }
        return 0;
    }

    /**
     * Section-bound match for a single hit: the hit must belong to one of the
     * expected documents and its heading path must satisfy the normalized
     * {@link #headingMatches} check.
     *
     * <p>Unlike {@link #firstMatchingRank}, a null or blank heading is not a
     * document-level match here. Section-bound metrics must never silently
     * degrade into document-wide metrics; callers that want document-only
     * matching use {@link #firstMatchingRank} or {@link #firstMatchingRankStrict}.
     */
    public static boolean matchesSection(SearchHit hit, Set<Long> expectedDocIds,
            String headingContains) {
        if (hit == null || expectedDocIds == null || expectedDocIds.isEmpty()) {
            return false;
        }
        if (!expectedDocIds.contains(hit.docId())) {
            return false;
        }
        String expectedHeading = normalize(headingContains);
        if (expectedHeading == null) {
            return false;
        }
        String actualHeading = normalize(hit.headingPath());
        return actualHeading != null && headingMatches(actualHeading, expectedHeading);
    }

    /**
     * Table-specific section match: {@link #headingMatches} plus a
     * segment-bound numeric child rule. A table in {@code 6.3.1} counts for
     * gold {@code 6.3}, but {@code 6.30} does not. The same helper is used for
     * hits and for gold chunks so the numerator and denominator cannot drift.
     */
    public static boolean matchesTableSection(SearchHit hit, Set<Long> expectedDocIds,
            String headingContains) {
        if (hit == null || expectedDocIds == null || expectedDocIds.isEmpty()
                || !expectedDocIds.contains(hit.docId())) {
            return false;
        }
        return matchesTableSection(hit.headingPath(), headingContains);
    }

    /** Gold-chunk variant of {@link #matchesTableSection(SearchHit, Set, String)}. */
    public static boolean matchesTableSection(long docId, String headingPath,
            Set<Long> expectedDocIds, String headingContains) {
        return expectedDocIds != null && expectedDocIds.contains(docId)
                && matchesTableSection(headingPath, headingContains);
    }

    static boolean matchesTableSection(String actualHeading, String expectedHeading) {
        String actual = normalize(actualHeading);
        String expected = normalize(expectedHeading);
        if (actual == null || expected == null) {
            return false;
        }
        if (headingMatches(actual, expected)) {
            return true;
        }
        List<String> expectedNumbers = leadingNumbers(expected);
        if (expectedNumbers.isEmpty()) {
            return false;
        }
        List<String> actualNumbers = leadingNumbers(leaf(actual));
        if (actualNumbers.size() <= expectedNumbers.size()
                || !actualNumbers.subList(0, expectedNumbers.size()).equals(expectedNumbers)) {
            return false;
        }
        return words(actual).containsAll(words(expected));
    }

    /**
     * Section match on the normalized heading path. An exact substring is the
     * common case. Otherwise all expected heading words must occur in the
     * actual path and at least two of them must be adjacent there; that accepts
     * reordered titles ("Passing data by a COMMAREA" vs "Passing data to other
     * programs > COMMAREA") without letting words from different hierarchy
     * levels ("Defining resources > File organization" for "Defining a file")
     * count as the requested section. Expected headings with section numbers
     * only match exactly, so "6.41" never matches "6.50".
     */
    static boolean headingMatches(String actualHeading, String expectedHeading) {
        List<String> expectedNumbers = leadingNumbers(expectedHeading);
        if (!expectedNumbers.isEmpty()) {
            // Section numbers are version-specific: only the same number in the
            // actual leaf section counts, so "1 Data" never matches "1.1 Data".
            return expectedNumbers.equals(leadingNumbers(leaf(actualHeading)))
                    && words(actualHeading).containsAll(words(expectedHeading));
        }
        if (actualHeading.contains(expectedHeading)) {
            return true;
        }
        Set<String> expectedWords = words(expectedHeading);
        if (expectedWords.size() < 2) {
            return false;
        }
        List<String> actualWords = wordList(actualHeading);
        if (!actualWords.containsAll(expectedWords)) {
            return false;
        }
        int run = 0;
        int bestRun = 0;
        for (String word : actualWords) {
            if (expectedWords.contains(word)) {
                bestRun = Math.max(bestRun, ++run);
            } else {
                run = 0;
            }
        }
        return bestRun >= 2;
    }

    private static String leaf(String headingPath) {
        int separator = headingPath.lastIndexOf(" > ");
        return separator < 0 ? headingPath : headingPath.substring(separator + 3);
    }

    private static List<String> leadingNumbers(String value) {
        List<String> numbers = new java.util.ArrayList<>();
        for (String word : wordList(value)) {
            if (!hasDigit(word)) {
                break;
            }
            numbers.add(word);
        }
        return numbers;
    }

    private static boolean hasDigit(String word) {
        return word.chars().anyMatch(Character::isDigit);
    }

    private static final Set<String> FUNCTION_WORDS = Set.of(
            "a", "an", "the", "of", "to", "and", "or", "in", "for", "with", "by",
            "on", "at", "from", "as", "is", "are", "be", "using", "into", "via");

    private static Set<String> words(String value) {
        return Set.copyOf(wordList(value));
    }

    private static List<String> wordList(String value) {
        return java.util.Arrays.stream(value.split("[^\\p{L}\\p{N}]+"))
                .filter(word -> !word.isEmpty() && !FUNCTION_WORDS.contains(word))
                .toList();
    }

    public static boolean containsAllTerms(String text, List<String> terms) {
        if (terms == null || terms.isEmpty()) {
            return true;
        }
        String haystack = normalize(text);
        if (haystack == null) {
            return false;
        }
        for (String term : terms) {
            String needle = normalize(term);
            if (needle == null) {
                continue;
            }
            if (!haystack.contains(needle)) {
                return false;
            }
        }
        return true;
    }

    static String normalize(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        return Normalizer.normalize(value, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT)
                .replaceAll("\\s+", " ")
                .strip();
    }
}
