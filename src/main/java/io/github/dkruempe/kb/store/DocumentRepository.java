package io.github.dkruempe.kb.store;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.DocumentSummary;
import io.github.dkruempe.kb.domain.DuplicateTitleGroup;
import io.github.dkruempe.kb.domain.SourceSummary;

public interface DocumentRepository {

    Optional<DocumentRecord> findById(long id);

    Optional<DocumentRecord> findBySourceAndExternalId(long sourceId, String externalId);

    long createPending(DocumentRecord draft);

    void markPending(long id);

    /** Updates discovery metadata (title/product/version/lang/mime) without touching chunks. */
    void updateMetadata(long id, String title, String product, String productVersion,
            String lang, String mime, long rev, Instant at);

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

    /** Takes an ACTIVE document out of the search index without deleting its chunks. */
    void markDisabled(long id, long rev, Instant at);

    /** Re-enables a DISABLED document; the next index catch-up reindexes its chunks. */
    void markActive(long id, long rev, Instant at);

    /**
     * Admin listing, newest first. {@code query} matches title, external id or
     * URI case-insensitively; blank/null means no text filter.
     */
    List<DocumentRecord> findRecent(String query, DocumentStatus status, int limit);

    /**
     * Read-only, paged corpus listing ordered by title then id. Every filter is
     * optional: {@code sourceName} is a case-insensitive exact source name,
     * {@code products} is a set of concrete product values (callers expand
     * aliases such as {@code db2} before calling), {@code lang} is a
     * case-insensitive language code and {@code status == null} means every
     * status. Each row carries its chunk count; documents without chunks are
     * listed with zero.
     */
    List<DocumentSummary> findSummaries(String sourceName, List<String> products, String lang,
            DocumentStatus status, int limit, int offset);

    /**
     * Same listing with an optional title/URI text filter and an explicit sort.
     * {@code titleQuery} is a case-insensitive substring; {@code sort} is one of
     * {@code title_asc} (default), {@code title_desc} or {@code chunks_desc}.
     */
    List<DocumentSummary> findSummaries(String sourceName, List<String> products, String lang,
            DocumentStatus status, String titleQuery, String sort, int limit, int offset);

    /** Count matching the filters of {@link #findSummaries} without paging. */
    long countSummaries(String sourceName, List<String> products, String lang,
            DocumentStatus status);

    /** Same count with the optional title/URI text filter. */
    long countSummaries(String sourceName, List<String> products, String lang,
            DocumentStatus status, String titleQuery);

    List<Long> findPendingIds();

    List<DocumentRecord> findChangedSince(long rev);

    List<DocumentRecord> findActive();

    List<DocumentRecord> findActiveBySource(long sourceId);

    List<String> findExternalIdsBySource(long sourceId);

    /**
     * Distinct non-blank {@code product} values of ACTIVE documents, ordered by
     * the database's collation. Used to build the read-only search filters.
     */
    List<String> findDistinctProducts();

    /** Distinct non-blank {@code lang} values of ACTIVE documents. */
    List<String> findDistinctLanguages();

    /** Distinct non-blank {@code license_tag} values of ACTIVE documents. */
    List<String> findDistinctLicenseTags();

    /**
     * Distinct non-blank {@code product_version} values per source of ACTIVE
     * documents, sorted by version. Sources without versioned documents are
     * absent from the map.
     */
    Map<Long, List<String>> findVersionsBySource();

    /**
     * Distinct non-blank {@code product} values per source of ACTIVE documents,
     * ordered by product. Lets {@code kb_list_sources} show the product scope of
     * each source; a mixed-source corpus may contain several products in one
     * source. The default keeps existing repository implementations source-only.
     */
    default Map<Long, List<String>> findProductsBySource() {
        return Map.of();
    }

    /**
     * Distinct non-blank {@code product_version} values of the ACTIVE documents
     * of one product, ordered by version. Used to tell a caller which versions a
     * version filter could have matched.
     */
    List<String> findVersionsByProduct(String product);

    /**
     * ACTIVE documents grouped by normalised title ({@code LOWER(TRIM(title))}).
     * Only groups with more than one document are returned. Each row carries the
     * owning source name, the pinned version, the URI, the stored chunk count and
     * the hash of the first chunk (ordinal order), so a caller can tell a
     * cross-source copy from a divergent page without reading chunk text.
     */
    List<DuplicateTitleGroup> findDuplicateTitleGroups();

    /**
     * ACTIVE documents grouped by raw {@code content_hash}. Only hashes shared
     * by more than one ACTIVE document are returned; this is the exact-duplicate
     * set, independent of title and source. Implementations without a cheap
     * query return an empty list and the report then says so.
     */
    default List<io.github.dkruempe.kb.domain.DuplicateContentGroup>
            findDuplicateContentGroups() {
        return List.of();
    }

    /**
     * Every {@code raw_path} referenced by any document, independent of status.
     * Retention must never delete a blob a PENDING or FAILED document can still
     * need for a retry. Paths are relative to {@code $KB_HOME/raw}.
     */
    default java.util.Set<String> referencedRawPaths() {
        return java.util.Set.of();
    }

    /** Persisted page count and bookmarks of a document; empty defaults for old rows. */
    record PageInfo(Integer pageCount, java.util.List<io.github.dkruempe.kb.domain.DocumentOutlineEntry>
            outline) {

        public static final PageInfo EMPTY = new PageInfo(null, java.util.List.of());

        public PageInfo {
            outline = outline == null ? java.util.List.of() : java.util.List.copyOf(outline);
        }
    }

    /**
     * Replaces the stored page structure. Called by the ingest writer for
     * paginated sources; rows ingested before schema v11 keep null/empty.
     */
    default void updatePageInfo(long docId, Integer pageCount,
            java.util.List<io.github.dkruempe.kb.domain.DocumentOutlineEntry> outline) {
        // No-op for implementations that predate page persistence.
    }

    /** Stored page structure; {@link PageInfo#EMPTY} when nothing is persisted. */
    default PageInfo findPageInfo(long docId) {
        return PageInfo.EMPTY;
    }

    /**
     * Chunk count per source ({@code chunk JOIN document GROUP BY source_id}).
     * Sources without chunks are absent from the map.
     */
    default Map<Long, Long> countChunksBySource() {
        return Map.of();
    }

    /** Copies of {@code summaries} carrying their distinct product versions. */
    default List<SourceSummary> attachVersions(List<SourceSummary> summaries) {
        Map<Long, List<String>> versions = findVersionsBySource();
        return summaries.stream()
                .map(summary -> summary.withVersions(versions.getOrDefault(summary.id(), List.of())))
                .toList();
    }

    long count();

    long countByStatus(DocumentStatus status);

    long maxRev();

    /**
     * Content-derived corpus fingerprint: document count plus a SHA-256 over
     * the ordered {@code id:content_hash} rows. Unlike {@code rev} or
     * {@code lucene_gen}, this changes only when the ingested document content
     * changes.
     */
    default String corpusFingerprint() {
        return null;
    }
}
