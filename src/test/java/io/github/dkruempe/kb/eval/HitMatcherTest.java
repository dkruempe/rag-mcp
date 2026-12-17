package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import java.util.Set;

import io.github.dkruempe.kb.domain.SearchHit;
import org.junit.jupiter.api.Test;

class HitMatcherTest {

    private static SearchHit hit(long docId, String heading, String snippet) {
        return new SearchHit(1L, docId, "Title", "uri", "product", "1.0", "GIT_REPO", "APACHE2",
                "en", heading, 1.0, snippet, 1, 2);
    }

    @Test
    void requiresExpectedDocumentAndHeading() {
        List<SearchHit> hits = List.of(
                hit(99L, "Other > LOCK TABLE", "wrong document"),
                hit(10L, "Manual > Locking", "right document, wrong section"),
                hit(10L, "Manual > LOCK TABLE", "right document and section"));

        assertThat(HitMatcher.firstMatchingRank(hits, Set.of(10L), "LOCK TABLE")).isEqualTo(3);
    }

    @Test
    void withoutHeadingMatchesAtDocumentLevel() {
        List<SearchHit> hits = List.of(
                hit(99L, "Other", "x"),
                hit(10L, "Manual > Anything", "x"));

        assertThat(HitMatcher.firstMatchingRank(hits, Set.of(10L), null)).isEqualTo(2);
    }

    @Test
    void returnsZeroWhenNoHitMatches() {
        assertThat(HitMatcher.firstMatchingRank(
                List.of(hit(99L, "Other > LOCK TABLE", "x")), Set.of(10L), "LOCK TABLE")).isZero();
    }

    @Test
    void acceptsReorderedHeadingWordsButStillRequiresAllOfThem() {
        List<SearchHit> hits = List.of(
                hit(10L, "Manual > Passing data to other programs > COMMAREA", "x"),
                hit(10L, "Manual > Passing data", "x"));

        assertThat(HitMatcher.firstMatchingRank(
                hits, Set.of(10L), "Passing data by a COMMAREA")).isEqualTo(1);
        assertThat(HitMatcher.firstMatchingRank(
                hits, Set.of(10L), "Passing data by a channel")).isZero();
    }

    @Test
    void strictMatcherRequiresAnExactHeadingSubstring() {
        List<SearchHit> hits = List.of(
                hit(10L, "Manual > Passing data to other programs > COMMAREA", "x"));

        assertThat(HitMatcher.firstMatchingRank(hits, Set.of(10L), "Passing data by a COMMAREA"))
                .isEqualTo(1);
        assertThat(HitMatcher.firstMatchingRankStrict(
                hits, Set.of(10L), "Passing data by a COMMAREA")).isZero();
    }

    @Test
    void wordsFromDifferentHierarchyLevelsDoNotMatchASection() {
        List<SearchHit> hits = List.of(hit(10L, "Manual > Defining resources > File organization", "x"));

        assertThat(HitMatcher.firstMatchingRank(hits, Set.of(10L), "Defining a file")).isZero();
    }

    @Test
    void numberedSectionsDoNotMatchADifferentNumber() {
        List<SearchHit> hits = List.of(
                hit(10L, "ABCs > 6.50 Select option", "x"),
                hit(10L, "ABCs > 1.1 Data", "x"));

        assertThat(HitMatcher.firstMatchingRank(
                hits, Set.of(10L), "6.41 Create an access ACL")).isZero();
        assertThat(HitMatcher.firstMatchingRank(hits, Set.of(10L), "1 Data")).isZero();
    }

    @Test
    void matchesSectionRequiresExpectedDocumentAndHeading() {
        assertThat(HitMatcher.matchesSection(
                hit(10L, "Manual > LOCK TABLE", "x"), Set.of(10L), "LOCK TABLE")).isTrue();
        assertThat(HitMatcher.matchesSection(
                hit(99L, "Other > LOCK TABLE", "x"), Set.of(10L), "LOCK TABLE")).isFalse();
        assertThat(HitMatcher.matchesSection(
                hit(10L, "Manual > Overview", "x"), Set.of(10L), "LOCK TABLE")).isFalse();
    }

    @Test
    void matchesTableSectionIncludesNumericChildSectionsButNotSiblings() {
        assertThat(HitMatcher.matchesTableSection(
                "Manual > 6.3 Orchestration > 6.3.1 Details", "6.3 Orchestration")).isTrue();
        assertThat(HitMatcher.matchesTableSection(
                "Manual > 6.3 Orchestration", "6.3 Orchestration")).isTrue();
        assertThat(HitMatcher.matchesTableSection(
                "Manual > 6.30 Other", "6.3 Orchestration")).isFalse();
        assertThat(HitMatcher.matchesTableSection(
                "Manual > 6.3 Orchestration > 6.4 Sibling", "6.3 Orchestration")).isFalse();
    }

    @Test
    void matchesTableSectionAlsoWorksForGoldChunks() {
        assertThat(HitMatcher.matchesTableSection(10L,
                "Manual > 6.3 Orchestration > 6.3.1 Details", Set.of(10L),
                "6.3 Orchestration")).isTrue();
        assertThat(HitMatcher.matchesTableSection(99L,
                "Manual > 6.3 Orchestration", Set.of(10L), "6.3 Orchestration")).isFalse();
    }

    @Test
    void matchesSectionNeverFallsBackToDocumentLevel() {
        SearchHit hit = hit(10L, "Manual > LOCK TABLE", "x");

        assertThat(HitMatcher.matchesSection(hit, Set.of(10L), null)).isFalse();
        assertThat(HitMatcher.matchesSection(hit, Set.of(10L), "  ")).isFalse();
        assertThat(HitMatcher.matchesSection(null, Set.of(10L), "LOCK TABLE")).isFalse();
        assertThat(HitMatcher.matchesSection(hit, Set.of(), "LOCK TABLE")).isFalse();
    }

    @Test
    void headingAndTermMatchingIsCaseAndWhitespaceInsensitive() {
        List<SearchHit> hits = List.of(hit(10L, "Manual  >  lock   table", "an EXCLUSIVE lock"));

        assertThat(HitMatcher.firstMatchingRank(hits, Set.of(10L), "LOCK TABLE")).isEqualTo(1);
        assertThat(HitMatcher.containsAllTerms("an EXCLUSIVE lock", List.of("exclusive"))).isTrue();
        assertThat(HitMatcher.containsAllTerms("an EXCLUSIVE lock", List.of("shared"))).isFalse();
        assertThat(HitMatcher.containsAllTerms(null, List.of())).isTrue();
    }

    @Test
    void containsAllTermsIsNullSafeForTextAndTerms() {
        assertThat(HitMatcher.containsAllTerms(null, List.of("exclusive"))).isFalse();
        assertThat(HitMatcher.containsAllTerms("  ", List.of("exclusive"))).isFalse();
        assertThat(HitMatcher.containsAllTerms("an exclusive lock", null)).isTrue();
        assertThat(HitMatcher.containsAllTerms("an exclusive lock",
                java.util.Arrays.asList("exclusive", " ", null))).isTrue();
        assertThat(HitMatcher.containsAllTerms("an exclusive lock", List.of(" ", "shared")))
                .isFalse();
    }
}
