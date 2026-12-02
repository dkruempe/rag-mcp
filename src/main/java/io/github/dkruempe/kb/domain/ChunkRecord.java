package io.github.dkruempe.kb.domain;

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
        int lineEnd,
        Integer pageFrom,
        Integer pageTo,
        Integer sourceLineStart,
        Integer sourceLineEnd,
        String presentation) {

    /** Compatibility constructor for callers without page information. */
    public ChunkRecord(long id, long docId, Long sectionId, int ordinal, String text,
            int tokenCount, String chunkHash, ChunkKind kind, int lineStart, int lineEnd) {
        this(id, docId, sectionId, ordinal, text, tokenCount, chunkHash, kind, lineStart, lineEnd,
                null, null, null, null, null);
    }

    /** Compatibility constructor for callers without source-line/presentation data. */
    public ChunkRecord(long id, long docId, Long sectionId, int ordinal, String text,
            int tokenCount, String chunkHash, ChunkKind kind, int lineStart, int lineEnd,
            Integer pageFrom, Integer pageTo) {
        this(id, docId, sectionId, ordinal, text, tokenCount, chunkHash, kind, lineStart, lineEnd,
                pageFrom, pageTo, null, null, null);
    }
}
