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
        Integer pageTo,
        Integer sourceLineStart,
        Integer sourceLineEnd,
        String presentation) {

    /** Compatibility constructor for callers without page information. */
    public ChunkDraft(int ordinal, int sectionOrdinal, String text, int tokenCount, ChunkKind kind,
            String headingPath, int lineStart, int lineEnd) {
        this(ordinal, sectionOrdinal, text, tokenCount, kind, headingPath, lineStart, lineEnd,
                null, null, null, null, null);
    }

    /** Compatibility constructor for callers without source-line/presentation data. */
    public ChunkDraft(int ordinal, int sectionOrdinal, String text, int tokenCount, ChunkKind kind,
            String headingPath, int lineStart, int lineEnd, Integer pageFrom, Integer pageTo) {
        this(ordinal, sectionOrdinal, text, tokenCount, kind, headingPath, lineStart, lineEnd,
                pageFrom, pageTo, null, null, null);
    }

    public ChunkDraft withPresentation(Integer sourceFrom, Integer sourceTo, String html) {
        return new ChunkDraft(ordinal, sectionOrdinal, text, tokenCount, kind, headingPath,
                lineStart, lineEnd, pageFrom, pageTo, sourceFrom, sourceTo, html);
    }
}
