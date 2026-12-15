package io.github.dkruempe.kb.store.jdbc;

import java.sql.Types;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.domain.DocumentSummary;
import io.github.dkruempe.kb.domain.DuplicateDocument;
import io.github.dkruempe.kb.domain.DuplicateTitleGroup;
import io.github.dkruempe.kb.store.DocumentRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcDocumentRepository implements DocumentRepository {

    private static final RowMapper<DocumentRecord> DOCUMENT_MAPPER = (rs, rowNum) -> new DocumentRecord(
            rs.getLong("id"),
            rs.getLong("source_id"),
            rs.getString("external_id"),
            rs.getString("uri"),
            rs.getString("title"),
            rs.getString("product"),
            rs.getString("product_ver"),
            rs.getString("lang"),
            rs.getString("mime"),
            rs.getString("license_tag"),
            rs.getString("content_hash"),
            rs.getString("etag"),
            rs.getString("last_modified"),
            rs.getString("raw_path"),
            rs.getLong("rev"),
            DocumentStatus.valueOf(rs.getString("status")),
            JdbcMapping.instant(rs, "fetched_at"),
            JdbcMapping.instant(rs, "updated_at"));

    private final JdbcClient jdbc;

    public JdbcDocumentRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<DocumentRecord> findById(long id) {
        return jdbc.sql("SELECT * FROM document WHERE id = :id")
                .param("id", id)
                .query(DOCUMENT_MAPPER)
                .optional();
    }

    @Override
    public Optional<DocumentRecord> findBySourceAndExternalId(long sourceId, String externalId) {
        return jdbc.sql("SELECT * FROM document WHERE source_id = :sourceId AND external_id = :externalId")
                .param("sourceId", sourceId)
                .param("externalId", externalId)
                .query(DOCUMENT_MAPPER)
                .optional();
    }

    @Override
    public long createPending(DocumentRecord draft) {
        jdbc.sql("""
                INSERT INTO document (source_id, external_id, uri, title, product, product_ver, lang, mime,
                                      license_tag, content_hash, etag, last_modified, raw_path, rev, status,
                                      fetched_at, updated_at)
                VALUES (:sourceId, :externalId, :uri, :title, :product, :productVersion, :lang, :mime,
                        :licenseTag, :contentHash, :etag, :lastModified, :rawPath, :rev, :status,
                        :fetchedAt, :updatedAt)
                """)
                .param("sourceId", draft.sourceId())
                .param("externalId", draft.externalId())
                .param("uri", draft.uri())
                .param("title", draft.title())
                .param("product", draft.product(), Types.VARCHAR)
                .param("productVersion", draft.productVersion(), Types.VARCHAR)
                .param("lang", draft.lang())
                .param("mime", draft.mime(), Types.VARCHAR)
                .param("licenseTag", draft.licenseTag())
                .param("contentHash", draft.contentHash())
                .param("etag", draft.etag(), Types.VARCHAR)
                .param("lastModified", draft.lastModified(), Types.VARCHAR)
                .param("rawPath", draft.rawPath(), Types.VARCHAR)
                .param("rev", draft.rev())
                .param("status", draft.status().name())
                .param("fetchedAt", JdbcMapping.timestamp(draft.fetchedAt()))
                .param("updatedAt", JdbcMapping.timestamp(draft.updatedAt()))
                .update();
        return jdbc.sql("SELECT id FROM document WHERE source_id = :sourceId AND external_id = :externalId")
                .param("sourceId", draft.sourceId())
                .param("externalId", draft.externalId())
                .query(Long.class)
                .single();
    }

    @Override
    public void markPending(long id) {
        jdbc.sql("UPDATE document SET status = 'PENDING', updated_at = :at WHERE id = :id")
                .param("at", JdbcMapping.timestamp(Instant.now()))
                .param("id", id)
                .update();
    }

    @Override
    public void updateMetadata(long id, String title, String product, String productVersion,
            String lang, String mime, long rev, Instant at) {
        jdbc.sql("""
                UPDATE document
                SET title = :title, product = :product, product_ver = :productVersion,
                    lang = :lang, mime = :mime, rev = :rev, updated_at = :at
                WHERE id = :id
                """)
                .param("title", title)
                .param("product", product)
                .param("productVersion", productVersion)
                .param("lang", lang)
                .param("mime", mime)
                .param("rev", rev)
                .param("at", JdbcMapping.timestamp(at))
                .param("id", id)
                .update();
    }

    @Override
    public int markPendingForSource(long sourceId) {
        return jdbc.sql("""
                UPDATE document SET status = 'PENDING', updated_at = :at
                WHERE source_id = :sourceId AND status = 'ACTIVE'
                """)
                .param("at", JdbcMapping.timestamp(Instant.now()))
                .param("sourceId", sourceId)
                .update();
    }

    @Override
    public void markFailed(long id, String reason) {
        jdbc.sql("UPDATE document SET status = 'FAILED', updated_at = :at WHERE id = :id")
                .param("at", JdbcMapping.timestamp(Instant.now()))
                .param("id", id)
                .update();
    }

    @Override
    public int resetFailed(Long sourceId) {
        if (sourceId == null) {
            return jdbc.sql("""
                    UPDATE document SET status = 'PENDING', updated_at = :at
                    WHERE status = 'FAILED'
                    """)
                    .param("at", JdbcMapping.timestamp(Instant.now()))
                    .update();
        }
        return jdbc.sql("""
                UPDATE document SET status = 'PENDING', updated_at = :at
                WHERE status = 'FAILED' AND source_id = :sourceId
                """)
                .param("at", JdbcMapping.timestamp(Instant.now()))
                .param("sourceId", sourceId)
                .update();
    }

    @Override
    public void markUnchanged(long id, Instant fetchedAt) {
        jdbc.sql("""
                UPDATE document SET status = 'ACTIVE', fetched_at = :fetchedAt, updated_at = :fetchedAt
                WHERE id = :id
                """)
                .param("fetchedAt", JdbcMapping.timestamp(fetchedAt))
                .param("id", id)
                .update();
    }

    @Override
    public long nextRev() {
        Long value = jdbc.sql("VALUES NEXT VALUE FOR document_rev_seq").query(Long.class).single();
        if (value == null) {
            throw new IllegalStateException("document_rev_seq returned no value");
        }
        return value;
    }

    @Override
    public void replaceContent(long id, String title, String product, String productVersion, String lang,
            String mime, String contentHash, String etag, String lastModified, String rawPath,
            long rev, Instant at) {
        jdbc.sql("""
                UPDATE document
                SET title = :title, product = :product, product_ver = :productVersion, lang = :lang,
                    mime = :mime, content_hash = :contentHash, etag = :etag,
                    last_modified = :lastModified, raw_path = :rawPath, rev = :rev,
                    status = 'ACTIVE', fetched_at = :at, updated_at = :at
                WHERE id = :id
                """)
                .param("title", title)
                .param("product", product, Types.VARCHAR)
                .param("productVersion", productVersion, Types.VARCHAR)
                .param("lang", lang)
                .param("mime", mime, Types.VARCHAR)
                .param("contentHash", contentHash)
                .param("etag", etag, Types.VARCHAR)
                .param("lastModified", lastModified, Types.VARCHAR)
                .param("rawPath", rawPath, Types.VARCHAR)
                .param("rev", rev)
                .param("at", JdbcMapping.timestamp(at))
                .param("id", id)
                .update();
    }

    @Override
    public void markDeleted(long id, long rev, Instant at) {
        jdbc.sql("""
                UPDATE document SET status = 'DELETED', rev = :rev, updated_at = :at WHERE id = :id
                """)
                .param("rev", rev)
                .param("at", JdbcMapping.timestamp(at))
                .param("id", id)
                .update();
    }

    @Override
    public void markDisabled(long id, long rev, Instant at) {
        jdbc.sql("""
                UPDATE document SET status = 'DISABLED', rev = :rev, updated_at = :at
                WHERE id = :id
                """)
                .param("rev", rev)
                .param("at", JdbcMapping.timestamp(at))
                .param("id", id)
                .update();
    }

    @Override
    public void markActive(long id, long rev, Instant at) {
        jdbc.sql("""
                UPDATE document SET status = 'ACTIVE', rev = :rev, updated_at = :at
                WHERE id = :id
                """)
                .param("rev", rev)
                .param("at", JdbcMapping.timestamp(at))
                .param("id", id)
                .update();
    }

    @Override
    public List<DocumentRecord> findRecent(String query, DocumentStatus status, int limit) {
        StringBuilder sql = new StringBuilder("SELECT * FROM document WHERE 1 = 1");
        String normalized = query == null || query.isBlank()
                ? null : query.strip().toLowerCase(java.util.Locale.ROOT);
        if (normalized != null) {
            sql.append(" AND (LOWER(title) LIKE :query OR LOWER(external_id) LIKE :query")
                    .append(" OR LOWER(uri) LIKE :query)");
        }
        if (status != null) {
            sql.append(" AND status = :status");
        }
        sql.append(" ORDER BY updated_at DESC, id DESC FETCH FIRST ")
                .append(Math.max(1, Math.min(500, limit)))
                .append(" ROWS ONLY");

        var statement = jdbc.sql(sql.toString());
        if (normalized != null) {
            statement = statement.param("query", "%" + normalized + "%");
        }
        if (status != null) {
            statement = statement.param("status", status.name());
        }
        return statement.query(DOCUMENT_MAPPER).list();
    }

    @Override
    public List<DocumentSummary> findSummaries(String sourceName, List<String> products,
            String lang, DocumentStatus status, int limit, int offset) {
        return findSummaries(sourceName, products, lang, status, null, null, limit, offset);
    }

    @Override
    public List<DocumentSummary> findSummaries(String sourceName, List<String> products,
            String lang, DocumentStatus status, String titleQuery, String sort, int limit,
            int offset) {
        StringBuilder sql = new StringBuilder("""
                SELECT d.id, d.title, d.uri, d.product, d.product_ver, d.lang, d.status,
                       s.name AS source_name, COUNT(c.id) AS chunk_count
                FROM document d
                JOIN source s ON s.id = d.source_id
                LEFT JOIN chunk c ON c.doc_id = d.id
                WHERE 1 = 1
                """);
        Map<String, Object> params = new LinkedHashMap<>();
        appendSummaryFilters(sql, params, sourceName, products, lang, status, titleQuery);
        sql.append(" GROUP BY d.id, d.title, d.uri, d.product, d.product_ver, d.lang, d.status, ")
                .append("s.name ORDER BY ").append(summaryOrder(sort)).append(" OFFSET ")
                .append(Math.max(0, Math.min(5000, offset)))
                .append(" ROWS FETCH NEXT ")
                .append(Math.max(1, Math.min(50, limit)))
                .append(" ROWS ONLY");

        var statement = jdbc.sql(sql.toString());
        for (Map.Entry<String, Object> param : params.entrySet()) {
            statement = statement.param(param.getKey(), param.getValue());
        }
        return statement.query((rs, rowNum) -> new DocumentSummary(
                rs.getLong("id"),
                rs.getString("title"),
                rs.getString("uri"),
                rs.getString("product"),
                rs.getString("product_ver"),
                rs.getString("lang"),
                DocumentStatus.valueOf(rs.getString("status")),
                rs.getLong("chunk_count"),
                rs.getString("source_name")))
                .list();
    }

    @Override
    public long countSummaries(String sourceName, List<String> products, String lang,
            DocumentStatus status) {
        return countSummaries(sourceName, products, lang, status, null);
    }

    @Override
    public long countSummaries(String sourceName, List<String> products, String lang,
            DocumentStatus status, String titleQuery) {
        StringBuilder sql = new StringBuilder("""
                SELECT COUNT(*) FROM document d
                JOIN source s ON s.id = d.source_id
                WHERE 1 = 1
                """);
        Map<String, Object> params = new LinkedHashMap<>();
        appendSummaryFilters(sql, params, sourceName, products, lang, status, titleQuery);

        var statement = jdbc.sql(sql.toString());
        for (Map.Entry<String, Object> param : params.entrySet()) {
            statement = statement.param(param.getKey(), param.getValue());
        }
        Long count = statement.query(Long.class).single();
        return count == null ? 0 : count;
    }

    /** Whitelisted ORDER BY fragments; never interpolate caller text. */
    private static String summaryOrder(String sort) {
        if (sort == null) {
            return "d.title ASC, d.id ASC";
        }
        return switch (sort.strip().toLowerCase(java.util.Locale.ROOT)) {
            case "title_desc" -> "d.title DESC, d.id DESC";
            case "chunks_desc" -> "chunk_count DESC, d.title ASC, d.id ASC";
            default -> "d.title ASC, d.id ASC";
        };
    }

    /**
     * Shared WHERE fragments for {@link #findSummaries} and
     * {@link #countSummaries}. Product values are bound one by one so the SQL
     * stays portable between Derby and H2.
     */
    private static void appendSummaryFilters(StringBuilder sql, Map<String, Object> params,
            String sourceName, List<String> products, String lang, DocumentStatus status,
            String titleQuery) {
        if (sourceName != null && !sourceName.isBlank()) {
            sql.append(" AND LOWER(s.name) = LOWER(:sourceName)");
            params.put("sourceName", sourceName.strip());
        }
        if (products != null) {
            List<String> values = products.stream()
                    .filter(product -> product != null && !product.isBlank())
                    .map(String::strip)
                    .distinct()
                    .toList();
            if (!values.isEmpty()) {
                List<String> placeholders = new ArrayList<>();
                for (int i = 0; i < values.size(); i++) {
                    placeholders.add(":product" + i);
                    params.put("product" + i, values.get(i));
                }
                sql.append(" AND d.product IN (").append(String.join(", ", placeholders)).append(")");
            }
        }
        if (lang != null && !lang.isBlank()) {
            sql.append(" AND LOWER(d.lang) = LOWER(:lang)");
            params.put("lang", lang.strip());
        }
        if (status != null) {
            sql.append(" AND d.status = :status");
            params.put("status", status.name());
        }
        if (titleQuery != null && !titleQuery.isBlank()) {
            sql.append(" AND (LOWER(d.title) LIKE :titleQuery")
                    .append(" OR LOWER(d.uri) LIKE :titleQuery)");
            params.put("titleQuery", "%" + titleQuery.strip().toLowerCase(java.util.Locale.ROOT) + "%");
        }
    }

    @Override
    public List<Long> findPendingIds() {
        return jdbc.sql("SELECT id FROM document WHERE status = 'PENDING' ORDER BY id")
                .query(Long.class)
                .list();
    }

    @Override
    public List<DocumentRecord> findChangedSince(long rev) {
        return jdbc.sql("""
                SELECT * FROM document
                WHERE rev > :rev AND status <> 'PENDING'
                ORDER BY rev ASC
                """)
                .param("rev", rev)
                .query(DOCUMENT_MAPPER)
                .list();
    }

    @Override
    public List<DocumentRecord> findActive() {
        return jdbc.sql("SELECT * FROM document WHERE status = 'ACTIVE' ORDER BY id")
                .query(DOCUMENT_MAPPER)
                .list();
    }

    @Override
    public List<DocumentRecord> findActiveBySource(long sourceId) {
        return jdbc.sql("SELECT * FROM document WHERE source_id = :sourceId AND status = 'ACTIVE' ORDER BY id")
                .param("sourceId", sourceId)
                .query(DOCUMENT_MAPPER)
                .list();
    }

    @Override
    public List<String> findExternalIdsBySource(long sourceId) {
        return jdbc.sql("""
                SELECT external_id FROM document
                WHERE source_id = :sourceId AND status <> 'DELETED'
                """)
                .param("sourceId", sourceId)
                .query(String.class)
                .list();
    }

    @Override
    public List<String> findDistinctProducts() {
        return findDistinctValues("product");
    }

    @Override
    public List<String> findDistinctLanguages() {
        return findDistinctValues("lang");
    }

    @Override
    public List<String> findDistinctLicenseTags() {
        return findDistinctValues("license_tag");
    }

    @Override
    public List<String> findVersionsByProduct(String product) {
        return jdbc.sql("""
                SELECT DISTINCT product_ver FROM document
                WHERE status = 'ACTIVE' AND LOWER(product) = :product
                  AND product_ver IS NOT NULL AND TRIM(product_ver) <> ''
                ORDER BY product_ver
                """)
                .param("product",
                        product == null ? "" : product.strip().toLowerCase(java.util.Locale.ROOT))
                .query(String.class)
                .list();
    }

    @Override
    public Map<Long, List<String>> findVersionsBySource() {
        Map<Long, List<String>> versions = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT DISTINCT source_id, product_ver FROM document
                WHERE status = 'ACTIVE' AND product_ver IS NOT NULL AND TRIM(product_ver) <> ''
                ORDER BY source_id, product_ver
                """)
                .query((rs, rowNum) -> Map.entry(
                        rs.getLong("source_id"), rs.getString("product_ver")))
                .list()
                .forEach(entry -> versions
                        .computeIfAbsent(entry.getKey(), key -> new ArrayList<>())
                        .add(entry.getValue()));
        return versions;
    }

    @Override
    public Map<Long, List<String>> findProductsBySource() {
        Map<Long, List<String>> products = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT DISTINCT source_id, product FROM document
                WHERE status = 'ACTIVE' AND product IS NOT NULL AND TRIM(product) <> ''
                ORDER BY source_id, product
                """)
                .query((rs, rowNum) -> Map.entry(
                        rs.getLong("source_id"), rs.getString("product")))
                .list()
                .forEach(entry -> products
                        .computeIfAbsent(entry.getKey(), key -> new ArrayList<>())
                        .add(entry.getValue()));
        return products;
    }

    @Override
    public List<DuplicateTitleGroup> findDuplicateTitleGroups() {
        // The correlated subqueries keep this a single statement that stays
        // portable between Derby and H2: chunk count plus the first chunk in
        // ordinal order. CHAR padding is stripped in Java because Derby returns
        // chunk_hash padded.
        List<DuplicateRow> rows = jdbc.sql("""
                SELECT d.id, d.title, s.name AS source_name, d.product_ver, d.uri, d.product,
                       d.content_hash,
                       LOWER(TRIM(d.title)) AS normalized_title,
                       (SELECT COUNT(*) FROM chunk c WHERE c.doc_id = d.id) AS chunk_count,
                       (SELECT c.chunk_hash FROM chunk c
                        WHERE c.doc_id = d.id
                        ORDER BY c.ordinal ASC FETCH FIRST 1 ROWS ONLY) AS first_chunk_hash
                FROM document d
                JOIN source s ON s.id = d.source_id
                WHERE d.status = 'ACTIVE'
                  AND LOWER(TRIM(d.title)) IN (
                      SELECT LOWER(TRIM(title)) FROM document
                      WHERE status = 'ACTIVE'
                      GROUP BY LOWER(TRIM(title))
                      HAVING COUNT(*) > 1)
                ORDER BY LOWER(TRIM(d.title)) ASC, d.id ASC
                """)
                .query((rs, rowNum) -> new DuplicateRow(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("source_name"),
                        rs.getString("product_ver"),
                        rs.getString("uri"),
                        rs.getLong("chunk_count"),
                        trimToNull(rs.getString("first_chunk_hash")),
                        rs.getString("product"),
                        rs.getString("content_hash"),
                        rs.getString("normalized_title")))
                .list();

        Map<String, List<DuplicateDocument>> grouped = new LinkedHashMap<>();
        for (DuplicateRow row : rows) {
            grouped.computeIfAbsent(row.normalizedTitle(), key -> new ArrayList<>())
                    .add(new DuplicateDocument(row.id(), row.title(), row.source(),
                            row.productVersion(), row.uri(), row.chunkCount(),
                            row.firstChunkHash(), row.product(), row.contentHash()));
        }
        return grouped.entrySet().stream()
                .map(entry -> new DuplicateTitleGroup(entry.getKey(), entry.getValue()))
                .toList();
    }

    @Override
    public void updatePageInfo(long docId, Integer pageCount,
            java.util.List<io.github.dkruempe.kb.domain.DocumentOutlineEntry> outline) {
        jdbc.sql("UPDATE document SET page_count = :pageCount WHERE id = :id")
                .param("pageCount", pageCount, Types.INTEGER)
                .param("id", docId)
                .update();
        jdbc.sql("DELETE FROM document_outline WHERE doc_id = :id")
                .param("id", docId)
                .update();
        if (outline == null) {
            return;
        }
        for (io.github.dkruempe.kb.domain.DocumentOutlineEntry entry : outline) {
            jdbc.sql("""
                    INSERT INTO document_outline (doc_id, ordinal, level, title, page)
                    VALUES (:docId, :ordinal, :level, :title, :page)
                    """)
                    .param("docId", docId)
                    .param("ordinal", entry.ordinal())
                    .param("level", entry.level())
                    .param("title", entry.title(), Types.VARCHAR)
                    .param("page", entry.page(), Types.INTEGER)
                    .update();
        }
    }

    @Override
    public PageInfo findPageInfo(long docId) {
        Integer pageCount = jdbc.sql("SELECT page_count FROM document WHERE id = :id")
                .param("id", docId)
                .query(Integer.class)
                .optional()
                .orElse(null);
        java.util.List<io.github.dkruempe.kb.domain.DocumentOutlineEntry> outline =
                jdbc.sql("""
                        SELECT ordinal, level, title, page FROM document_outline
                        WHERE doc_id = :id ORDER BY ordinal ASC
                        """)
                        .param("id", docId)
                        .query((rs, rowNum) -> new io.github.dkruempe.kb.domain
                                .DocumentOutlineEntry(
                                        rs.getInt("ordinal"),
                                        rs.getInt("level"),
                                        rs.getString("title"),
                                        (Integer) rs.getObject("page")))
                        .list();
        return new PageInfo(pageCount, outline);
    }

    @Override
    public java.util.Set<String> referencedRawPaths() {
        return jdbc.sql("""
                SELECT DISTINCT raw_path FROM document WHERE raw_path IS NOT NULL
                """)
                .query(String.class)
                .list().stream()
                .filter(path -> path != null && !path.isBlank())
                .map(path -> path.replace('\\', '/'))
                .collect(java.util.stream.Collectors.toCollection(java.util.LinkedHashSet::new));
    }

    @Override
    public List<io.github.dkruempe.kb.domain.DuplicateContentGroup>
            findDuplicateContentGroups() {
        List<DuplicateRow> rows = jdbc.sql("""
                SELECT d.id, d.title, s.name AS source_name, d.product_ver, d.uri, d.product,
                       d.content_hash,
                       (SELECT COUNT(*) FROM chunk c WHERE c.doc_id = d.id) AS chunk_count,
                       (SELECT c.chunk_hash FROM chunk c
                        WHERE c.doc_id = d.id
                        ORDER BY c.ordinal ASC FETCH FIRST 1 ROWS ONLY) AS first_chunk_hash
                FROM document d
                JOIN source s ON s.id = d.source_id
                WHERE d.status = 'ACTIVE'
                  AND d.content_hash IS NOT NULL
                  AND d.content_hash IN (
                      SELECT content_hash FROM document
                      WHERE status = 'ACTIVE' AND content_hash IS NOT NULL
                      GROUP BY content_hash
                      HAVING COUNT(*) > 1)
                ORDER BY d.content_hash ASC, d.id ASC
                """)
                .query((rs, rowNum) -> new DuplicateRow(
                        rs.getLong("id"),
                        rs.getString("title"),
                        rs.getString("source_name"),
                        rs.getString("product_ver"),
                        rs.getString("uri"),
                        rs.getLong("chunk_count"),
                        trimToNull(rs.getString("first_chunk_hash")),
                        rs.getString("product"),
                        rs.getString("content_hash"),
                        rs.getString("content_hash")))
                .list();
        Map<String, List<io.github.dkruempe.kb.domain.DuplicateDocument>> grouped =
                new LinkedHashMap<>();
        for (DuplicateRow row : rows) {
            grouped.computeIfAbsent(row.contentHash(), key -> new ArrayList<>())
                    .add(new io.github.dkruempe.kb.domain.DuplicateDocument(row.id(), row.title(),
                            row.source(), row.productVersion(), row.uri(), row.chunkCount(),
                            row.firstChunkHash(), row.product(), row.contentHash()));
        }
        return grouped.entrySet().stream()
                .map(entry -> new io.github.dkruempe.kb.domain.DuplicateContentGroup(
                        entry.getKey(), entry.getValue()))
                .toList();
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.strip();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private record DuplicateRow(long id, String title, String source, String productVersion,
            String uri, long chunkCount, String firstChunkHash, String product,
            String contentHash, String normalizedTitle) {
    }

    @Override
    public Map<Long, Long> countChunksBySource() {
        Map<Long, Long> counts = new LinkedHashMap<>();
        jdbc.sql("""
                SELECT d.source_id, COUNT(c.id) AS chunk_count
                FROM chunk c JOIN document d ON d.id = c.doc_id
                GROUP BY d.source_id
                """)
                .query((rs, rowNum) -> Map.entry(
                        rs.getLong("source_id"), rs.getLong("chunk_count")))
                .list()
                .forEach(entry -> counts.put(entry.getKey(), entry.getValue()));
        return counts;
    }

    /**
     * Shared DISTINCT query for the filter dropdowns. {@code column} is a fixed
     * identifier supplied by the callers above, never user input; JdbcClient
     * cannot bind identifiers.
     */
    private List<String> findDistinctValues(String column) {
        return jdbc.sql("""
                SELECT DISTINCT %s AS filter_value FROM document
                WHERE status = 'ACTIVE' AND %s IS NOT NULL AND TRIM(%s) <> ''
                ORDER BY filter_value
                """.formatted(column, column, column))
                .query(String.class)
                .list();
    }

    @Override
    public long count() {
        Long count = jdbc.sql("SELECT COUNT(*) FROM document").query(Long.class).single();
        return count == null ? 0 : count;
    }

    @Override
    public long countByStatus(DocumentStatus status) {
        Long count = jdbc.sql("SELECT COUNT(*) FROM document WHERE status = :status")
                .param("status", status.name())
                .query(Long.class)
                .single();
        return count == null ? 0 : count;
    }

    @Override
    public long maxRev() {
        Long value = jdbc.sql("SELECT COALESCE(MAX(rev), 0) FROM document").query(Long.class).single();
        return value == null ? 0 : value;
    }

    @Override
    public String corpusFingerprint() {
        List<String> rows = jdbc.sql("SELECT id, content_hash FROM document ORDER BY id")
                .query((rs, rowNum) -> rs.getLong("id") + ":"
                        + (rs.getString("content_hash") == null ? "" : rs.getString("content_hash")))
                .list();
        try {
            java.security.MessageDigest digest =
                    java.security.MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(String.join("\n", rows).getBytes(
                    java.nio.charset.StandardCharsets.UTF_8));
            return rows.size() + ":" + maxRev() + ":"
                    + java.util.HexFormat.of().formatHex(hash);
        } catch (java.security.NoSuchAlgorithmException e) {
            return null;
        }
    }
}
