package io.github.dkruempe.kb.ingest;

import java.util.List;

import io.github.dkruempe.kb.domain.ChunkKind;
import io.github.dkruempe.kb.domain.norm.InlineSpan;

/**
 * One retrieval unit produced by the chunker.
 *
 * <p>{@code text} is the authoritative chunk payload: hashing, embeddings and
 * the Lucene index only read it. {@code spans} is optional presentation
 * metadata and its concatenated text must equal {@code text}; the renderer
 * falls back to plain text when it does not.</p>
 */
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
        String presentation,
        List<InlineSpan> spans) {

    public ChunkDraft {
        spans = spans == null ? List.of() : List.copyOf(spans);
    }

    /** Compatibility constructor for callers without styled runs. */
    public ChunkDraft(int ordinal, int sectionOrdinal, String text, int tokenCount, ChunkKind kind,
            String headingPath, int lineStart, int lineEnd, Integer pageFrom, Integer pageTo,
            Integer sourceLineStart, Integer sourceLineEnd, String presentation) {
        this(ordinal, sectionOrdinal, text, tokenCount, kind, headingPath, lineStart, lineEnd,
                pageFrom, pageTo, sourceLineStart, sourceLineEnd, presentation, List.of());
    }

    /** Compatibility constructor for callers without page information. */
    public ChunkDraft(int ordinal, int sectionOrdinal, String text, int tokenCount, ChunkKind kind,
            String headingPath, int lineStart, int lineEnd) {
        this(ordinal, sectionOrdinal, text, tokenCount, kind, headingPath, lineStart, lineEnd,
                null, null, null, null, null, List.of());
    }

    /** Compatibility constructor for callers without source-line/presentation data. */
    public ChunkDraft(int ordinal, int sectionOrdinal, String text, int tokenCount, ChunkKind kind,
            String headingPath, int lineStart, int lineEnd, Integer pageFrom, Integer pageTo) {
        this(ordinal, sectionOrdinal, text, tokenCount, kind, headingPath, lineStart, lineEnd,
                pageFrom, pageTo, null, null, null, List.of());
    }

    public ChunkDraft withPresentation(Integer sourceFrom, Integer sourceTo, String html) {
        return new ChunkDraft(ordinal, sectionOrdinal, text, tokenCount, kind, headingPath,
                lineStart, lineEnd, pageFrom, pageTo, sourceFrom, sourceTo, html, spans);
    }
}
