package org.example.kb.eval;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.example.kb.domain.SearchHit;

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
            if (actualHeading != null && actualHeading.contains(expectedHeading)) {
                return index + 1;
            }
        }
        return 0;
    }

    public static boolean containsAllTerms(String text, List<String> terms) {
        if (terms == null || terms.isEmpty()) {
            return true;
        }
        String haystack = normalize(text);
        for (String term : terms) {
            if (!haystack.contains(normalize(term))) {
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
