package org.example.kb.store;

import java.util.List;

import org.example.kb.domain.SectionRecord;

public interface SectionRepository {

    long insert(SectionRecord section);

    void deleteByDocId(long docId);

    List<SectionRecord> findByDocId(long docId);

    long count();
}
