package io.github.dkruempe.kb.embed;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class VectorCodecTest {

    @Test
    void roundTripsFloat32LittleEndian() {
        float[] vector = {1.0f, -2.5f, 0.0f, 3.25f};

        byte[] bytes = VectorCodec.encode(vector);
        float[] decoded = VectorCodec.decode(bytes, vector.length);

        assertThat(bytes).hasSize(vector.length * Float.BYTES);
        assertThat(decoded).containsExactly(vector);
        // 1.0f is 0x3F800000 big-endian, so the little-endian encoding starts with 00.
        assertThat(bytes[0]).isZero();
        assertThat(bytes[3]).isEqualTo((byte) 0x3F);
    }

    @Test
    void rejectsWrongLength() {
        assertThatThrownBy(() -> VectorCodec.decode(new byte[3], 1))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Expected 4 bytes");
    }

    @Test
    void normalizesToUnitLength() {
        float[] vector = VectorCodec.normalize(new float[] {3f, 4f});

        assertThat(vector[0]).isEqualTo(0.6f);
        assertThat(vector[1]).isEqualTo(0.8f);
        assertThat(Math.sqrt(vector[0] * vector[0] + vector[1] * vector[1]))
                .isCloseTo(1.0, org.assertj.core.data.Offset.offset(1e-6));
    }

    @Test
    void leavesZeroVectorUntouched() {
        assertThat(VectorCodec.normalize(new float[] {0f, 0f})).containsExactly(0f, 0f);
    }

    @Test
    void roundTripsFloat16AndDetectsTheWidth() {
        float[] vector = {0.6f, -0.8f, 0.0f, 0.123456f};

        byte[] half = VectorCodec.encodeHalf(vector);
        float[] decoded = VectorCodec.decodeHalf(half, vector.length);

        assertThat(half).hasSize(vector.length * Short.BYTES);
        // binary16 keeps ~11 bits of mantissa, so 0.6 and 0.8 are exact enough
        // for the heading cosine but not bit-identical to float32.
        assertThat(decoded).hasSize(vector.length);
        for (int i = 0; i < vector.length; i++) {
            assertThat(decoded[i]).isCloseTo(vector[i], org.assertj.core.data.Offset.offset(5e-4f));
        }
        assertThat(VectorCodec.decodeAny(half, vector.length))
                .containsExactly(VectorCodec.decodeHalf(half, vector.length));
        assertThat(VectorCodec.decodeAny(VectorCodec.encode(vector), vector.length))
                .containsExactly(vector);
    }

    @Test
    void rejectsWrongHalfLength() {
        assertThatThrownBy(() -> VectorCodec.decodeHalf(new byte[3], 2))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Expected 4 bytes");
    }
}
