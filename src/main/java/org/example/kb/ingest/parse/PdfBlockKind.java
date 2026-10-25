package org.example.kb.ingest.parse;

/**
 * Layout block kinds produced by {@link PdfLayoutExtractor}.
 *
 * <p>The kinds are deliberately coarse: the extractor reconstructs structure
 * from fonts and coordinates only, so a later step (outline hierarchy, chunker)
 * still owns headings levels and chunk boundaries. {@link #CAPTION} is used
 * only for a narrow set of figure/table captions; it is never required for a
 * page to be usable.</p>
 */
public enum PdfBlockKind {
    HEADING,
    PROSE,
    CODE,
    TABLE,
    LIST,
    CAPTION
}
