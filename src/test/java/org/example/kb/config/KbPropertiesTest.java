package org.example.kb.config;

import static org.assertj.core.api.Assertions.assertThat;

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
}
