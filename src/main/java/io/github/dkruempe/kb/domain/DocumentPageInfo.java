package io.github.dkruempe.kb.domain;

import java.util.List;

/**
 * Persisted page structure of a paginated document: the page count and the
 * resolved PDF bookmarks. Both are captured at ingest so a reader does not have
 * to parse a 1,000-page PDF just to show navigation, and so the structure
 * survives even when the raw blob is missing after a partial restore.
 *
 * @param pageCount physical page count, null when the parser could not read it
 * @param outline   bookmarks in document order; empty when the PDF has none
 */
public record DocumentPageInfo(Integer pageCount, List<DocumentOutlineEntry> outline) {

    public DocumentPageInfo {
        outline = outline == null ? List.of() : List.copyOf(outline);
    }

    public boolean empty() {
        return (pageCount == null || pageCount <= 0) && outline.isEmpty();
    }
}
