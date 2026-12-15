package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import io.github.dkruempe.kb.domain.SearchHit;
import org.junit.jupiter.api.Test;

class MultiQueryFusionTest {

    @Test
    void duplicatesAreMergedAndProvenanceRecordsEveryVariant() {
        SearchHit originalTop = hit(1L, 10L, 2.0);
        SearchHit originalSecond = hit(2L, 20L, 1.5);
        SearchHit identifierTop = hit(1L, 10L, 9.0);

        MultiQueryFusion.Merged merged = MultiQueryFusion.fuse(List.of(
                new MultiQueryFusion.VariantResult(MultiQueryPlanner.ORIGINAL,
                        List.of(originalTop, originalSecond), 1.0),
                new MultiQueryFusion.VariantResult(MultiQueryPlanner.IDENTIFIER,
                        List.of(identifierTop), 1.2)), 60, 10, 2);

        assertThat(merged.uniqueCandidates()).isEqualTo(2);
        assertThat(merged.duplicatesRemoved()).isEqualTo(1);
        assertThat(merged.hits()).hasSize(2);
        SearchHit first = merged.hits().get(0);
        assertThat(first.chunkId()).isEqualTo(1L);
        assertThat(first.variantProvenance().variants())
                .containsExactly(MultiQueryPlanner.ORIGINAL, MultiQueryPlanner.IDENTIFIER);
        assertThat(first.variantProvenance().ranks())
                .containsEntry(MultiQueryPlanner.ORIGINAL, 1)
                .containsEntry(MultiQueryPlanner.IDENTIFIER, 1);
        assertThat(first.variantProvenance().agreement()).isTrue();
        assertThat(first.variantProvenance().matchedVariant())
                .isEqualTo(MultiQueryPlanner.ORIGINAL);
        assertThat(first.snippet()).isEqualTo("snippet-1");
    }

    @Test
    void theOriginalTopHitIsAnchoredInTheFusedHead() {
        SearchHit originalTop = hit(1L, 10L, 2.0);
        SearchHit variantA = hit(2L, 20L, 5.0);
        SearchHit variantB = hit(3L, 30L, 4.0);
        SearchHit variantC = hit(4L, 40L, 3.0);

        // Two variants agree on the same three chunks, so their reciprocal-rank
        // sum outranks the original's single list.
        MultiQueryFusion.Merged merged = MultiQueryFusion.fuse(List.of(
                new MultiQueryFusion.VariantResult(MultiQueryPlanner.ORIGINAL,
                        List.of(originalTop), 1.0),
                new MultiQueryFusion.VariantResult("product:cics",
                        List.of(variantA, variantB, variantC), 0.8),
                new MultiQueryFusion.VariantResult("product:db2",
                        List.of(variantA, variantB, variantC), 0.8)), 60, 10, 2);

        assertThat(merged.anchorInserted()).isTrue();
        assertThat(merged.hits().get(0).chunkId()).isEqualTo(2L);
        assertThat(merged.hits().get(1).chunkId()).isEqualTo(3L);
        assertThat(merged.hits().get(2).chunkId()).isEqualTo(1L);
        assertThat(merged.hits().get(3).chunkId()).isEqualTo(4L);
    }

    @Test
    void thePerDocumentCapSurvivesFusion() {
        SearchHit a1 = hit(1L, 10L, 2.0);
        SearchHit a2 = hit(2L, 10L, 1.9);
        SearchHit b1 = hit(3L, 20L, 1.8);

        MultiQueryFusion.Merged merged = MultiQueryFusion.fuse(List.of(
                new MultiQueryFusion.VariantResult(MultiQueryPlanner.ORIGINAL,
                        List.of(a1, a2, b1), 1.0)), 60, 10, 1);

        assertThat(merged.hits()).extracting(SearchHit::chunkId).containsExactly(1L, 3L);
        assertThat(merged.totalMatches()).isEqualTo(2);
    }

    @Test
    void anchoringTheOriginalTopNeverBreaksThePerDocumentCap() {
        SearchHit originalTop = hit(1L, 10L, 2.0);
        SearchHit sameDocVariant = hit(2L, 10L, 2.0);
        SearchHit otherDoc = hit(3L, 20L, 2.0);

        MultiQueryFusion.Merged merged = MultiQueryFusion.fuse(List.of(
                new MultiQueryFusion.VariantResult(MultiQueryPlanner.ORIGINAL,
                        List.of(originalTop, otherDoc), 1.0),
                new MultiQueryFusion.VariantResult("product:cics",
                        List.of(sameDocVariant, sameDocVariant), 0.8)), 60, 10, 1);

        assertThat(merged.anchorInserted()).isFalse();
        assertThat(merged.hits()).extracting(SearchHit::chunkId)
                .containsExactlyInAnyOrder(2L, 3L);
        assertThat(merged.totalMatches()).isEqualTo(2);
    }

    @Test
    void aZeroWeightVariantIsIgnored() {
        MultiQueryFusion.Merged merged = MultiQueryFusion.fuse(List.of(
                new MultiQueryFusion.VariantResult(MultiQueryPlanner.ORIGINAL,
                        List.of(hit(1L, 10L, 1.0)), 1.0),
                new MultiQueryFusion.VariantResult(MultiQueryPlanner.IDENTIFIER,
                        List.of(hit(2L, 20L, 1.0)), 0.0)), 60, 10, 2);

        assertThat(merged.hits()).extracting(SearchHit::chunkId).containsExactly(1L);
        assertThat(merged.variants()).containsExactly(MultiQueryPlanner.ORIGINAL);
    }

    @Test
    void fusionIsDeterministicForEqualScores() {
        List<MultiQueryFusion.VariantResult> results = List.of(
                new MultiQueryFusion.VariantResult(MultiQueryPlanner.ORIGINAL,
                        List.of(hit(2L, 20L, 1.0), hit(1L, 10L, 1.0)), 1.0));
        assertThat(MultiQueryFusion.fuse(results, 60, 10, 2).hits())
                .isEqualTo(MultiQueryFusion.fuse(results, 60, 10, 2).hits());
    }

    private static SearchHit hit(long chunkId, long docId, double score) {
        return new SearchHit(chunkId, docId, "Title", "uri", "cics", "5.6", "PDF_DIR",
                "IBM_COPYRIGHT", "en", "Manual > Section", score, "snippet-" + chunkId,
                1, 2);
    }
}
