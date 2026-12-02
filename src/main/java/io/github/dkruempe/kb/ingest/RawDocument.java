package io.github.dkruempe.kb.ingest;

import java.nio.file.Path;

/**
 * Fetched document payload with optional HTTP validators. {@code etag} and
 * {@code lastModified} are captured from a 200 response and persisted so the
 * next run can issue a conditional request. {@code sourcePath} is set by local
 * connectors (git checkout, directory source) so ingest-time presentation can
 * resolve sibling assets such as images.
 */
public record RawDocument(byte[] content, String mime, String uri, String etag,
        String lastModified, Path sourcePath, Path assetRoot) {

    public RawDocument {
        if (content == null) {
            throw new IllegalArgumentException("content must not be null");
        }
    }

    /** Convenience constructor for sources without HTTP validators. */
    public RawDocument(byte[] content, String mime, String uri) {
        this(content, mime, uri, null, null, null, null);
    }

    /** Convenience constructor for HTTP sources with validators. */
    public RawDocument(byte[] content, String mime, String uri, String etag,
            String lastModified) {
        this(content, mime, uri, etag, lastModified, null, null);
    }

    /** Convenience constructor for local sources without a separate asset root. */
    public RawDocument(byte[] content, String mime, String uri, String etag,
            String lastModified, Path sourcePath) {
        this(content, mime, uri, etag, lastModified, sourcePath, null);
    }
}
