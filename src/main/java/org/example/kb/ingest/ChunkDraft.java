package org.example.kb.ingest;

import org.example.kb.domain.ChunkKind;

public record ChunkDraft(
        int ordinal,
        int sectionOrdinal,
        String text,
        int tokenCount,
        ChunkKind kind,
        String headingPath,
        int lineStart,
        int lineEnd) {
}
