package org.example.kb.store;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;

public interface DocumentRepository {

    Optional<DocumentRecord> findById(long id);

    Optional<DocumentRecord> findBySourceAndExternalId(long sourceId, String externalId);

    long createPending(DocumentRecord draft);

    void markPending(long id);

    int markPendingForSource(long sourceId);

    /**
     * Marks a document as FAILED after a skip. The reason is recorded in
     * {@code skipped_item} by the skip listener; this repository only owns the
     * document status.
     */
    void markFailed(long id, String reason);

    /** Resets FAILED documents to PENDING; {@code sourceId == null} means all sources. */
    int resetFailed(Long sourceId);

    void markUnchanged(long id, Instant fetchedAt);

    long nextRev();

    void replaceContent(long id, String title, String product, String productVersion, String lang,
            String mime, String contentHash, String etag, String lastModified, String rawPath,
            long rev, Instant at);

    /**
     * Backwards-compatible variant for callers without HTTP validators.
     */
    default void replaceContent(long id, String title, String product, String productVersion,
            String lang, String mime, String contentHash, String rawPath, long rev, Instant at) {
        replaceContent(id, title, product, productVersion, lang, mime, contentHash, null, null,
                rawPath, rev, at);
    }

    void markDeleted(long id, long rev, Instant at);

    List<Long> findPendingIds();

    List<DocumentRecord> findChangedSince(long rev);

    List<DocumentRecord> findActive();

    List<DocumentRecord> findActiveBySource(long sourceId);

    List<String> findExternalIdsBySource(long sourceId);

    long count();

    long countByStatus(DocumentStatus status);

    long maxRev();
}
