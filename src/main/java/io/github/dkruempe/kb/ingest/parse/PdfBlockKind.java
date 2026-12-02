package io.github.dkruempe.kb.ingest.parse;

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
    /**
     * One bold catalogue entry title, for example {@code -917 BIND PACKAGE
     * FAILED}. The title stays a single block so the chunker can keep it with
     * the entry body instead of turning it into a table fragment or letting it
     * drift to the end of an unrelated prose chunk.
     */
    CATALOG_ENTRY,
    PROSE,
    CODE,
    /** A COBOL-style syntax diagram: small-font tokens on several visual rows. */
    SYNTAX,
    TABLE,
    LIST,
    CAPTION
}
