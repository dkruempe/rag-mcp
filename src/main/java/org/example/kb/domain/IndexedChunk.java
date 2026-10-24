package org.example.kb.domain;

public record IndexedChunk(
        long chunkId,
        long docId,
        String uri,
        String title,
        String headingPath,
        String body,
        String product,
        String productVersion,
        String sourceKind,
        String licenseTag,
        String lang,
        int ordinal,
        int lineStart,
        int lineEnd) {
}
