package org.example.kb.domain;

public record SearchHit(
        long chunkId,
        long docId,
        String title,
        String uri,
        String product,
        String productVersion,
        String sourceKind,
        String licenseTag,
        String lang,
        String headingPath,
        double score,
        String snippet,
        int lineStart,
        int lineEnd) {

    /** Stable, verifiable citation token: [docId:Lx-Ly]. */
    public String citation() {
        return "[" + docId + ":L" + lineStart + "-L" + lineEnd + "]";
    }
}
