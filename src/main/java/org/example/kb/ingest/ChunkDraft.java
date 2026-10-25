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
        int lineEnd,
        Integer pageFrom,
        Integer pageTo) {

    /** Compatibility constructor for callers without page information. */
    public ChunkDraft(int ordinal, int sectionOrdinal, String text, int tokenCount, ChunkKind kind,
            String headingPath, int lineStart, int lineEnd) {
        this(ordinal, sectionOrdinal, text, tokenCount, kind, headingPath, lineStart, lineEnd,
                null, null);
    }
}
