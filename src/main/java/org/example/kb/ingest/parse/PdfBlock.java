package org.example.kb.ingest.parse;

import java.util.Objects;

/**
 * A layout block reconstructed from one or more {@link PdfLine}s.
 *
 * <p>{@code text} is the block payload: prose is joined with single spaces,
 * code and tables keep their line breaks, list items are prefixed with
 * {@code "- "}. {@code pageFrom}/{@code pageTo} are 1-based and describe the
 * page range the source lines came from. Most blocks stay on one page; a
 * {@link PdfBlockKind#TABLE} may span pages after {@code PdfTableMerger} joined
 * fragments that were split by a page break.</p>
 *
 * @param kind     reconstructed block kind
 * @param text     block text, never {@code null}
 * @param pageFrom first page containing source lines
 * @param pageTo   last page containing source lines
 */
public record PdfBlock(PdfBlockKind kind, String text, int pageFrom, int pageTo) {

    public PdfBlock {
        kind = Objects.requireNonNull(kind, "kind");
        text = text == null ? "" : text;
    }
}
