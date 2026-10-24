package org.example.kb.domain;

public record ChunkRecord(
        long id,
        long docId,
        Long sectionId,
        int ordinal,
        String text,
        int tokenCount,
        String chunkHash,
        ChunkKind kind,
        int lineStart,
        int lineEnd) {
}
