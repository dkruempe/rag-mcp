package org.example.kb.index;

import java.util.List;

import org.example.kb.domain.SearchHit;

public record SearchOutcome(List<SearchHit> hits, long totalMatches, String mode) {

    public SearchOutcome {
        hits = List.copyOf(hits);
        mode = mode == null ? "keyword" : mode;
    }
}
