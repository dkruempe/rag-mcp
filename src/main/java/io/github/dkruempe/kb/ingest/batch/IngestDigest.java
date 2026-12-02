package io.github.dkruempe.kb.ingest.batch;

/**
 * One-line summary of an ingest run. The counters are filled from the step
 * execution contexts (what discovery and the writer actually saw) and from the
 * final document status counts in Derby.
 *
 * <p>{@code failed} is the ingest step's skip count for this run,
 * {@code skipped} is the number of unresolved {@code skipped_item} rows, and
 * {@code failed_docs} is the number of documents currently in status FAILED.
 */
public record IngestDigest(
        int candidates,
        int deleted,
        int changed,
        int unchanged,
        long failed,
        long skipped,
        long active,
        long failedDocuments,
        long pending,
        long deletedDocuments) {

    /** Discover step execution context: candidates seen upstream. */
    static final String CANDIDATES_KEY = "discover.candidates";
    /** Discover step execution context: documents marked DELETED this run. */
    static final String DELETED_KEY = "discover.deleted";
    /** Ingest step execution context: ChangedDocument outcomes written. */
    static final String CHANGED_KEY = "ingest.changed";
    /** Ingest step execution context: UnchangedDocument outcomes written. */
    static final String UNCHANGED_KEY = "ingest.unchanged";

    public String line() {
        return "ingest-digest: candidates=" + candidates
                + " deleted=" + deleted
                + " changed=" + changed
                + " unchanged=" + unchanged
                + " failed=" + failed
                + " skipped=" + skipped
                + " active=" + active
                + " failed_docs=" + failedDocuments
                + " pending=" + pending
                + " deleted_docs=" + deletedDocuments;
    }
}
