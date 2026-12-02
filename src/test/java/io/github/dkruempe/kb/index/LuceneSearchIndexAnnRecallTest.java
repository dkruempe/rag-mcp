package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.IndexedChunk;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

/**
 * The self-recall probe must report a perfect sample on an exactly searchable
 * fixture index: every stored vector returns its own chunk in the top-3, and
 * the Wilson bounds describe how much the sample size can be trusted.
 */
class LuceneSearchIndexAnnRecallTest {

    private static final int DIM = 8;
    private static final int CHUNKS = 50;

    @TempDir
    Path tempDir;

    private LuceneSearchIndex index() {
        KbProperties properties = new KbProperties();
        properties.getIndex().setPath(tempDir.resolve("lucene").toString());
        properties.getIndex().setCommitIntervalDocs(1000);
        properties.getEmbedding().setDim(DIM);
        return new LuceneSearchIndex(properties);
    }

    private static IndexedChunk chunk(int number) {
        return new IndexedChunk(100L + number, "hash-" + number, 1L + (number % 5),
                "https://example.test/" + number, "Manual " + number,
                "Chapter > Section " + number,
                "Chunk number " + number + " explains a distinct storage concept.",
                "db2-luw", "11.5", "PUBLIC_WEB", "APACHE2", "en", number, number, number + 1,
                vector(number));
    }

    /**
     * Deterministic, non-degenerate and mutually distinct: exact cosine makes
     * the vector itself the nearest neighbour with score 1.0.
     */
    private static float[] vector(int number) {
        float[] vector = new float[DIM];
        for (int dimension = 0; dimension < DIM; dimension++) {
            vector[dimension] = (float) Math.sin(number * 0.37 + dimension * 1.11)
                    + (dimension == 0 ? 1.0f : 0.0f);
        }
        return vector;
    }

    private static List<IndexedChunk> fixtures() {
        List<IndexedChunk> chunks = new ArrayList<>(CHUNKS);
        for (int number = 0; number < CHUNKS; number++) {
            chunks.add(chunk(number));
        }
        return chunks;
    }

    @Test
    void deletedChunksAreNotSampled() throws Exception {
        // A full rescan deletes and re-inserts chunks; deleted vectors stay in
        // the segment until a merge. Sampling them would be a guaranteed miss.
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(fixtures());
            index.commitAndRefresh();
            // One document = ten of the fifty chunks (docId 1 + number % 5).
            index.deleteDocument(1L);
            index.commitAndRefresh();

            LuceneSearchIndex.AnnRecall recall = index.annSelfRecall(50);
            assertThat(recall.samples()).isEqualTo(40);
            assertThat(recall.hits()).isEqualTo(40);
            assertThat(recall.recall()).isEqualTo(1.0);
        }
    }

    @Test
    void everySampledChunkFindsItselfInTheTopThree() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(fixtures());
            index.commitAndRefresh();

            SearchIndex.AnnRecall recall = index.annSelfRecall(CHUNKS);

            assertThat(recall.status()).isEqualTo("measured");
            assertThat(recall.samples()).isEqualTo(CHUNKS);
            assertThat(recall.hits()).isEqualTo(CHUNKS);
            assertThat(recall.recall()).isEqualTo(1.0);
            // 50/50 is still a sample: Wilson must keep a lower bound below 1.
            assertThat(recall.ciLow()).isBetween(0.9, 1.0);
            assertThat(recall.ciHigh()).isEqualTo(1.0);
            assertThat(recall.durationMs()).isGreaterThanOrEqualTo(0L);
        }
    }

    @Test
    void requestedSamplesAreCappedByTheNumberOfIndexedVectors() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(fixtures());
            index.commitAndRefresh();

            SearchIndex.AnnRecall recall = index.annSelfRecall(200);

            assertThat(recall.samples()).isEqualTo(CHUNKS);
            assertThat(recall.hits()).isEqualTo(CHUNKS);
        }
    }

    @Test
    void zeroSamplesDisablesTheProbe() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(fixtures());
            index.commitAndRefresh();

            SearchIndex.AnnRecall recall = index.annSelfRecall(0);

            assertThat(recall.measured()).isFalse();
            assertThat(recall.status()).isEqualTo("disabled");
            assertThat(recall.samples()).isZero();
        }
    }

    @Test
    void indexWithoutVectorsReportsUnavailable() throws Exception {
        try (LuceneSearchIndex index = index()) {
            index.indexChunks(List.of(new IndexedChunk(1L, "hash-1", 1L,
                    "https://example.test/1", "Manual", "Chapter",
                    "A chunk without any vector.", "db2-luw", "11.5", "PUBLIC_WEB",
                    "APACHE2", "en", 0, 1, 2, null)));
            index.commitAndRefresh();

            SearchIndex.AnnRecall recall = index.annSelfRecall(20);

            assertThat(recall.measured()).isFalse();
            assertThat(recall.status()).isEqualTo("unavailable");
        }
    }
}
