package org.example.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class LuceneDocumentFactoryTest {

    @Test
    void onlyGivesVectorsToChunksWithEnoughLetters() {
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("©")).isFalse();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("5.6")).isFalse();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("2023-02-06")).isFalse();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("   ")).isFalse();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("None.")).isTrue();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("Spring Batch")).isTrue();
    }
}
