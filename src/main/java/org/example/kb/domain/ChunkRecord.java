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
        int lineEnd,
        Integer pageFrom,
        Integer pageTo) {

    /** Compatibility constructor for callers without page information. */
    public ChunkRecord(long id, long docId, Long sectionId, int ordinal, String text,
            int tokenCount, String chunkHash, ChunkKind kind, int lineStart, int lineEnd) {
        this(id, docId, sectionId, ordinal, text, tokenCount, chunkHash, kind, lineStart, lineEnd,
                null, null);
    }
}
