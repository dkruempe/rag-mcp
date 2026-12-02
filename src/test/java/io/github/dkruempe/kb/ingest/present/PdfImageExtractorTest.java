package io.github.dkruempe.kb.ingest.present;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import org.junit.jupiter.api.Test;

class PdfImageExtractorTest {

    @Test
    void extractsOneRasterImageAndStoresItOnce() throws IOException {
        byte[] png = png(64, 64, Color.RED);
        byte[] pdf = pdf(1, png, 1);
        InMemoryBlobStore blobs = new InMemoryBlobStore();

        List<DocumentAsset> assets = new PdfImageExtractor(blobs).extract(7L, pdf);

        assertThat(assets).singleElement().satisfies(asset -> {
            assertThat(asset.docId()).isEqualTo(7L);
            assertThat(asset.logicalPath()).isEqualTo("pdf/page-1/image-0.png");
            assertThat(asset.mime()).isEqualTo("image/png");
            assertThat(asset.size()).isPositive();
            assertThat(asset.blobPath()).isNotBlank();
        });
        assertThat(blobs.stored).hasSize(1);
    }

    @Test
    void deduplicatesTheSameImageDrawnOnSeveralPages() throws IOException {
        byte[] png = png(64, 64, Color.BLUE);
        byte[] pdf = pdf(2, png, 2);
        InMemoryBlobStore blobs = new InMemoryBlobStore();

        List<DocumentAsset> assets = new PdfImageExtractor(blobs).extract(9L, pdf);

        assertThat(assets).singleElement().satisfies(asset ->
                assertThat(asset.logicalPath()).isEqualTo("pdf/page-1/image-0.png"));
        assertThat(blobs.stored).hasSize(1);
    }

    @Test
    void skipsImagesSmallerThanThirtyTwoPixels() throws IOException {
        byte[] png = png(16, 16, Color.GREEN);
        byte[] pdf = pdf(1, png, 1);
        InMemoryBlobStore blobs = new InMemoryBlobStore();

        List<DocumentAsset> assets = new PdfImageExtractor(blobs).extract(5L, pdf);

        assertThat(assets).isEmpty();
        assertThat(blobs.stored).isEmpty();
    }

    private static byte[] pdf(int pages, byte[] imageBytes, int drawsPerPage) throws IOException {
        try (PDDocument document = new PDDocument()) {
            PDImageXObject image = PDImageXObject.createFromByteArray(document, imageBytes, "fig");
            for (int pageIndex = 0; pageIndex < pages; pageIndex++) {
                PDPage page = new PDPage(PDRectangle.A4);
                document.addPage(page);
                try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                    for (int draw = 0; draw < drawsPerPage; draw++) {
                        content.drawImage(image, 50, 500, 200, 200);
                    }
                }
            }
            ByteArrayOutputStream output = new ByteArrayOutputStream();
            document.save(output);
            return output.toByteArray();
        }
    }

    private static byte[] png(int width, int height, Color color) throws IOException {
        BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = image.createGraphics();
        try {
            graphics.setColor(color);
            graphics.fillRect(0, 0, width, height);
        } finally {
            graphics.dispose();
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        ImageIO.write(image, "png", output);
        return output.toByteArray();
    }

    private static final class InMemoryBlobStore implements BlobStore {

        private final Map<String, byte[]> stored = new LinkedHashMap<>();

        @Override
        public String store(byte[] content, String sha256) {
            stored.put(sha256, content);
            return "blob/" + sha256;
        }
    }
}
