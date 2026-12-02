package io.github.dkruempe.kb.ingest.fetch;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class FileBlobStoreTest {

    private static final String SHA = "0123456789abcdef";

    @TempDir
    Path home;

    private FileBlobStore blobs;
    private Path rawRoot;

    @BeforeEach
    void setUp() throws IOException {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        blobs = new FileBlobStore(properties);
        rawRoot = home.resolve("raw");
    }

    @Test
    void storeAndFindRoundTrip() throws IOException {
        byte[] content = "%PDF-1.7\nbody\n%%EOF".getBytes(StandardCharsets.US_ASCII);

        String rawPath = blobs.store(content, SHA);

        assertThat(rawPath).isEqualTo("01/" + SHA);
        BlobStore.BlobResource found = blobs.find(rawPath).orElseThrow();
        assertThat(found.path()).isEqualTo(rawRoot.resolve(rawPath));
        assertThat(found.size()).isEqualTo(content.length);
        assertThat(Files.readAllBytes(found.path())).isEqualTo(content);
    }

    @Test
    void missingBlobIsEmpty() {
        assertThat(blobs.find("ff/does-not-exist")).isEmpty();
    }

    @Test
    void blankPathIsEmpty() {
        assertThat(blobs.find(null)).isEmpty();
        assertThat(blobs.find("")).isEmpty();
        assertThat(blobs.find("   ")).isEmpty();
    }

    @Test
    void absolutePathIsEmpty() throws IOException {
        String rawPath = blobs.store("pdf".getBytes(StandardCharsets.US_ASCII), SHA);

        assertThat(blobs.find(rawRoot.resolve(rawPath).toString())).isEmpty();
        assertThat(blobs.find("/etc/passwd")).isEmpty();
    }

    @Test
    void parentTraversalIsEmpty() throws IOException {
        Files.writeString(home.resolve("outside.txt"), "secret");

        assertThat(blobs.find("../outside.txt")).isEmpty();
        assertThat(blobs.find("aa/../../outside.txt")).isEmpty();
        assertThat(blobs.find("aa/..")).isEmpty();
    }

    @Test
    void directoryIsNotReturned() throws IOException {
        Files.createDirectories(rawRoot.resolve("dd").resolve("directory"));

        assertThat(blobs.find("dd/directory")).isEmpty();
    }

    @Test
    void symlinkEscapeIsEmpty() throws IOException {
        Path outside = home.resolve("outside.pdf");
        Files.writeString(outside, "%PDF-1.7 secret");
        Files.createDirectories(rawRoot.resolve("ee"));
        try {
            Files.createSymbolicLink(rawRoot.resolve("ee").resolve("escape"), outside);
        } catch (UnsupportedOperationException | IOException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "symlinks unavailable");
            return;
        }

        assertThat(blobs.find("ee/escape")).isEmpty();
    }

    @Test
    void symlinkInsideRootToARegularFileIsAllowed() throws IOException {
        String rawPath = blobs.store("%PDF-1.7".getBytes(StandardCharsets.US_ASCII), SHA);
        Files.createDirectories(rawRoot.resolve("ff"));
        try {
            Files.createSymbolicLink(rawRoot.resolve("ff").resolve("link"), rawRoot.resolve(rawPath));
        } catch (UnsupportedOperationException | IOException e) {
            org.junit.jupiter.api.Assumptions.assumeTrue(false, "symlinks unavailable");
            return;
        }

        assertThat(blobs.find("ff/link")).isPresent();
    }
}
