package io.github.dkruempe.kb.ingest.parse;

/**
 * Signals a valid document that carries no indexable content, for example a
 * Markdown stub page that contains only YAML front matter and Liquid
 * {@code include} tags.
 *
 * <p>This is not a malformed document: the bytes are well formed and the page
 * is expected upstream. Ingest stores the content hash with zero chunks instead
 * of skipping or failing it, so stale chunks from an earlier version are
 * removed and a later run takes the unchanged fast path.</p>
 *
 * <p>The message must not embed a raw source URI: a URL can carry a token in
 * its userinfo or query. Callers pass the external id or a redacted URI.</p>
 */
public class EmptyDocumentException extends RuntimeException {

    public EmptyDocumentException(String message) {
        super(message);
    }
}
