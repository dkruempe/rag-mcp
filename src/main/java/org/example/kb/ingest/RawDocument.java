package org.example.kb.ingest;

public record RawDocument(byte[] content, String mime, String uri) {

    public RawDocument {
        if (content == null) {
            throw new IllegalArgumentException("content must not be null");
        }
    }
}
