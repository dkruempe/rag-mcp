package org.example.kb.ingest.parse;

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
 * collapsed to a single space.</p>
 *
 * @param text       normalized line text, never {@code null}
 * @param x          left edge of the first glyph
 * @param y          baseline distance from the top of the page
 * @param width      rendered width of the line
 * @param fontSize   font size in points
 * @param bold       font name looks bold
 * @param monospaced font name looks monospaced
 * @param page       1-based page number
 */
public record PdfLine(
        String text,
        float x,
        float y,
        float width,
        float fontSize,
        boolean bold,
        boolean monospaced,
        int page) {

    public PdfLine {
        text = text == null ? "" : text;
    }
}
