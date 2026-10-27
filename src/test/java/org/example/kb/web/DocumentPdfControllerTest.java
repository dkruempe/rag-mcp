package org.example.kb.web;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.DocumentStatus;
import org.example.kb.ingest.fetch.FileBlobStore;
import org.example.kb.store.DocumentRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DocumentPdfControllerTest {

    private static final String HASH = "abc123";
    private static final byte[] PDF = "%PDF-1.7\noriginal bytes\n%%EOF\n"
            .getBytes(StandardCharsets.US_ASCII);

    @TempDir
    Path home;

    private DocumentRepository documents;
    private FileBlobStore blobs;
    private MockMvc mvc;
    private String rawPath;

    @BeforeEach
    void setUp() throws IOException {
        documents = mock(DocumentRepository.class);
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        blobs = new FileBlobStore(properties);
        rawPath = blobs.store(PDF, HASH);
        mvc = MockMvcBuilders.standaloneSetup(new DocumentPdfController(documents, blobs)).build();
    }

    @Test
    void servesStoredPdfBytesInlineWithSecurityHeaders() throws Exception {
        stubDocument(document(1, rawPath, HASH, "CICS Guide"));

        mvc.perform(get("/document/1/pdf"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(content().bytes(PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"document-1.pdf\""))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, PDF.length))
                .andExpect(header().string(HttpHeaders.ETAG, "\"" + HASH + "\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL,
                        "private, max-age=0, must-revalidate"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"))
                .andExpect(header().string("X-Frame-Options", "SAMEORIGIN"));
    }

    @Test
    void matchingEtagReturnsNotModified() throws Exception {
        stubDocument(document(1, rawPath, HASH, "CICS Guide"));

        mvc.perform(get("/document/1/pdf").header(HttpHeaders.IF_NONE_MATCH, "\"" + HASH + "\""))
                .andExpect(status().isNotModified())
                .andExpect(content().bytes(new byte[0]))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL,
                        "private, max-age=0, must-revalidate"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void rangeRequestIsHandledByTheFramework() throws Exception {
        stubDocument(document(1, rawPath, HASH, "CICS Guide"));

        // Spring MVC 6.2 supports byte ranges for Resource return values, so
        // the automatic Accept-Ranges advertisement is backed by real support.
        mvc.perform(get("/document/1/pdf").header(HttpHeaders.RANGE, "bytes=0-4"))
                .andExpect(status().isPartialContent())
                .andExpect(content().bytes("%PDF-".getBytes(StandardCharsets.US_ASCII)))
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, 5))
                .andExpect(header().string(HttpHeaders.CONTENT_RANGE,
                        "bytes 0-4/" + PDF.length));
    }

    @Test
    void nonMatchingEtagReturnsThePdf() throws Exception {
        stubDocument(document(1, rawPath, HASH, "CICS Guide"));

        mvc.perform(get("/document/1/pdf").header(HttpHeaders.IF_NONE_MATCH, "\"other\""))
                .andExpect(status().isOk())
                .andExpect(content().bytes(PDF));
    }

    @Test
    void headReturnsMetadataWithoutABody() throws Exception {
        stubDocument(document(1, rawPath, HASH, "CICS Guide"));

        // Standalone MockMvc does not suppress the body for HEAD the way a
        // servlet container does, so only the metadata contract is asserted.
        mvc.perform(head("/document/1/pdf"))
                .andExpect(status().isOk())
                .andExpect(header().longValue(HttpHeaders.CONTENT_LENGTH, PDF.length))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"document-1.pdf\""));
    }

    @Test
    void unknownDocumentIsNotFound() throws Exception {
        when(documents.findById(999L)).thenReturn(Optional.empty());

        mvc.perform(get("/document/999/pdf"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    void invalidDocumentIdIsNotFound() throws Exception {
        mvc.perform(get("/document/not-a-number/pdf"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/document/0/pdf"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(documents);
    }

    @Test
    void missingRawPathIsNotFound() throws Exception {
        when(documents.findById(1L)).thenReturn(Optional.of(document(1, null, HASH, "No blob")));
        when(documents.findById(2L)).thenReturn(Optional.of(document(2, "  ", HASH, "No blob")));

        mvc.perform(get("/document/1/pdf")).andExpect(status().isNotFound());
        mvc.perform(get("/document/2/pdf")).andExpect(status().isNotFound());
    }

    @Test
    void missingBlobIsNotFound() throws Exception {
        stubDocument(document(1, "ff/missing", HASH, "Missing blob"));

        mvc.perform(get("/document/1/pdf"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    void traversingRawPathIsNotFound() throws Exception {
        stubDocument(document(1, "../../etc/passwd", HASH, "Traversal"));

        mvc.perform(get("/document/1/pdf")).andExpect(status().isNotFound());
    }

    @Test
    void nonPdfBytesAreNotFound() throws Exception {
        String textPath = blobs.store("plain text".getBytes(StandardCharsets.UTF_8), "text1234");
        stubDocument(document(1, textPath, HASH, "Not a pdf"));

        mvc.perform(get("/document/1/pdf")).andExpect(status().isNotFound());
    }

    @Test
    void titleCannotInjectHeaders() throws Exception {
        stubDocument(document(1, rawPath, HASH,
                "Evil\r\nX-Injected: yes\r\n\r\n<script>alert(1)</script>"));

        mvc.perform(get("/document/1/pdf"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"document-1.pdf\""))
                .andExpect(header().doesNotExist("X-Injected"))
                .andExpect(content().bytes(PDF));
    }

    @Test
    void missingContentHashOmitsTheEtag() throws Exception {
        stubDocument(document(1, rawPath, null, "No hash"));

        mvc.perform(get("/document/1/pdf"))
                .andExpect(status().isOk())
                .andExpect(header().doesNotExist(HttpHeaders.ETAG));
    }

    private void stubDocument(DocumentRecord document) {
        when(documents.findById(document.id())).thenReturn(Optional.of(document));
    }

    private static DocumentRecord document(long id, String rawPath, String contentHash, String title) {
        Instant now = Instant.parse("2026-10-24T09:00:00Z");
        return new DocumentRecord(id, 7, "external-" + id, "https://example.test/doc/" + id,
                title, "cics", "6.1", "en", "application/pdf", "IBM_INTERNAL",
                contentHash, null, null, rawPath, 3, DocumentStatus.ACTIVE, now, now);
    }
}
