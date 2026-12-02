package io.github.dkruempe.kb.domain;

import java.time.Instant;

public record SourceRecord(
        long id,
        SourceKind kind,
        String name,
        String baseUri,
        String licenseTag,
        String configJson,
        boolean enabled,
        Instant lastSyncAt) {
}
