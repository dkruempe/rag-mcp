package io.github.dkruempe.kb.ingest.parse;

import java.util.List;
import java.util.Objects;

import io.github.dkruempe.kb.domain.norm.InlineSpan;

/**
 * A layout block reconstructed from one or more {@link PdfLine}s.
 *
 * <p>{@code text} is the block payload: prose is joined with single spaces,
 * code keeps its line breaks, tables are canonical Markdown rows, list items
 * are prefixed with {@code "- "}. {@code pageFrom}/{@code pageTo} are 1-based and describe the
 * page range the source lines came from. Most blocks stay on one page; a
 * {@link PdfBlockKind#TABLE} may span pages after {@code PdfTableMerger} joined
 * fragments that were split by a page break.</p>
 *
 * <p>{@code spans} is optional presentation metadata; when it is present, the
 * concatenation of the span texts equals {@code text}. It never influences
 * block classification or chunking.</p>
 *
 * @param kind     reconstructed block kind
 * @param text     block text, never {@code null}
 * @param pageFrom first page containing source lines
 * @param pageTo   last page containing source lines
 * @param spans    styled runs whose concatenation equals {@code text}
 */
public record PdfBlock(PdfBlockKind kind, String text, int pageFrom, int pageTo,
        List<InlineSpan> spans) {

    public PdfBlock {
        kind = Objects.requireNonNull(kind, "kind");
        text = text == null ? "" : text;
        spans = spans == null ? List.of() : List.copyOf(spans);
    }

    /** Compatibility constructor for callers without styled runs. */
    public PdfBlock(PdfBlockKind kind, String text, int pageFrom, int pageTo) {
        this(kind, text, pageFrom, pageTo, List.of());
    }
}
