package io.github.dkruempe.kb.domain;

import java.util.List;

/**
 * ACTIVE documents that share one raw-content hash. Their bytes are identical,
 * regardless of title, source or product metadata, so this is the only group
 * shape that can justify a drop without a content review.
 *
 * @param contentHash the shared SHA-256 of the raw document
 * @param documents   the documents carrying it, ordered by id
 */
public record DuplicateContentGroup(String contentHash, List<DuplicateDocument> documents) {

    public DuplicateContentGroup {
        documents = documents == null ? List.of() : List.copyOf(documents);
    }
}
