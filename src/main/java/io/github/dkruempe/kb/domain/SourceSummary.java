package io.github.dkruempe.kb.domain;

import java.time.Instant;
import java.util.List;

public record SourceSummary(
        long id,
        SourceKind kind,
        String name,
        String baseUri,
        String licenseTag,
        boolean enabled,
        Instant lastSyncAt,
        long documentCount,
        List<String> versions) {

    public SourceSummary {
        if (versions == null) {
            versions = List.of();
        }
    }

    /** Summary without version information, e.g. for callers that only need counts. */
    public SourceSummary(long id, SourceKind kind, String name, String baseUri, String licenseTag,
            boolean enabled, Instant lastSyncAt, long documentCount) {
        this(id, kind, name, baseUri, licenseTag, enabled, lastSyncAt, documentCount, List.of());
    }

    /** Same source with the distinct product versions of its active documents. */
    public SourceSummary withVersions(List<String> productVersions) {
        return new SourceSummary(id, kind, name, baseUri, licenseTag, enabled, lastSyncAt,
                documentCount, productVersions);
    }
}
