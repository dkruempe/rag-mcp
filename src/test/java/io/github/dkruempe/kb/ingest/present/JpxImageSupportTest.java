package io.github.dkruempe.kb.ingest.present;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.graphics.color.PDDeviceRGB;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import org.apache.pdfbox.rendering.PDFRenderer;
import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import org.junit.jupiter.api.Test;

/** JPEG2000/JPX support for asset extraction and page rasterization. */
class JpxImageSupportTest {

    @Test
    void extractsJpxImageAndRendersItOnThePage() throws Exception {
        byte[] pdf = pdfWithJpx();
        InMemoryBlobStore blobs = new InMemoryBlobStore();

        List<DocumentAsset> assets = new PdfImageExtractor(blobs).extract(1L, pdf);

        assertThat(assets).singleElement().satisfies(asset -> {
            assertThat(asset.logicalPath()).isEqualTo("pdf/page-1/image-0.png");
            assertThat(asset.mime()).isEqualTo("image/png");
        });
        BufferedImage extracted = ImageIO.read(new ByteArrayInputStream(
                blobs.stored.get(assets.get(0).blobPath())));
        assertThat(redPixels(extracted)).isPositive();
        assertThat(bluePixels(extracted)).isPositive();

        try (PDDocument document = Loader.loadPDF(pdf)) {
            BufferedImage rendered = new PDFRenderer(document)
                    .renderImageWithDPI(0, 72);
            assertThat(redPixels(rendered)).isPositive();
            assertThat(bluePixels(rendered)).isPositive();
        }
    }

    private static byte[] pdfWithJpx() throws Exception {
        BufferedImage source = new BufferedImage(64, 64, BufferedImage.TYPE_INT_RGB);
        for (int y = 0; y < source.getHeight(); y++) {
            for (int x = 0; x < source.getWidth(); x++) {
                source.setRGB(x, y, x < source.getWidth() / 2 ? 0xFF0000 : 0x0000FF);
            }
        }
        ByteArrayOutputStream jpx = new ByteArrayOutputStream();
        assertThat(ImageIO.write(source, "JPEG2000", jpx)).isTrue();

        try (PDDocument document = new PDDocument()) {
            PDPage page = new PDPage(PDRectangle.A4);
            document.addPage(page);
            PDImageXObject image = new PDImageXObject(document,
                    new ByteArrayInputStream(jpx.toByteArray()),
                    COSName.getPDFName("JPXDecode"), source.getWidth(), source.getHeight(), 8,
                    PDDeviceRGB.INSTANCE);
            try (PDPageContentStream content = new PDPageContentStream(document, page)) {
                content.drawImage(image, 50, 500, 200, 200);
            }
            ByteArrayOutputStream pdf = new ByteArrayOutputStream();
            document.save(pdf);
            return pdf.toByteArray();
        }
    }

    private static long redPixels(BufferedImage image) {
        return count(image, true);
    }

    private static long bluePixels(BufferedImage image) {
        return count(image, false);
    }

    private static long count(BufferedImage image, boolean red) {
        long count = 0;
        for (int y = 0; y < image.getHeight(); y++) {
            for (int x = 0; x < image.getWidth(); x++) {
                int rgb = image.getRGB(x, y);
                int r = (rgb >> 16) & 0xFF;
                int g = (rgb >> 8) & 0xFF;
                int b = rgb & 0xFF;
                if (red ? r > 64 && r > g + 20 && r > b + 20
                        : b > 64 && b > r + 20 && b > g + 20) {
                    count++;
                }
            }
        }
        return count;
    }

    private static final class InMemoryBlobStore implements BlobStore {

        private final Map<String, byte[]> stored = new LinkedHashMap<>();

        @Override
        public String store(byte[] content, String sha256) {
            stored.put("blob/" + sha256, content);
            return "blob/" + sha256;
        }
    }
}
