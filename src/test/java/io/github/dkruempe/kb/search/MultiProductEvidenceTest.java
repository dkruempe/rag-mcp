package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchResult;
import org.junit.jupiter.api.Test;

class MultiProductEvidenceTest {

    @Test
    void aQuestionIsOnlyCompleteWhenEverySubQuestionAndThePrimaryAreAnswerable() {
        MultiProductEvidence.SubEvidence spring =
                MultiProductEvidence.sub("spring-batch", "q", result(true, 1));
        MultiProductEvidence.SubEvidence db2 =
                MultiProductEvidence.sub("db2", "q", result(true, 1));

        MultiProductEvidence.Aggregate complete =
                MultiProductEvidence.aggregate(true, List.of(spring, db2));

        assertThat(complete.complete()).isTrue();
        assertThat(complete.status()).isEqualTo(MultiProductEvidence.STATUS_COMPLETE);
        assertThat(complete.missingProducts()).isEmpty();
        assertThat(complete.covered()).isEqualTo(2);
    }

    @Test
    void aMissingSubQuestionMakesTheWholeAnswerPartialEvenWhenThePrimaryIsAnswerable() {
        MultiProductEvidence.SubEvidence spring =
                MultiProductEvidence.sub("spring-batch", "q", result(true, 1));
        MultiProductEvidence.SubEvidence db2 =
                MultiProductEvidence.sub("db2", "q", result(false, 0));

        MultiProductEvidence.Aggregate aggregate =
                MultiProductEvidence.aggregate(true, List.of(spring, db2));

        assertThat(aggregate.complete()).isFalse();
        assertThat(aggregate.partial()).isTrue();
        assertThat(aggregate.status()).isEqualTo(MultiProductEvidence.STATUS_PARTIAL);
        assertThat(aggregate.missingProducts()).containsExactly("db2");
        assertThat(aggregate.covered()).isEqualTo(1);
    }

    @Test
    void hitsWithoutAVerdictCountAsHalfCoverageButNotAsAnswerable() {
        MultiProductEvidence.SubEvidence db2 =
                MultiProductEvidence.sub("db2", "q", result(false, 2));

        assertThat(db2.coverage()).isEqualTo(0.5);
        assertThat(db2.hasEvidence()).isTrue();
        assertThat(db2.answerable()).isFalse();
    }

    @Test
    void aFailedSubQuestionIsUncoveredNotEvidence() {
        MultiProductEvidence.SubEvidence failed =
                MultiProductEvidence.failed("cics", "q", "backend_error");

        assertThat(failed.hasEvidence()).isFalse();
        assertThat(failed.coverage()).isZero();
        MultiProductEvidence.Aggregate aggregate =
                MultiProductEvidence.aggregate(false, List.of(failed));
        assertThat(aggregate.complete()).isFalse();
        assertThat(aggregate.partial()).isFalse();
        assertThat(aggregate.status())
                .isEqualTo(MultiProductEvidence.STATUS_INSUFFICIENT);
    }

    @Test
    void subEvidenceKeepsAtMostThreeReferences() {
        MultiProductEvidence.SubEvidence sub =
                MultiProductEvidence.sub("db2", "q", result(true, 5));

        assertThat(sub.references()).hasSize(3);
    }

    private static SearchResult result(boolean answerable, int hits) {
        List<SearchHit> hitList = new java.util.ArrayList<>();
        for (int index = 0; index < hits; index++) {
            hitList.add(new SearchHit(100L + index, 40L + index, "Title", "uri", "db2",
                    "11.5", "PDF_DIR", "IBM_COPYRIGHT", "en", "Db2 > SQL", 1.0, "snippet",
                    1, 2));
        }
        return new SearchResult("q", "q", hitList, hits, hits, false, 0, "hybrid",
                Instant.parse("2026-10-24T10:00:00Z"), hits, 0.8, answerable,
                answerable ? "confident" : "entity_absent", "v1", false, 0.0, "v1",
                null, answerable ? "answerable" : "unanswerable", "db2", "11.5");
    }
}
