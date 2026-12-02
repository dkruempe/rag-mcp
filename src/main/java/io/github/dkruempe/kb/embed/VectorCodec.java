package io.github.dkruempe.kb.embed;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * Float32 little-endian encoding for the Derby {@code embedding.vector} BLOB.
 * Fixed width per dimension keeps the BLOB compact and platform independent.
 */
public final class VectorCodec {

    private VectorCodec() {
    }

    public static byte[] encode(float[] vector) {
        if (vector == null) {
            throw new IllegalArgumentException("vector must not be null");
        }
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Float.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (float value : vector) {
            buffer.putFloat(value);
        }
        return buffer.array();
    }

    public static float[] decode(byte[] bytes, int dim) {
        if (bytes == null || bytes.length != dim * Float.BYTES) {
            throw new IllegalArgumentException("Expected " + (dim * Float.BYTES)
                    + " bytes for dim " + dim + ", got " + (bytes == null ? 0 : bytes.length));
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] vector = new float[dim];
        for (int i = 0; i < dim; i++) {
            vector[i] = buffer.getFloat();
        }
        return vector;
    }

    /**
     * IEEE-754 binary16 (half precision) encoding, 2 bytes per component.
     * Only the derived Lucene heading vector uses this; the Derby
     * {@code embedding.vector} BLOB stays float32 so the system of record is
     * lossless.
     */
    public static byte[] encodeHalf(float[] vector) {
        if (vector == null) {
            throw new IllegalArgumentException("vector must not be null");
        }
        ByteBuffer buffer = ByteBuffer.allocate(vector.length * Short.BYTES)
                .order(ByteOrder.LITTLE_ENDIAN);
        for (float value : vector) {
            buffer.putShort(Float.floatToFloat16(value));
        }
        return buffer.array();
    }

    public static float[] decodeHalf(byte[] bytes, int dim) {
        if (bytes == null || bytes.length != dim * Short.BYTES) {
            throw new IllegalArgumentException("Expected " + (dim * Short.BYTES)
                    + " bytes for dim " + dim + ", got " + (bytes == null ? 0 : bytes.length));
        }
        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);
        float[] vector = new float[dim];
        for (int i = 0; i < dim; i++) {
            vector[i] = Float.float16ToFloat(buffer.getShort());
        }
        return vector;
    }

    /**
     * Decodes either the float32 or the float16 stored form, chosen by the byte
     * length. Stored Lucene heading vectors can therefore change precision
     * without a format marker and without invalidating older segments: a mixed
     * index (rebuilt with a different {@code kb.index.heading-vector-encoding})
     * still reads every document correctly.
     */
    public static float[] decodeAny(byte[] bytes, int dim) {
        if (bytes != null && bytes.length == dim * Short.BYTES) {
            return decodeHalf(bytes, dim);
        }
        return decode(bytes, dim);
    }

    /**
     * In-place L2 normalization. Zero vectors are left untouched.
     */
    public static float[] normalize(float[] vector) {
        double sum = 0.0;
        for (float value : vector) {
            sum += (double) value * value;
        }
        if (sum == 0.0) {
            return vector;
        }
        float scale = (float) (1.0 / Math.sqrt(sum));
        for (int i = 0; i < vector.length; i++) {
            vector[i] *= scale;
        }
        return vector;
    }
}
