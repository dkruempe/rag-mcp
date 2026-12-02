package io.github.dkruempe.kb.web;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Optional;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.font.PDType1Font;
import org.apache.pdfbox.pdmodel.font.Standard14Fonts;
import org.apache.pdfbox.text.PDFTextStripper;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.ingest.fetch.FileBlobStore;
import io.github.dkruempe.kb.store.DocumentRepository;
import io.github.dkruempe.kb.web.pdf.PdfPageService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class DocumentPdfPageControllerTest {

    private static final String HASH = "abc123";
    private static final String TITLE = "CICS Guide";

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
        rawPath = blobs.store(pdf(3), HASH);
        PdfPageService service = new PdfPageService(documents, blobs);
        mvc = MockMvcBuilders.standaloneSetup(new DocumentPdfPageController(service)).build();
    }

    @Test
    void servesOnePdfPageInlineWithSecurityHeaders() throws Exception {
        stubDocument(document(1, rawPath, HASH, TITLE));

        MvcResult result = mvc.perform(get("/document/1/pdf/page/2"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_PDF))
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"document-1-page-2.pdf\""))
                .andExpect(header().string(HttpHeaders.ETAG, "\"" + HASH + "-p2\""))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL,
                        "private, max-age=3600, must-revalidate"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("Cross-Origin-Resource-Policy", "same-origin"))
                .andReturn();

        byte[] body = result.getResponse().getContentAsByteArray();
        assertThat(result.getResponse().getContentLength()).isEqualTo(body.length);
        assertThat(body).startsWith("%PDF-".getBytes(StandardCharsets.US_ASCII));
        try (PDDocument extracted = Loader.loadPDF(body)) {
            assertThat(extracted.getNumberOfPages()).isEqualTo(1);
            assertThat(new PDFTextStripper().getText(extracted)).contains("Page 2");
        }
    }

    @Test
    void matchingEtagReturnsNotModified() throws Exception {
        stubDocument(document(1, rawPath, HASH, TITLE));

        mvc.perform(get("/document/1/pdf/page/2")
                        .header(HttpHeaders.IF_NONE_MATCH, "\"" + HASH + "-p2\""))
                .andExpect(status().isNotModified())
                .andExpect(content().bytes(new byte[0]))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL,
                        "private, max-age=3600, must-revalidate"))
                .andExpect(header().string("X-Content-Type-Options", "nosniff"));
    }

    @Test
    void nonMatchingEtagReturnsThePage() throws Exception {
        stubDocument(document(1, rawPath, HASH, TITLE));

        mvc.perform(get("/document/1/pdf/page/2")
                        .header(HttpHeaders.IF_NONE_MATCH, "\"" + HASH + "-p1\""))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.ETAG, "\"" + HASH + "-p2\""));
    }

    @Test
    void headReturnsMetadataWithoutABody() throws Exception {
        stubDocument(document(1, rawPath, HASH, TITLE));

        // Standalone MockMvc does not suppress the body for HEAD the way a
        // servlet container does, so only the metadata contract is asserted.
        mvc.perform(head("/document/1/pdf/page/1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"document-1-page-1.pdf\""));
    }

    @Test
    void unknownDocumentIsNotFound() throws Exception {
        when(documents.findById(999L)).thenReturn(Optional.empty());

        mvc.perform(get("/document/999/pdf/page/1"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    void invalidDocumentIdIsNotFound() throws Exception {
        mvc.perform(get("/document/not-a-number/pdf/page/1"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/document/0/pdf/page/1"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(documents);
    }

    @Test
    void invalidPageNumberIsNotFound() throws Exception {
        mvc.perform(get("/document/1/pdf/page/not-a-number"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/document/1/pdf/page/0"))
                .andExpect(status().isNotFound());

        verifyNoInteractions(documents);
    }

    @Test
    void missingRawPathIsNotFound() throws Exception {
        when(documents.findById(1L)).thenReturn(Optional.of(document(1, null, HASH, "No blob")));
        when(documents.findById(2L)).thenReturn(Optional.of(document(2, "  ", HASH, "No blob")));

        mvc.perform(get("/document/1/pdf/page/1")).andExpect(status().isNotFound());
        mvc.perform(get("/document/2/pdf/page/1")).andExpect(status().isNotFound());
    }

    @Test
    void missingBlobIsNotFound() throws Exception {
        stubDocument(document(1, "ff/missing", HASH, "Missing blob"));

        mvc.perform(get("/document/1/pdf/page/1"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    void outOfRangePageIsNotFound() throws Exception {
        stubDocument(document(1, rawPath, HASH, TITLE));

        mvc.perform(get("/document/1/pdf/page/4")).andExpect(status().isNotFound());
        mvc.perform(get("/document/1/pdf/page/999")).andExpect(status().isNotFound());
    }

    @Test
    void nonPdfBytesAreNotFound() throws Exception {
        String textPath = blobs.store("plain text".getBytes(StandardCharsets.UTF_8), "text1234");
        stubDocument(document(1, textPath, HASH, "Not a pdf"));

        mvc.perform(get("/document/1/pdf/page/1")).andExpect(status().isNotFound());
    }

    @Test
    void titleAndPathDoNotLeakIntoTheResponse() throws Exception {
        String evilTitle = "Evil\r\nX-Injected: yes\r\n\r\n<script>alert(1)</script>";
        stubDocument(document(1, rawPath, HASH, evilTitle));

        MvcResult result = mvc.perform(get("/document/1/pdf/page/1"))
                .andExpect(status().isOk())
                .andExpect(header().string(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"document-1-page-1.pdf\""))
                .andExpect(header().doesNotExist("X-Injected"))
                .andReturn();

        String body = new String(result.getResponse().getContentAsByteArray(),
                StandardCharsets.ISO_8859_1);
        assertThat(body).doesNotContain(evilTitle).doesNotContain(rawPath).doesNotContain(TITLE);
    }

    @Test
    void missingContentHashOmitsTheEtag() throws Exception {
        stubDocument(document(1, rawPath, null, "No hash"));

        mvc.perform(get("/document/1/pdf/page/1"))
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

    /** A PDF whose pages contain the text {@code Page N}. */
    private static byte[] pdf(int pageCount) throws IOException {
        try (PDDocument document = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            for (int number = 1; number <= pageCount; number++) {
                PDPage page = new PDPage();
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    content.beginText();
                    content.setFont(new PDType1Font(Standard14Fonts.FontName.HELVETICA), 12);
                    content.newLineAtOffset(72, 700);
                    content.showText("Page " + number);
                    content.endText();
                }
            }
            document.save(out);
            return out.toByteArray();
        }
    }
}
