package io.github.dkruempe.kb.domain.norm;

/**
 * One styled run of a text block.
 *
 * <p>Spans are presentation metadata only: {@link NormBlock#text()} and
 * {@code ChunkDraft.text()} remain the single source of truth for chunking,
 * hashing, embeddings and retrieval. A span list is only used when the
 * concatenation of its {@link #text()} values equals the block text exactly;
 * callers fall back to plain (unstyled) rendering otherwise.</p>
 *
 * @param text       run text, never {@code null}
 * @param bold       the run was set in a bold font
 * @param italic     the run was set in an italic font
 * @param monospaced the run was set in a monospaced font
 */
public record InlineSpan(String text, boolean bold, boolean italic, boolean monospaced) {

    public InlineSpan {
        text = text == null ? "" : text;
    }

    public static InlineSpan plain(String text) {
        return new InlineSpan(text, false, false, false);
    }

    /** @return {@code true} when at least one inline style is set */
    public boolean styled() {
        return bold || italic || monospaced;
    }
}
