package io.github.dkruempe.kb.index;

import static org.assertj.core.api.Assertions.assertThat;

import org.apache.lucene.document.Document;
import io.github.dkruempe.kb.domain.IndexedChunk;
import io.github.dkruempe.kb.embed.VectorCodec;
import org.junit.jupiter.api.Test;

class LuceneDocumentFactoryTest {

    private static final float[] HEADING_VECTOR = {0.6f, -0.8f, 0.0f, 1.0f};

    @Test
    void onlyGivesVectorsToChunksWithEnoughLetters() {
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("©")).isFalse();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("5.6")).isFalse();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("2023-02-06")).isFalse();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("   ")).isFalse();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("None.")).isTrue();
        assertThat(LuceneDocumentFactory.hasVectorWorthyText("Spring Batch")).isTrue();
    }

    @Test
    void storesTheHeadingVectorAsFloat32ByDefault() {
        Document document = LuceneDocumentFactory.toDocument(chunk("A document about locking."));

        assertThat(storedBytes(document)).hasSize(HEADING_VECTOR.length * Float.BYTES);
        assertThat(VectorCodec.decode(storedBytes(document), HEADING_VECTOR.length))
                .containsExactly(HEADING_VECTOR);
    }

    @Test
    void storesTheHeadingVectorAsFloat16WhenEnabled() {
        Document document = LuceneDocumentFactory.toDocument(
                chunk("A document about locking."), true);

        byte[] stored = storedBytes(document);
        assertThat(stored).hasSize(HEADING_VECTOR.length * Short.BYTES);
        float[] decoded = VectorCodec.decodeHalf(stored, HEADING_VECTOR.length);
        assertThat(decoded[0]).isCloseTo(0.6f, org.assertj.core.data.Offset.offset(5e-4f));
        assertThat(decoded[1]).isCloseTo(-0.8f, org.assertj.core.data.Offset.offset(5e-4f));
    }

    @Test
    void skipsTheHeadingVectorForNonVectorWorthyTextEvenWhenEnabled() {
        Document document = LuceneDocumentFactory.toDocument(chunk("5.6"), true);

        assertThat(document.getBinaryValue(LuceneFields.HEADING_VECTOR)).isNull();
    }

    private static byte[] storedBytes(Document document) {
        var ref = document.getBinaryValue(LuceneFields.HEADING_VECTOR);
        return java.util.Arrays.copyOfRange(ref.bytes, ref.offset, ref.offset + ref.length);
    }

    private static IndexedChunk chunk(String body) {
        return new IndexedChunk(1L, "hash-1", 1L, "https://example.test/1",
                "A document", "Heading > Section", body, "db2-luw", "11.5",
                "PUBLIC_WEB", "APACHE2", "en", 0, 1, 2,
                new float[] {1f, 0f, 0f, 0f}, HEADING_VECTOR);
    }
}
