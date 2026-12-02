package io.github.dkruempe.kb.index;

final class LuceneFields {

    static final String ID = "id";
    static final String DOC_ID = "doc_id_s";
    static final String DOC_ID_POINT = "doc_id";
    static final String URI = "uri";
    static final String TITLE = "title";
    static final String HEADING_PATH = "heading_path";
    static final String BODY = "body";
    static final String BODY_STEMMED = "body_stemmed";
    static final String PRODUCT = "product";
    static final String PRODUCT_VERSION = "product_ver";
    static final String SOURCE_KIND = "source_kind";
    static final String LICENSE_TAG = "license_tag";
    static final String LANG = "lang";
    static final String IDENTIFIERS = "identifiers";
    static final String VECTOR = "vec";
    static final String HEADING_VECTOR = "heading_vec";
    static final String ORDINAL = "ord";
    /** Lower-case {@code ChunkKind} name; stored so every hit can describe itself. */
    static final String CHUNK_KIND = "chunk_kind";
    /** 0-based ordinal of the owning section; absent when the chunk has no section. */
    static final String SECTION_ORDINAL = "section_ordinal";
    static final String LINE_START = "line_start";
    static final String LINE_END = "line_end";
    static final String PAGE_FROM = "page_from";
    static final String PAGE_TO = "page_to";
    /** 1-based line range in the original text source, when known. */
    static final String SOURCE_LINE_START = "source_line_start";
    static final String SOURCE_LINE_END = "source_line_end";

    private LuceneFields() {
    }
}
