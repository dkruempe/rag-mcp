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

    void markUnchanged(long id, Instant fetchedAt);

    long nextRev();

    void replaceContent(long id, String title, String product, String productVersion, String lang,
            String mime, String contentHash, String rawPath, long rev, Instant at);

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
