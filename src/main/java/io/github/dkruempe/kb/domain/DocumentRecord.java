package io.github.dkruempe.kb.domain;

import java.time.Instant;

public record DocumentRecord(
        long id,
        long sourceId,
        String externalId,
        String uri,
        String title,
        String product,
        String productVersion,
        String lang,
        String mime,
        String licenseTag,
        String contentHash,
        String etag,
        String lastModified,
        String rawPath,
        long rev,
        DocumentStatus status,
        Instant fetchedAt,
        Instant updatedAt) {

    public DocumentRecord withStatus(DocumentStatus newStatus) {
        return new DocumentRecord(id, sourceId, externalId, uri, title, product, productVersion, lang,
                mime, licenseTag, contentHash, etag, lastModified, rawPath, rev, newStatus, fetchedAt,
                updatedAt);
    }
}
