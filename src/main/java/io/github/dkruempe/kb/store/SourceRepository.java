package io.github.dkruempe.kb.store;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.domain.SourceSummary;

public interface SourceRepository {

    List<SourceRecord> findAll();

    List<SourceRecord> findEnabled();

    List<SourceSummary> findAllSummaries();

    Optional<SourceRecord> findById(long id);

    Optional<SourceRecord> findByName(String name);

    List<SourceRecord> findAllByName(String name);

    Optional<SourceRecord> findByKindAndName(SourceKind kind, String name);

    long upsert(SourceRecord source);

    void touchSync(long id, Instant at);

    long count();
}
