package io.github.dkruempe.kb.store.jdbc;

import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcDocumentAssetRepository implements DocumentAssetRepository {

    private static final RowMapper<DocumentAsset> MAPPER = (rs, rowNum) -> new DocumentAsset(
            rs.getLong("doc_id"),
            rs.getString("logical_path"),
            rs.getString("blob_path"),
            rs.getString("mime"),
            rs.getLong("size"),
            rs.getString("description"));

    private final JdbcClient jdbc;

    public JdbcDocumentAssetRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public void replaceForDoc(long docId, List<DocumentAsset> assets) {
        jdbc.sql("DELETE FROM document_asset WHERE doc_id = :docId")
                .param("docId", docId)
                .update();
        if (assets == null) {
            return;
        }
        for (DocumentAsset asset : assets) {
            jdbc.sql("""
                    INSERT INTO document_asset
                        (doc_id, logical_path, blob_path, mime, size, description)
                    VALUES (:docId, :logicalPath, :blobPath, :mime, :size, :description)
                    """)
                    .param("docId", docId)
                    .param("logicalPath", asset.logicalPath())
                    .param("blobPath", asset.blobPath())
                    .param("mime", asset.mime())
                    .param("size", asset.size())
                    .param("description", asset.description())
                    .update();
        }
    }

    @Override
    public void deleteByDocId(long docId) {
        jdbc.sql("DELETE FROM document_asset WHERE doc_id = :docId")
                .param("docId", docId)
                .update();
    }

    @Override
    public Optional<DocumentAsset> find(long docId, String logicalPath) {
        return jdbc.sql("""
                SELECT doc_id, logical_path, blob_path, mime, size, description
                FROM document_asset
                WHERE doc_id = :docId AND logical_path = :logicalPath
                """)
                .param("docId", docId)
                .param("logicalPath", logicalPath)
                .query(MAPPER)
                .optional();
    }

    @Override
    public List<DocumentAsset> findByDocId(long docId) {
        return jdbc.sql("""
                SELECT doc_id, logical_path, blob_path, mime, size, description
                FROM document_asset
                WHERE doc_id = :docId
                ORDER BY logical_path
                """)
                .param("docId", docId)
                .query(MAPPER)
                .list();
    }
}
