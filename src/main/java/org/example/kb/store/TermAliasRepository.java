package org.example.kb.store;

import java.util.List;

import org.example.kb.domain.TermAlias;

public interface TermAliasRepository {

    List<TermAlias> findAll();
}
