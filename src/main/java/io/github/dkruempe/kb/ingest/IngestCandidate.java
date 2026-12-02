package org.example.kb.ingest;

public record IngestCandidate(
        String externalId,
        String uri,
        String title,
        String product,
        String productVersion,
        String lang,
        String mime) {
}
