package io.github.dkruempe.kb.admin;

/** All operations the web admin may start. */
public enum AdminJobType {
    INGEST,
    REBUILD_INDEX,
    BACKUP,
    EVAL,
    RETRY_FAILED,
    PREFLIGHT,
    PREVIEW,
    SOURCE_TEST,
    /** Enable/disable one document and reconcile the Lucene index. */
    DOCUMENT_STATUS,
    /** Run a bounded per-product ranking optimization. */
    OPTIMIZE
}
