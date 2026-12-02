package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.fetch.BlobStore.BlobResource;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DocumentAssetControllerTest {

    private static final byte[] IMAGE = {1, 2, 3, 4, 5};

    @TempDir
    Path tempDir;

    private DocumentAssetRepository assets;
    private BlobStore blobs;
    private MockMvc mockMvc;
    private Path imageFile;
    private DocumentAsset asset;

    @BeforeEach
    void setUp() throws IOException {
        assets = mock(DocumentAssetRepository.class);
        blobs = mock(BlobStore.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new DocumentAssetController(assets, blobs))
                .build();

        imageFile = tempDir.resolve("pic.png");
        Files.write(imageFile, IMAGE);
        asset = new DocumentAsset(1L, "pic.png", "ab/hash", "image/png", IMAGE.length);
    }

    @Test
    void servesAKnownAssetWithImageContentTypeAndResourceHeaders() throws Exception {
        when(assets.find(1L, "pic.png")).thenReturn(Optional.of(asset));
        when(blobs.find("ab/hash"))
                .thenReturn(Optional.of(new BlobResource(imageFile, IMAGE.length)));

        MvcResult result = mockMvc.perform(get("/document/1/asset").param("path", "pic.png"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentType()).isEqualTo("image/png");
        assertThat(result.getResponse().getHeader("X-Content-Type-Options"))
                .isEqualTo("nosniff");
        assertThat(result.getResponse().getHeader("Cross-Origin-Resource-Policy"))
                .isEqualTo("same-origin");
        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(IMAGE);
    }

    @Test
    void servesAnExtractedPdfFigureByItsLogicalPath() throws Exception {
        DocumentAsset figure = new DocumentAsset(1L, "pdf/page-2/image-0.png", "ab/hash",
                "image/png", IMAGE.length);
        when(assets.find(1L, "pdf/page-2/image-0.png")).thenReturn(Optional.of(figure));
        when(blobs.find("ab/hash"))
                .thenReturn(Optional.of(new BlobResource(imageFile, IMAGE.length)));

        MvcResult result = mockMvc.perform(get("/document/1/asset")
                        .param("path", "pdf/page-2/image-0.png"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentType()).isEqualTo("image/png");
        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(IMAGE);
    }

    @Test
    void servesAnExtractedPdfDiagramByItsLogicalPath() throws Exception {
        DocumentAsset diagram = new DocumentAsset(1L, "pdf/diagram/page-2/1.png", "ab/hash",
                "image/png", IMAGE.length);
        when(assets.find(1L, "pdf/diagram/page-2/1.png")).thenReturn(Optional.of(diagram));
        when(blobs.find("ab/hash"))
                .thenReturn(Optional.of(new BlobResource(imageFile, IMAGE.length)));

        MvcResult result = mockMvc.perform(get("/document/1/asset")
                        .param("path", "pdf/diagram/page-2/1.png"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentType()).isEqualTo("image/png");
        assertThat(result.getResponse().getContentAsByteArray()).isEqualTo(IMAGE);
    }

    @Test
    void unknownLogicalPathIsNotFound() throws Exception {
        when(assets.find(1L, "missing.png")).thenReturn(Optional.empty());

        mockMvc.perform(get("/document/1/asset").param("path", "missing.png"))
                .andExpect(status().isNotFound());
    }

    @Test
    void rejectsNonImageMimeEvenWhenTheRowExists() throws Exception {
        when(assets.find(1L, "pic.png")).thenReturn(Optional.of(
                new DocumentAsset(1L, "pic.png", "ab/hash", "text/html", IMAGE.length)));

        mockMvc.perform(get("/document/1/asset").param("path", "pic.png"))
                .andExpect(status().isNotFound());
    }

    @Test
    void knownRowWithAMissingBlobIsNotFound() throws Exception {
        when(assets.find(1L, "pic.png")).thenReturn(Optional.of(asset));
        when(blobs.find("ab/hash")).thenReturn(Optional.empty());

        mockMvc.perform(get("/document/1/asset").param("path", "pic.png"))
                .andExpect(status().isNotFound());
    }
}
