package io.github.dkruempe.kb.ingest.diagram;

import java.awt.geom.Rectangle2D;
import java.util.List;
import java.util.Objects;

/**
 * One cluster of vector paths and text lines that looks like a diagram.
 *
 * <p>{@code bbox} is in PDF user space: points with the origin in the lower
 * left corner of the page, exactly like the coordinates delivered by
 * {@code PDFGraphicsStreamEngine}. {@code page} is 1-based and
 * {@code ordinal} is the 0-based top-to-bottom position of the diagram on that
 * page.</p>
 *
 * @param page      1-based physical page number
 * @param bbox      union of the contributing paths and text lines
 * @param ordinal   0-based diagram ordinal on the page
 * @param textLines text lines inside the cluster, top to bottom
 * @param pathCount number of painted vector paths in the cluster
 */
public record VectorDiagram(
        int page,
        Rectangle2D bbox,
        int ordinal,
        List<String> textLines,
        int pathCount) {

    public VectorDiagram {
        Objects.requireNonNull(bbox, "bbox");
        textLines = textLines == null ? List.of() : List.copyOf(textLines);
        if (page < 1) {
            throw new IllegalArgumentException("page must be 1-based");
        }
        if (ordinal < 0) {
            throw new IllegalArgumentException("ordinal must not be negative");
        }
        if (pathCount < 0) {
            throw new IllegalArgumentException("pathCount must not be negative");
        }
    }

    /** Convenience constructor without the text payload. */
    public VectorDiagram(int page, Rectangle2D bbox, int ordinal, int pathCount) {
        this(page, bbox, ordinal, List.of(), pathCount);
    }

    /** 0-based page index for {@code PDFRenderer}. */
    public int pageIndex() {
        return page - 1;
    }
}
