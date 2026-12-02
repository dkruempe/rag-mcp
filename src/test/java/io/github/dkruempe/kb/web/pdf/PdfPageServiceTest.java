package io.github.dkruempe.kb.web.pdf;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import javax.imageio.ImageIO;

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
import io.github.dkruempe.kb.web.pdf.PdfPageService.PageImage;
import io.github.dkruempe.kb.web.pdf.PdfPageService.PagePdf;
import io.github.dkruempe.kb.web.pdf.PdfPageService.PdfPageNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class PdfPageServiceTest {

    private static final String HASH = "abc123";
    private static final long DOC_ID = 1L;
    private static final byte[] PNG_MAGIC = {
            (byte) 0x89, 'P', 'N', 'G', 0x0D, 0x0A, 0x1A, 0x0A
    };

    @TempDir
    Path home;

    private DocumentRepository documents;
    private FileBlobStore blobs;
    private PdfPageService service;
    private String rawPath;

    @BeforeEach
    void setUp() throws IOException {
        documents = mock(DocumentRepository.class);
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        blobs = new FileBlobStore(properties);
        rawPath = blobs.store(pdf(3), HASH);
        service = new PdfPageService(documents, blobs);
    }

    @Test
    void extractsTheRequestedPhysicalPage() throws IOException {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));

        PagePdf result = service.page(DOC_ID, 2);

        assertThat(result.page()).isEqualTo(2);
        assertThat(result.pageCount()).isEqualTo(3);
        assertThat(result.etag()).isEqualTo("\"" + HASH + "-p2\"");
        assertThat(result.bytes()).startsWith("%PDF-".getBytes(StandardCharsets.US_ASCII));
        try (PDDocument extracted = Loader.loadPDF(result.bytes())) {
            assertThat(extracted.getNumberOfPages()).isEqualTo(1);
            assertThat(new PDFTextStripper().getText(extracted)).contains("Page 2");
        }
    }

    @Test
    void pagesAreOneBasedIncludingTheLastPage() throws IOException {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));

        assertThat(textOf(service.page(DOC_ID, 1))).contains("Page 1");
        assertThat(textOf(service.page(DOC_ID, 3))).contains("Page 3");
    }

    @Test
    void pageCountMatchesTheOriginal() {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));

        assertThat(service.page(DOC_ID, 1).pageCount()).isEqualTo(3);
    }

    @Test
    void outOfRangePagesAreNotFound() {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));

        for (int page : List.of(0, -1, 4, Integer.MAX_VALUE)) {
            assertThatThrownBy(() -> service.page(DOC_ID, page))
                    .isInstanceOf(PdfPageNotFoundException.class);
        }
    }

    @Test
    void unknownDocumentIsNotFound() {
        when(documents.findById(999L)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.page(999L, 1))
                .isInstanceOf(PdfPageNotFoundException.class);
    }

    @Test
    void missingRawPathIsNotFound() {
        when(documents.findById(1L)).thenReturn(Optional.of(document(1, null, HASH, "No blob")));
        when(documents.findById(2L)).thenReturn(Optional.of(document(2, "  ", HASH, "No blob")));

        assertThatThrownBy(() -> service.page(1L, 1))
                .isInstanceOf(PdfPageNotFoundException.class);
        assertThatThrownBy(() -> service.page(2L, 1))
                .isInstanceOf(PdfPageNotFoundException.class);
    }

    @Test
    void missingBlobIsNotFound() {
        stubDocument(document(DOC_ID, "ff/missing", HASH, "Missing blob"));

        assertThatThrownBy(() -> service.page(DOC_ID, 1))
                .isInstanceOf(PdfPageNotFoundException.class);
    }

    @Test
    void traversingRawPathIsNotFound() {
        stubDocument(document(DOC_ID, "../../etc/passwd", HASH, "Traversal"));

        assertThatThrownBy(() -> service.page(DOC_ID, 1))
                .isInstanceOf(PdfPageNotFoundException.class);
    }

    @Test
    void nonPdfBlobIsNotFound() throws IOException {
        String textPath = blobs.store("plain text".getBytes(StandardCharsets.UTF_8), "text1234");
        stubDocument(document(DOC_ID, textPath, HASH, "Not a pdf"));

        assertThatThrownBy(() -> service.page(DOC_ID, 1))
                .isInstanceOf(PdfPageNotFoundException.class);
    }

    @Test
    void etagIncludesThePageAndOnlyUsesSafeHashes() {
        assertThat(PdfPageService.etag("abc123", 2)).isEqualTo("\"abc123-p2\"");
        assertThat(PdfPageService.etag(" a.b_c~d-1 ", 7)).isEqualTo("\"a.b_c~d-1-p7\"");
        assertThat(PdfPageService.etag(null, 1)).isNull();
        assertThat(PdfPageService.etag("  ", 1)).isNull();
        assertThat(PdfPageService.etag("bad\"hash", 1)).isNull();
        assertThat(PdfPageService.etag("bad hash", 1)).isNull();
    }

    @Test
    void aDocumentWithoutAHashOmitsTheEtagButStillServesThePage() {
        stubDocument(document(DOC_ID, rawPath, null, "No hash"));

        PagePdf result = service.page(DOC_ID, 1);

        assertThat(result.etag()).isNull();
        assertThat(result.bytes()).isNotEmpty();
    }

    @Test
    void secondCallIsServedFromCacheWithoutTheBlob() throws IOException {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));
        PagePdf first = service.page(DOC_ID, 2);
        Path blobPath = blobs.find(rawPath).orElseThrow().path();
        Files.delete(blobPath);

        PagePdf second = service.page(DOC_ID, 2);

        // The blob is gone; only the cached page can satisfy this call.
        assertThat(second).isSameAs(first);
        assertThat(second.bytes()).isEqualTo(first.bytes());
        assertThat(second.etag()).isEqualTo(first.etag());
    }

    @Test
    void pageCacheIsBounded() throws IOException {
        String largePath = blobs.store(pdf(40), "large123");
        stubDocument(document(DOC_ID, largePath, "large123", "Large"));

        for (int page = 1; page <= 40; page++) {
            assertThat(service.page(DOC_ID, page).page()).isEqualTo(page);
        }

        assertThat(service.cachedPageCount()).isEqualTo(32);
    }

    @Test
    void rendersTheRequestedPageAsPngAtTheRequestedWidth() throws IOException {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));

        PageImage image = service.image(DOC_ID, 2, 1600);

        assertThat(image.page()).isEqualTo(2);
        assertThat(image.pageCount()).isEqualTo(3);
        assertThat(image.width()).isEqualTo(1600);
        assertThat(image.etag()).isEqualTo("\"" + HASH + "-p2-w1600\"");
        assertThat(image.bytes()).startsWith(PNG_MAGIC);

        BufferedImage decoded = decode(image);
        assertThat(decoded.getWidth()).isEqualTo(1600);
        assertThat(decoded.getHeight()).isGreaterThan(1600);
    }

    @Test
    void imageWidthIsClampedToTheSupportedRange() throws IOException {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));

        PageImage tiny = service.image(DOC_ID, 1, 100);
        PageImage huge = service.image(DOC_ID, 1, 99_999);

        assertThat(tiny.width()).isEqualTo(PdfPageService.MIN_IMAGE_WIDTH);
        assertThat(decode(tiny).getWidth()).isEqualTo(PdfPageService.MIN_IMAGE_WIDTH);
        assertThat(huge.width()).isEqualTo(PdfPageService.MAX_IMAGE_WIDTH);
        assertThat(decode(huge).getWidth()).isEqualTo(PdfPageService.MAX_IMAGE_WIDTH);
    }

    @Test
    void imagePageCountAndOutOfRangePagesAreNotFound() {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));

        assertThat(service.image(DOC_ID, 1, 800).pageCount()).isEqualTo(3);
        for (int page : List.of(0, -1, 4, Integer.MAX_VALUE)) {
            assertThatThrownBy(() -> service.image(DOC_ID, page, 800))
                    .isInstanceOf(PdfPageNotFoundException.class);
        }
    }

    @Test
    void unknownDocumentAndMissingBlobAreNotFoundForImages() {
        when(documents.findById(999L)).thenReturn(Optional.empty());
        stubDocument(document(DOC_ID, "ff/missing", HASH, "Missing blob"));

        assertThatThrownBy(() -> service.image(999L, 1, 800))
                .isInstanceOf(PdfPageNotFoundException.class);
        assertThatThrownBy(() -> service.image(DOC_ID, 1, 800))
                .isInstanceOf(PdfPageNotFoundException.class);
    }

    @Test
    void secondImageCallIsServedFromCacheWithoutTheBlob() throws IOException {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));
        PageImage first = service.image(DOC_ID, 2, 1200);
        Path blobPath = blobs.find(rawPath).orElseThrow().path();
        Files.delete(blobPath);

        PageImage second = service.image(DOC_ID, 2, 1200);

        // The blob is gone; only the cached image can satisfy this call.
        assertThat(second).isSameAs(first);
        assertThat(second.bytes()).isEqualTo(first.bytes());
        assertThat(service.cachedImageCount()).isEqualTo(1);
    }

    @Test
    void imageCacheIsBounded() throws IOException {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));

        for (int width = PdfPageService.MIN_IMAGE_WIDTH; width < 500; width++) {
            assertThat(service.image(DOC_ID, 1, width).width()).isEqualTo(width);
        }

        assertThat(service.cachedImageCount()).isEqualTo(16);
    }

    @Test
    void imageEtagIncludesThePageAndWidthAndOnlyUsesSafeHashes() {
        assertThat(PdfPageService.imageEtag("abc123", 2, 1600))
                .isEqualTo("\"abc123-p2-w1600\"");
        assertThat(PdfPageService.imageEtag(null, 1, 800)).isNull();
        assertThat(PdfPageService.imageEtag("  ", 1, 800)).isNull();
        assertThat(PdfPageService.imageEtag("bad\"hash", 1, 800)).isNull();
        assertThat(PdfPageService.imageEtag("bad hash", 1, 800)).isNull();
    }

    @Test
    void concurrentRequestsForDifferentPagesAreConsistent() throws Exception {
        stubDocument(document(DOC_ID, rawPath, HASH, "CICS Guide"));
        ExecutorService pool = Executors.newFixedThreadPool(8);
        try {
            List<Callable<Integer>> tasks = new ArrayList<>();
            for (int i = 0; i < 24; i++) {
                int page = (i % 3) + 1;
                tasks.add(() -> {
                    PagePdf result = service.page(DOC_ID, page);
                    assertThat(result.page()).isEqualTo(page);
                    assertThat(result.pageCount()).isEqualTo(3);
                    return page;
                });
            }
            List<Future<Integer>> results = pool.invokeAll(tasks);
            for (Future<Integer> result : results) {
                assertThat(result.get()).isBetween(1, 3);
            }
        } finally {
            pool.shutdownNow();
        }
    }

    private static BufferedImage decode(PageImage image) throws IOException {
        BufferedImage decoded = ImageIO.read(new ByteArrayInputStream(image.bytes()));
        assertThat(decoded).isNotNull();
        return decoded;
    }

    private static String textOf(PagePdf pdf) throws IOException {
        try (PDDocument document = Loader.loadPDF(pdf.bytes())) {
            assertThat(document.getNumberOfPages()).isEqualTo(1);
            return new PDFTextStripper().getText(document);
        }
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
