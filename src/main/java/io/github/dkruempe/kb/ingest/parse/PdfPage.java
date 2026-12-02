package io.github.dkruempe.kb.ingest.parse;

import java.util.List;

/**
 * Extracted lines of one PDF page in reading order (top to bottom, left to
 * right).
 *
 * @param page  1-based page number
 * @param lines visual lines, may be empty for a scanned or blank page
 */
public record PdfPage(int page, List<PdfLine> lines) {

    public PdfPage {
        lines = lines == null ? List.of() : List.copyOf(lines);
    }
}
