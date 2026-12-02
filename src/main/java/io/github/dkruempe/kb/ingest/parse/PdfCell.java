package io.github.dkruempe.kb.ingest.parse;

/**
 * One cell of a reconstructed PDF line, derived from a wide glyph gap.
 *
 * <p>{@code startX}/{@code endX} are the exact direction-adjusted glyph
 * edges, not an estimate from the character offset. They let table detection
 * align columns across rows even when proportional fonts make the text length
 * a poor proxy for the horizontal position.</p>
 *
 * @param text   normalized cell text, never {@code null}
 * @param startX left edge of the first glyph in points
 * @param endX   right edge of the last glyph in points
 */
public record PdfCell(String text, float startX, float endX) {

    public PdfCell {
        text = text == null ? "" : text;
    }
}
