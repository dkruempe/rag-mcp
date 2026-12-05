package io.github.dkruempe.kb.store;

import java.util.List;

import io.github.dkruempe.kb.domain.TermAlias;

@FunctionalInterface
public interface TermAliasRepository {

    List<TermAlias> findAll();
}
