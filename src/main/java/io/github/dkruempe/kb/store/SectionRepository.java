package io.github.dkruempe.kb.store;

import java.util.List;

import io.github.dkruempe.kb.domain.SectionRecord;

public interface SectionRepository {

    long insert(SectionRecord section);

    void deleteByDocId(long docId);

    List<SectionRecord> findByDocId(long docId);

    long count();
}
