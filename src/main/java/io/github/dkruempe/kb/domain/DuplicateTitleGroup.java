package io.github.dkruempe.kb.domain;

import java.util.List;

/**
 * ACTIVE documents that share a normalised title ({@code LOWER(TRIM(title))}).
 * Only groups with more than one document are produced. Ordered by document id
 * inside the group and by normalised title across groups.
 */
public record DuplicateTitleGroup(String normalizedTitle, List<DuplicateDocument> documents) {

    public DuplicateTitleGroup {
        documents = List.copyOf(documents);
    }
}
