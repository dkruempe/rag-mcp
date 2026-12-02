package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.fetch.BlobStore.BlobResource;
import io.github.dkruempe.kb.store.DocumentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DocumentSourceControllerTest {

    private static final String SOURCE = """
            = Demo
            Use <script>alert('x')</script> now.
            third line
            """;

    @TempDir
    Path tempDir;

    private DocumentRepository documents;
    private BlobStore blobs;
    private MockMvc mockMvc;
    private Path rawFile;

    @BeforeEach
    void setUp() throws IOException {
        documents = mock(DocumentRepository.class);
        blobs = mock(BlobStore.class);
        mockMvc = MockMvcBuilders
                .standaloneSetup(new DocumentSourceController(documents, blobs))
                .build();

        rawFile = tempDir.resolve("raw.adoc");
        Files.writeString(rawFile, SOURCE, StandardCharsets.UTF_8);
        when(blobs.find("ab/hash"))
                .thenReturn(Optional.of(new BlobResource(rawFile, Files.size(rawFile))));
        when(documents.findById(1L))
                .thenReturn(Optional.of(document("text/asciidoc", "https://example.test/demo.adoc",
                        "ab/hash")));
    }

    @Test
    void htmlViewerNumberLinesEscapesSourceAndHighlightsTheRequestedLine() throws Exception {
        MvcResult result = mockMvc.perform(get("/document/1/source").param("line", "2"))
                .andExpect(status().isOk())
                .andReturn();
        String html = result.getResponse().getContentAsString(StandardCharsets.UTF_8);

        assertThat(html).contains("<li id=\"L1\" class=\"source-line\">");
        assertThat(html).contains("<li id=\"L2\" class=\"source-line is-highlighted\">");
        assertThat(html).contains("<li id=\"L3\" class=\"source-line\">");
        assertThat(html).contains("&lt;script&gt;alert(&#39;x&#39;)&lt;/script&gt;");
        assertThat(html).doesNotContain("<script>alert");
        assertThat(html).contains("name=\"line\"");
        assertThat(html).contains("href=\"/document/1/source/raw\"");
    }

    @Test
    void rawEndpointServesUtf8PlainTextWithNosniff() throws Exception {
        MvcResult result = mockMvc.perform(get("/document/1/source/raw"))
                .andExpect(status().isOk())
                .andReturn();

        assertThat(result.getResponse().getContentType())
                .startsWith("text/plain")
                .containsIgnoringCase("UTF-8");
        assertThat(result.getResponse().getHeader("X-Content-Type-Options"))
                .isEqualTo("nosniff");
        assertThat(result.getResponse().getHeader("Cross-Origin-Resource-Policy"))
                .isEqualTo("same-origin");
        assertThat(result.getResponse().getContentAsString(StandardCharsets.UTF_8))
                .isEqualTo(SOURCE);
    }

    @Test
    void pdfDocumentsHaveNoTextViewerOrRawEndpoint() throws Exception {
        when(documents.findById(1L))
                .thenReturn(Optional.of(document("application/pdf",
                        "https://example.test/demo.pdf", "cd/hash")));

        mockMvc.perform(get("/document/1/source")).andExpect(status().isNotFound());
        mockMvc.perform(get("/document/1/source/raw")).andExpect(status().isNotFound());
    }

    private static DocumentRecord document(String mime, String uri, String rawPath) {
        Instant now = Instant.parse("2026-10-24T09:00:00Z");
        return new DocumentRecord(1, 7, "external-1", uri, "Demo", "spring-boot", "4.0", "en",
                mime, "APACHE2", "hash", "etag", null, rawPath, 3, DocumentStatus.ACTIVE, now,
                now);
    }
}
