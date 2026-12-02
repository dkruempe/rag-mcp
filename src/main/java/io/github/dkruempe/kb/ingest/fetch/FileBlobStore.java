package io.github.dkruempe.kb.ingest.fetch;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Optional;

import io.github.dkruempe.kb.config.KbProperties;
import org.springframework.stereotype.Component;

@Component
public class FileBlobStore implements BlobStore {

    private final Path root;
    private final Path realRoot;

    public FileBlobStore(KbProperties properties) throws IOException {
        this.root = Path.of(properties.getHome()).toAbsolutePath().normalize().resolve("raw");
        Files.createDirectories(root);
        this.realRoot = root.toRealPath();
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

    @Override
    public Optional<BlobResource> find(String relativePath) {
        if (relativePath == null || relativePath.isBlank()) {
            return Optional.empty();
        }
        String candidate = relativePath.strip();
        Path relative;
        try {
            relative = Path.of(candidate);
        } catch (InvalidPathException e) {
            return Optional.empty();
        }
        if (relative.isAbsolute()) {
            return Optional.empty();
        }
        for (Path segment : relative) {
            if ("..".equals(segment.toString())) {
                return Optional.empty();
            }
        }
        Path resolved = root.resolve(relative).normalize();
        if (!resolved.startsWith(root)) {
            return Optional.empty();
        }
        try {
            Path real = resolved.toRealPath();
            if (!real.startsWith(realRoot) || !Files.isRegularFile(real)) {
                return Optional.empty();
            }
            return Optional.of(new BlobResource(real, Files.size(real)));
        } catch (IOException e) {
            // Missing, unreadable or escaping targets are all indistinguishable
            // to the caller; never leak the resolved filesystem path here.
            return Optional.empty();
        }
    }
}
