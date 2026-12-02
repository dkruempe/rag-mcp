package io.github.dkruempe.kb.ingest.connector;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import io.github.dkruempe.kb.ingest.IngestCandidate;

/**
 * Result of a discovery pass.
 *
 * <p>{@code complete} means the candidate list is the full upstream set, so
 * unseen documents can be deleted. Incremental connectors return only changed
 * pages; they still supply {@code allExternalIds} from a cheap metadata sweep
 * so deletions remain detectable without re-fetching every body.</p>
 */
public record Discovery(List<IngestCandidate> candidates, boolean complete,
        Set<String> allExternalIds) {

    public Discovery {
        candidates = List.copyOf(candidates);
        allExternalIds = allExternalIds == null ? null : Set.copyOf(allExternalIds);
    }

    public static Discovery complete(List<IngestCandidate> candidates) {
        return new Discovery(candidates, true, candidates.stream()
                .map(IngestCandidate::externalId)
                .collect(Collectors.toUnmodifiableSet()));
    }

    public static Discovery partial(List<IngestCandidate> candidates, Set<String> allExternalIds) {
        return new Discovery(candidates, false, allExternalIds);
    }
}
