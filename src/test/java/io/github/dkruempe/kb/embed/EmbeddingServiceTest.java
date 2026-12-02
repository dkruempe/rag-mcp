package io.github.dkruempe.kb.embed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.config.OnnxSelfTestState;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.store.EmbeddingRepository;
import io.github.dkruempe.kb.util.Hashes;
import org.junit.jupiter.api.Test;

class EmbeddingServiceTest {

    private static final float[] A = {1f, 0f, 0f};
    private static final float[] B = {0f, 1f, 0f};

    @Test
    void embedsOnlyMissingHashesAndStoresThem() {
        FakeModel model = new FakeModel(List.of(B));
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        when(repository.find("a", "fake")).thenReturn(Optional.of(A));
        when(repository.find("b", "fake")).thenReturn(Optional.empty());
        EmbeddingService service = new EmbeddingService(model, repository);

        List<IndexedChunk> result = service.withVectors(List.of(chunk(1L, "a"), chunk(2L, "b")));

        assertThat(result).extracting(IndexedChunk::vector).containsExactly(A, B);
        verify(repository).save("b", "fake", B);
        verify(repository, never()).save(eq("a"), eq("fake"), any(float[].class));
    }

    @Test
    void deduplicatesIdenticalHashesWithinOneBatch() {
        FakeModel model = new FakeModel(List.of(A));
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        when(repository.find("a", "fake")).thenReturn(Optional.empty());
        EmbeddingService service = new EmbeddingService(model, repository);

        List<IndexedChunk> result = service.withVectors(
                List.of(chunk(1L, "a"), chunk(2L, "a")));

        assertThat(result).extracting(IndexedChunk::vector).containsExactly(A, A);
        assertThat(model.passageCalls).isEqualTo(1);
        verify(repository).save("a", "fake", A);
    }

    @Test
    void passesThroughWhenModelUnavailable() {
        FakeModel model = new FakeModel(List.of());
        model.available = false;
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        EmbeddingService service = new EmbeddingService(model, repository);

        List<IndexedChunk> chunks = List.of(chunk(1L, "a"));
        assertThat(service.withVectors(chunks)).isSameAs(chunks);
        assertThat(service.queryVector("anything")).isEmpty();
        assertThat(service.withHeadingVectors(chunks)).isSameAs(chunks);
    }

    @Test
    void cachesHeadingVectorsByHeadingTextAndStoresThemOnce() {
        FakeModel model = new FakeModel(List.of(A));
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        String headingModel = "fake#heading";
        String headingHash = Hashes.sha256Hex("heading");
        when(repository.find(headingHash, headingModel)).thenReturn(Optional.empty());
        EmbeddingService service = new EmbeddingService(model, repository);

        List<IndexedChunk> result = service.withHeadingVectors(
                List.of(chunk(1L, "a"), chunk(2L, "b")));

        assertThat(result).extracting(IndexedChunk::headingVector).containsExactly(A, A);
        assertThat(model.passageCalls).isEqualTo(1);
        verify(repository, times(1)).save(headingHash, headingModel, A);
    }

    @Test
    void reusesCachedHeadingVectorsWithoutEmbedding() {
        FakeModel model = new FakeModel(List.of());
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        String headingModel = "fake#heading";
        String headingHash = Hashes.sha256Hex("heading");
        when(repository.find(headingHash, headingModel)).thenReturn(Optional.of(B));
        EmbeddingService service = new EmbeddingService(model, repository);

        List<IndexedChunk> result = service.withHeadingVectors(List.of(chunk(1L, "a")));

        assertThat(result).extracting(IndexedChunk::headingVector).containsExactly(B);
        assertThat(model.passageCalls).isZero();
        verify(repository, never()).save(eq(headingHash), eq(headingModel), any(float[].class));
    }

    @Test
    void headingContextUsesASeparateCacheKeyAndPassageText() {
        FakeModel model = new FakeModel(List.of(A));
        model.capture = true;
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        when(repository.find("a", "fake#ctx")).thenReturn(Optional.empty());
        EmbeddingService service = new EmbeddingService(model, repository, true);

        List<IndexedChunk> result = service.withVectors(List.of(chunk(1L, "a")));

        assertThat(result).extracting(IndexedChunk::vector).containsExactly(A);
        assertThat(model.lastTexts).hasSize(1);
        assertThat(model.lastTexts.get(0)).startsWith("heading\nbody");
        verify(repository).save("a", "fake#ctx", A);
        assertThat(service.bodyModelId()).isEqualTo("fake#ctx");
    }

    @Test
    void pruneOrphansIsSkippedWhenModelUnavailable() {
        FakeModel model = new FakeModel(List.of());
        model.available = false;
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        EmbeddingService service = new EmbeddingService(model, repository);

        assertThat(service.pruneOrphans()).isZero();
        verify(repository, never()).deleteOrphans(any());
    }

    @Test
    void pruneOrphansDelegatesToTheBodyModelAndSwallowsFailures() {
        FakeModel model = new FakeModel(List.of());
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        when(repository.deleteOrphans("fake")).thenReturn(3);
        EmbeddingService service = new EmbeddingService(model, repository);

        assertThat(service.pruneOrphans()).isEqualTo(3);
        verify(repository).deleteOrphans("fake");

        when(repository.deleteOrphans("fake")).thenThrow(new IllegalStateException("db gone"));
        assertThat(service.pruneOrphans()).isZero();
    }

    @Test
    void pruneOrphansUsesTheHeadingContextBodyModel() {
        FakeModel model = new FakeModel(List.of());
        EmbeddingRepository repository = mock(EmbeddingRepository.class);
        when(repository.deleteOrphans("fake#ctx")).thenReturn(1);
        EmbeddingService service = new EmbeddingService(model, repository, true);

        assertThat(service.pruneOrphans()).isEqualTo(1);
        verify(repository, never()).deleteOrphans("fake#heading");
    }

    @Test
    void selfTestPassesForAFiniteVectorWithTheConfiguredDimension() {
        EmbeddingService service = new EmbeddingService(new FakeModel(List.of()),
                mock(EmbeddingRepository.class));

        OnnxSelfTestState.Result result = service.selfTest();

        assertThat(result.status()).isEqualTo(OnnxSelfTestState.PASSED);
        assertThat(service.available()).isTrue();
    }

    @Test
    void failedSelfTestDisablesVectorUseAndFallsBackToKeyword() {
        FakeModel model = new FakeModel(List.of());
        model.queryFails = true;
        EmbeddingService service = new EmbeddingService(model, mock(EmbeddingRepository.class));

        OnnxSelfTestState.Result result = service.selfTest();

        assertThat(result.status()).isEqualTo(OnnxSelfTestState.FAILED);
        assertThat(result.detail()).contains("onnx session failed");
        assertThat(service.available()).isFalse();
        assertThat(service.queryVector("db2 lock table")).isEmpty();
        assertThat(service.coverage().vectors()).isZero();
    }

    @Test
    void selfTestIsSkippedWhenTheModelIsUnavailable() {
        FakeModel model = new FakeModel(List.of());
        model.available = false;
        EmbeddingService service = new EmbeddingService(model, mock(EmbeddingRepository.class));

        OnnxSelfTestState.Result result = service.selfTest();

        assertThat(result.status()).isEqualTo(OnnxSelfTestState.SKIPPED);
        assertThat(model.queryCalls).isZero();
    }

    private static IndexedChunk chunk(long id, String hash) {
        return new IndexedChunk(id, hash, 1L, "uri", "title", "heading", "body", "product", "1.0",
                "GIT_REPO", "APACHE2", "en", 0, 1, 2, null);
    }

    private static final class FakeModel implements EmbeddingModel {
        private final List<float[]> passages;
        private boolean available = true;
        private boolean capture;
        private boolean queryFails;
        private int passageCalls;
        private int queryCalls;
        private List<String> lastTexts = List.of();

        private FakeModel(List<float[]> passages) {
            this.passages = passages;
        }

        @Override
        public String modelId() {
            return "fake";
        }

        @Override
        public int dimension() {
            return 3;
        }

        @Override
        public boolean available() {
            return available;
        }

        @Override
        public float[] embedQuery(String text) {
            queryCalls++;
            if (queryFails) {
                throw new IllegalStateException("onnx session failed");
            }
            return A;
        }

        @Override
        public List<float[]> embedPassages(List<String> texts) {
            passageCalls++;
            if (capture) {
                lastTexts = List.copyOf(texts);
            }
            return passages.subList(0, texts.size());
        }

        @Override
        public void close() {
        }
    }
}
