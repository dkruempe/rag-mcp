package io.github.dkruempe.kb.ingest.present;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class SourceAssetServiceTest {

    @TempDir
    Path root;

    private BlobStore blobs;
    private SourceAssetService service;
    private Path page;

    @BeforeEach
    void setUp() throws IOException {
        // The connector-provided asset root; images below it are allowed.
        Files.createDirectories(root.resolve(".git"));
        Path pages = root.resolve("modules/ROOT/pages/step");
        Files.createDirectories(pages);
        page = pages.resolve("page.adoc");
        Files.writeString(page, "= Page", StandardCharsets.UTF_8);

        Path images = root.resolve("modules/ROOT/assets/images");
        Files.createDirectories(images);
        Files.write(images.resolve("pic.png"), new byte[] {1, 2, 3, 4});

        blobs = mock(BlobStore.class);
        service = new SourceAssetService(blobs);
    }

    @Test
    void capturesImagesFromAntoraModuleAssetsAndStoresTheBlob() throws IOException {
        when(blobs.store(any(byte[].class), anyString())).thenReturn("ab/hash");
        String source = "image::pic.png[A picture]";
        RawDocument raw = rawDocument(source);

        Map<String, DocumentAsset> assets = service.capture(1L, raw, source);

        assertThat(assets).containsOnlyKeys("pic.png");
        DocumentAsset asset = assets.get("pic.png");
        assertThat(asset.docId()).isEqualTo(1L);
        assertThat(asset.logicalPath()).isEqualTo("pic.png");
        assertThat(asset.blobPath()).isEqualTo("ab/hash");
        assertThat(asset.mime()).isEqualTo("image/png");
        assertThat(asset.size()).isEqualTo(4);
        verify(blobs).store(any(byte[].class), anyString());
    }

    @Test
    void skipsImageTargetsThatEscapeTheCheckoutRoot() throws IOException {
        String source = "image::../../../../secret.png[Secret]";
        RawDocument raw = rawDocument(source);

        assertThat(service.capture(1L, raw, source)).isEmpty();
        verify(blobs, never()).store(any(byte[].class), anyString());
    }

    @Test
    void skipsFilesThatAreNotImages() throws IOException {
        Path images = root.resolve("modules/ROOT/assets/images");
        Files.writeString(images.resolve("notes.txt"), "not an image", StandardCharsets.UTF_8);
        String source = "image::notes.txt[Notes]";
        RawDocument raw = rawDocument(source);

        assertThat(service.capture(1L, raw, source)).isEmpty();
        verify(blobs, never()).store(any(byte[].class), anyString());
    }

    private RawDocument rawDocument(String source) {
        return new RawDocument(source.getBytes(StandardCharsets.UTF_8), "text/asciidoc",
                page.toUri().toString(), null, null, page, root);
    }
}
