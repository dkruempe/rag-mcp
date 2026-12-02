package io.github.dkruempe.kb.config;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.util.Map;

import org.junit.jupiter.api.Test;

class KbPropertiesTest {

    @Test
    void productScopedChunkCapOverridesTheDefault() {
        KbProperties properties = new KbProperties();
        properties.getSearch().setMaxChunksPerDoc(2);
        properties.getSearch().setMaxChunksPerDocByProduct(Map.of("db2", 4, "cics", 4));

        assertThat(properties.getSearch().maxChunksPerDoc("db2")).isEqualTo(4);
        assertThat(properties.getSearch().maxChunksPerDoc("DB2")).isEqualTo(4);
        assertThat(properties.getSearch().maxChunksPerDoc("spring-boot")).isEqualTo(2);
        assertThat(properties.getSearch().maxChunksPerDoc(null)).isEqualTo(2);
    }

    @Test
    void invalidProductCapFallsBackToTheDefault() {
        KbProperties properties = new KbProperties();
        properties.getSearch().setMaxChunksPerDoc(3);
        properties.getSearch().setMaxChunksPerDocByProduct(Map.of("db2", 0));

        assertThat(properties.getSearch().maxChunksPerDoc("db2")).isEqualTo(3);
    }

    @Test
    void nullMapAndBlankProductAreSafe() {
        KbProperties properties = new KbProperties();
        properties.getSearch().setMaxChunksPerDoc(3);
        properties.getSearch().setMaxChunksPerDocByProduct(null);

        assertThat(properties.getSearch().maxChunksPerDoc("db2")).isEqualTo(3);
        assertThat(properties.getSearch().maxChunksPerDoc(" ")).isEqualTo(3);
        assertThat(properties.getSearch().maxChunksPerDoc("  DB2  ")).isEqualTo(3);
    }

    @Test
    void headingVectorBoostDefaultsToTheMeasuredIbmOptimum() {
        KbProperties properties = new KbProperties();

        assertThat(properties.getSearch().getHeadingVectorBoost()).isEqualTo(14.0);

        properties.getSearch().setHeadingVectorBoost(3.0);
        assertThat(properties.getSearch().getHeadingVectorBoost()).isEqualTo(3.0);
        properties.getSearch().setHeadingVectorBoost(0);
        assertThat(properties.getSearch().getHeadingVectorBoost()).isZero();
    }

    @Test
    void tableBoostDefaultsToOffAndAcceptsAProductAllowlist() {
        KbProperties properties = new KbProperties();

        assertThat(properties.getSearch().getTableBoost()).isZero();
        assertThat(properties.getSearch().getTableBoostProducts()).isEmpty();

        properties.getSearch().setTableBoost(0.5);
        properties.getSearch().setTableBoostProducts(java.util.List.of("db2-luw", "cics"));
        assertThat(properties.getSearch().getTableBoost()).isEqualTo(0.5);
        assertThat(properties.getSearch().getTableBoostProducts())
                .containsExactly("db2-luw", "cics");
    }

    @Test
    void headingVectorEncodingDefaultsToFloat16AndRejectsUnknownValues() {
        KbProperties properties = new KbProperties();

        assertThat(properties.getIndex().getHeadingVectorEncoding()).isEqualTo("float16");
        assertThat(properties.getIndex().isHalfPrecisionHeadingVector()).isTrue();

        properties.getIndex().setHeadingVectorEncoding("FLOAT32");
        assertThat(properties.getIndex().getHeadingVectorEncoding()).isEqualTo("float32");
        assertThat(properties.getIndex().isHalfPrecisionHeadingVector()).isFalse();

        properties.getIndex().setHeadingVectorEncoding(null);
        assertThat(properties.getIndex().getHeadingVectorEncoding()).isEqualTo("float16");

        assertThatThrownBy(() -> properties.getIndex().setHeadingVectorEncoding("float8"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("heading-vector-encoding");
    }

    @Test
    void embeddingDefaultsUseAutoThreads() {
        KbProperties properties = new KbProperties();

        // 0 = AUTO: resolved per host when the ONNX session is created.
        assertThat(properties.getEmbedding().getThreads()).isZero();
        // The measured change is thread count only; model shape stays put.
        assertThat(properties.getEmbedding().getBatchSize()).isEqualTo(16);
        assertThat(properties.getEmbedding().getDim()).isEqualTo(768);
        assertThat(properties.getEmbedding().getModel()).isEqualTo("multilingual-e5-base");
        assertThat(properties.getEmbedding().isWarmup()).isTrue();
    }

    @Test
    void preflightDefaultsAndShortAliasesShareTheSameValues() {
        KbProperties properties = new KbProperties();
        assertThat(properties.getPreflight().getLimit()).isEqualTo(5);
        assertThat(properties.getPreflight().getPreviewChunks()).isEqualTo(3);

        properties.setLimit(2);
        properties.setPreviewChunks(0);

        assertThat(properties.getPreflight().getLimit()).isEqualTo(2);
        assertThat(properties.getPreflight().getPreviewChunks()).isZero();
    }
}
