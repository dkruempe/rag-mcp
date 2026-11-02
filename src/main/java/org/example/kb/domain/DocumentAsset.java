package org.example.kb.domain;

/**
 * A locally captured asset referenced by a document, for example an AsciiDoc
 * image. {@code logicalPath} is the path written in the source;
 * {@code blobPath} is the content-addressed relative path below
 * {@code $KB_HOME/raw}.
 */
public record DocumentAsset(
        long docId,
        String logicalPath,
        String blobPath,
        String mime,
        long size) {
}
