package io.github.dkruempe.kb.ingest.parse;

import java.util.List;

import io.github.dkruempe.kb.domain.norm.InlineSpan;

/**
 * One visual line of a PDF page, reconstructed from
 * {@code org.apache.pdfbox.text.TextPosition}s.
 *
 * <p>Coordinates are PDFBox's direction-adjusted text coordinates:
 * {@code x} grows to the right and {@code y} grows downwards from the top of
 * the page. They are device-independent points (1/72 inch), not pixels.</p>
 *
 * <p>{@code text} keeps meaningful leading indentation and keeps wide gaps as
 * runs of spaces so that table columns remain visible; ordinary word gaps are
 * collapsed to a single space. It stays the authoritative representation for
 * classification, chunking and retrieval.</p>
 *
 * <p>{@code spans} is an optional per-run style view of exactly the same text.
 * It is only used to render inline formatting and is empty for lines built
 * without glyph style information.</p>
 *
 * @param text       normalized line text, never {@code null}
 * @param x          left edge of the first glyph
 * @param y          baseline distance from the top of the page
 * @param width      rendered width of the line
 * @param fontSize   font size in points
 * @param bold       font name looks bold
 * @param italic     font name looks italic
 * @param monospaced font name looks monospaced
 * @param page       1-based page number
 * @param spans      styled runs whose concatenation equals {@code text}
 * @param cells      exact wide-gap cells in left-to-right order; empty when the
 *                   line was built without glyph geometry
 */
public record PdfLine(
        String text,
        float x,
        float y,
        float width,
        float fontSize,
        boolean bold,
        boolean italic,
        boolean monospaced,
        int page,
        List<InlineSpan> spans,
        List<PdfCell> cells) {

    public PdfLine {
        text = text == null ? "" : text;
        spans = spans == null ? List.of() : List.copyOf(spans);
        cells = cells == null ? List.of() : List.copyOf(cells);
    }

    /**
     * Compatibility constructor for callers without italic detection or
     * styled runs.
     */
    public PdfLine(String text, float x, float y, float width, float fontSize,
            boolean bold, boolean monospaced, int page) {
        this(text, x, y, width, fontSize, bold, false, monospaced, page,
                List.of(), List.of());
    }

    /** Compatibility constructor for callers without exact cell geometry. */
    public PdfLine(String text, float x, float y, float width, float fontSize,
            boolean bold, boolean italic, boolean monospaced, int page,
            List<InlineSpan> spans) {
        this(text, x, y, width, fontSize, bold, italic, monospaced, page, spans, List.of());
    }
}
