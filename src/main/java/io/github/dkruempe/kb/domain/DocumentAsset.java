package io.github.dkruempe.kb.domain;

/**
 * A locally captured asset referenced by a document, for example an AsciiDoc
 * image. {@code logicalPath} is the path written in the source;
 * {@code blobPath} is the content-addressed relative path below
 * {@code $KB_HOME/raw}. {@code description} is optional searchable text; for
 * vector diagrams it holds the token lines so the reader can associate the
 * image with the right chunk.
 */
public record DocumentAsset(
        long docId,
        String logicalPath,
        String blobPath,
        String mime,
        long size,
        String description) {

    public DocumentAsset(long docId, String logicalPath, String blobPath, String mime, long size) {
        this(docId, logicalPath, blobPath, mime, size, null);
    }
}
