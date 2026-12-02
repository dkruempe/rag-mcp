package io.github.dkruempe.kb.ingest.parse;

import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;

/**
 * Strategy for turning a raw fetched document into the parser-independent
 * {@link NormDoc} representation.
 *
 * <p>Implementations must be stateless and thread-safe: a single instance may
 * be used concurrently for many documents. All mutable state belongs to the
 * invocation, never to the parser instance.</p>
 */
public interface DocumentParser {

    /**
     * @param mime MIME type reported by the fetcher, may be {@code null}
     * @param uri  document URI, may be {@code null}
     * @return {@code true} when this parser can handle the document
     */
    boolean supports(String mime, String uri);

    /**
     * Parses the raw bytes.
     *
     * @throws io.github.dkruempe.kb.ingest.MalformedDocumentException when the document
     *         contains no usable content or cannot be decoded
     */
    NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config);
}
