package io.github.dkruempe.kb.store;

import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.DocumentAsset;

public interface DocumentAssetRepository {

    /** Replaces all assets of one document in the caller's transaction. */
    void replaceForDoc(long docId, List<DocumentAsset> assets);

    void deleteByDocId(long docId);

    Optional<DocumentAsset> find(long docId, String logicalPath);

    List<DocumentAsset> findByDocId(long docId);
}
