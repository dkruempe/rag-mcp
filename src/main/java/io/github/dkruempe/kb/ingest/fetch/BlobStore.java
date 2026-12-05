package io.github.dkruempe.kb.ingest.fetch;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Optional;

@FunctionalInterface
public interface BlobStore {

    /**
     * Stores raw bytes content-addressed and returns the path relative to the
     * {@code raw} directory under the kb home.
     */
    String store(byte[] content, String sha256) throws IOException;

    /**
     * Resolves a stored blob without reading it into memory. Implementations
     * must reject paths outside their root and return empty for missing or
     * invalid entries.
     */
    default Optional<BlobResource> find(String relativePath) {
        return Optional.empty();
    }

    /** A regular blob file and its size in bytes. */
    record BlobResource(Path path, long size) {
    }
}
