package org.example.kb.ingest.fetch;

import java.io.IOException;

public interface BlobStore {

    /**
     * Stores raw bytes content-addressed and returns the path relative to the kb home.
     */
    String store(byte[] content, String sha256) throws IOException;
}
