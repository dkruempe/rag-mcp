package org.example.kb.ingest;

/**
 * Fetched document payload with optional HTTP validators. {@code etag} and
 * {@code lastModified} are captured from a 200 response and persisted so the
 * next run can issue a conditional request.
 */
public record RawDocument(byte[] content, String mime, String uri, String etag,
        String lastModified) {

    public RawDocument {
        if (content == null) {
            throw new IllegalArgumentException("content must not be null");
        }
    }

    /** Convenience constructor for sources without HTTP validators. */
    public RawDocument(byte[] content, String mime, String uri) {
        this(content, mime, uri, null, null);
    }
}
