package io.github.dkruempe.kb.store;

import io.github.dkruempe.kb.domain.IndexState;

public interface IndexStateRepository {

    IndexState load();

    void save(IndexState state);
}
