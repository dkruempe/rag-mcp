package org.example.kb.store;

import org.example.kb.domain.IndexState;

public interface IndexStateRepository {

    IndexState load();

    void save(IndexState state);
}
