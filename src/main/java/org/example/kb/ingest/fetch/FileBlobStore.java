package org.example.kb.ingest.fetch;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

import org.example.kb.config.KbProperties;
import org.springframework.stereotype.Component;

@Component
public class FileBlobStore implements BlobStore {

    private final Path root;

    public FileBlobStore(KbProperties properties) throws IOException {
        this.root = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("raw");
        Files.createDirectories(root);
    }

    @Override
    public String store(byte[] content, String sha256) throws IOException {
        if (sha256 == null || sha256.length() < 4) {
            throw new IllegalArgumentException("sha256 must be a hex digest");
        }
        Path directory = root.resolve(sha256.substring(0, 2));
        Files.createDirectories(directory);
        Path target = directory.resolve(sha256);
        if (Files.exists(target)) {
            return root.relativize(target).toString().replace('\\', '/');
        }
        Path temporary = Files.createTempFile(directory, "blob-", ".tmp");
        try {
            Files.write(temporary, content);
            Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
        return root.relativize(target).toString().replace('\\', '/');
    }
}
