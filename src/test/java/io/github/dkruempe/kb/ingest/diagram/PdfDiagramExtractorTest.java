package io.github.dkruempe.kb.ingest.diagram;

import static org.assertj.core.api.Assertions.assertThat;

import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import org.junit.jupiter.api.Test;

class PdfDiagramExtractorTest {

    @Test
    void storesOnePngAssetPerDetectedDiagram() throws Exception {
        InMemoryBlobStore blobs = new InMemoryBlobStore();

        List<DocumentAsset> assets = new PdfDiagramExtractor(blobs)
                .extract(7L, DiagramPdfFixture.twoPages());

        assertThat(assets).extracting(DocumentAsset::logicalPath)
                .containsExactly("pdf/diagram/page-1/0.png",
                        "pdf/diagram/page-2/0.png", "pdf/diagram/page-2/1.png");
        assertThat(assets).allSatisfy(asset -> {
            assertThat(asset.docId()).isEqualTo(7L);
            assertThat(asset.mime()).isEqualTo("image/png");
            assertThat(asset.size()).isPositive();
            assertThat(asset.blobPath()).isNotBlank();
        });
        assertThat(blobs.stored).hasSize(3);
    }

    @Test
    void emptyBytesYieldNoAssets() throws Exception {
        InMemoryBlobStore blobs = new InMemoryBlobStore();

        List<DocumentAsset> assets = new PdfDiagramExtractor(blobs)
                .extract(4L, new byte[0]);

        assertThat(assets).isEmpty();
        assertThat(blobs.stored).isEmpty();
    }

    @Test
    void capsAtTwelveDiagramsPerPageAndReusesOneBlobForIdenticalRasters() throws Exception {
        InMemoryBlobStore blobs = new InMemoryBlobStore();
        byte[] png = {1, 2, 3};
        PdfDiagramExtractor extractor = extractorWithDiagrams(blobs, png, true, 15);

        List<DocumentAsset> assets = extractor.extract(3L, DiagramPdfFixture.twoPages());

        assertThat(assets).extracting(DocumentAsset::logicalPath)
                .containsExactlyElementsOf(expectedPageOnePaths(12));
        assertThat(blobs.stored).hasSize(1);
        assertThat(assets).extracting(DocumentAsset::blobPath)
                .containsOnly(assets.get(0).blobPath());
    }

    @Test
    void distinctRastersAreStoredSeparatelyUpToThePerPageCap() throws Exception {
        InMemoryBlobStore blobs = new InMemoryBlobStore();
        PdfDiagramExtractor extractor = extractorWithDiagrams(blobs, new byte[] {9}, false, 15);

        List<DocumentAsset> assets = extractor.extract(3L, DiagramPdfFixture.twoPages());

        assertThat(assets).hasSize(12);
        assertThat(blobs.stored).hasSize(12);
    }

    @Test
    void truncatesLongDiagramDescriptionsToTheColumnLimit() throws Exception {
        InMemoryBlobStore blobs = new InMemoryBlobStore();
        String longLine = "x".repeat(PdfDiagramExtractor.MAX_DESCRIPTION_LENGTH + 500);
        VectorDiagram diagram = new VectorDiagram(1,
                new Rectangle2D.Double(80, 100, 300, 100), 0, List.of(longLine), 6);
        VectorDiagramDetector detector = new VectorDiagramDetector() {
            @Override
            public List<VectorDiagram> detect(PDDocument pdf) {
                return List.of(diagram);
            }
        };
        RasterDiagramRenderer renderer = new RasterDiagramRenderer() {
            @Override
            public BufferedImage renderPage(PDDocument pdf, int pageIndex) {
                return new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
            }

            @Override
            public byte[] cropToPng(BufferedImage pageImage, PDPage page,
                    VectorDiagram value) {
                return new byte[] {1};
            }
        };

        List<DocumentAsset> assets = new PdfDiagramExtractor(blobs, detector, renderer)
                .extract(3L, DiagramPdfFixture.twoPages());

        assertThat(assets).singleElement().satisfies(asset -> assertThat(asset.description())
                .hasSize(PdfDiagramExtractor.MAX_DESCRIPTION_LENGTH));
    }

    private static List<String> expectedPageOnePaths(int count) {
        List<String> paths = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            paths.add("pdf/diagram/page-1/" + i + ".png");
        }
        return paths;
    }

    private static PdfDiagramExtractor extractorWithDiagrams(InMemoryBlobStore blobs,
            byte[] png, boolean identical, int count) {
        List<VectorDiagram> diagrams = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            diagrams.add(new VectorDiagram(1,
                    new Rectangle2D.Double(80, 100 + i * 120, 300, 100), i, 6));
        }
        VectorDiagramDetector detector = new VectorDiagramDetector() {
            @Override
            public List<VectorDiagram> detect(PDDocument pdf) {
                return diagrams;
            }
        };
        RasterDiagramRenderer renderer = new RasterDiagramRenderer() {
            @Override
            public BufferedImage renderPage(PDDocument pdf, int pageIndex) {
                return new BufferedImage(8, 8, BufferedImage.TYPE_INT_RGB);
            }

            @Override
            public byte[] cropToPng(BufferedImage pageImage, PDPage page,
                    VectorDiagram diagram) {
                if (identical) {
                    return png.clone();
                }
                return new byte[] {(byte) (png[0] + diagram.ordinal())};
            }
        };
        return new PdfDiagramExtractor(blobs, detector, renderer);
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
