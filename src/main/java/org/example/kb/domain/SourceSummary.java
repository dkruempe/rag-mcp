package org.example.kb.domain;

import java.time.Instant;

public record SourceSummary(
        long id,
        SourceKind kind,
        String name,
        String baseUri,
        String licenseTag,
        boolean enabled,
        Instant lastSyncAt,
        long documentCount) {
}
