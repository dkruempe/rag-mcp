package io.github.dkruempe.kb.ingest.diagram;

import java.awt.image.BufferedImage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.util.Hashes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

/**
 * Detects vector diagrams in a PDF and stores one 300 DPI PNG per diagram in
 * the blob store and {@code document_asset}.
 *
 * <p>Extraction is presentation-only: it never changes the parsed text, the
 * chunk text, the content hash or the Lucene documents. Logical paths are
 * {@code pdf/diagram/page-<n>/<ordinal>.png}; the original PDF stays the source
 * of truth. A broken page, an oversized image or a blob failure skips that
 * diagram instead of failing the document.</p>
 */
@Service
public class PdfDiagramExtractor {

    private static final Logger log = LoggerFactory.getLogger(PdfDiagramExtractor.class);

    /** Never render more than this many diagrams from one page. */
    static final int MAX_DIAGRAMS_PER_PAGE = 12;

    /** Per-encoded-image cap. */
    static final long MAX_IMAGE_BYTES = 4L * 1024 * 1024;

    /** Per-document budget for diagram rasters. */
    static final long MAX_DOCUMENT_BYTES = 512L * 1024 * 1024;

    static final String LOGICAL_PREFIX = "pdf/diagram/page-";

    /** Matches {@code document_asset.description}; long screenshots get cut. */
    static final int MAX_DESCRIPTION_LENGTH = 4000;

    private final BlobStore blobs;
    private final VectorDiagramDetector detector;
    private final RasterDiagramRenderer renderer;

    @Autowired
    public PdfDiagramExtractor(BlobStore blobs) {
        this(blobs, new VectorDiagramDetector(), new RasterDiagramRenderer());
    }

    PdfDiagramExtractor(BlobStore blobs, VectorDiagramDetector detector,
            RasterDiagramRenderer renderer) {
        this.blobs = blobs;
        this.detector = detector;
        this.renderer = renderer;
    }

    /**
     * Detects and stores diagram assets for one PDF.
     *
     * @param docId    owning document row, used for the asset rows
     * @param pdfBytes original PDF bytes
     * @return assets in page and ordinal order
     * @throws IOException when the PDF cannot be opened at all
     */
    public List<DocumentAsset> extract(long docId, byte[] pdfBytes) throws IOException {
        if (docId <= 0 || pdfBytes == null || pdfBytes.length == 0) {
            return List.of();
        }
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            List<VectorDiagram> diagrams = detector.detect(pdf);
            if (diagrams.isEmpty()) {
                return List.of();
            }

            Map<Integer, List<VectorDiagram>> byPage = new LinkedHashMap<>();
            for (VectorDiagram diagram : diagrams) {
                byPage.computeIfAbsent(diagram.page(), key -> new ArrayList<>()).add(diagram);
            }

            List<DocumentAsset> assets = new ArrayList<>();
            Map<String, String> blobPathByHash = new HashMap<>();
            long totalBytes = 0;
            for (Map.Entry<Integer, List<VectorDiagram>> entry : byPage.entrySet()) {
                int pageNumber = entry.getKey();
                PDPage page;
                BufferedImage pageImage;
                try {
                    page = pdf.getPage(pageNumber - 1);
                    pageImage = renderer.renderPage(pdf, pageNumber - 1);
                } catch (IOException | RuntimeException e) {
                    log.debug("Skipping diagrams on PDF page {}: {}", pageNumber,
                            e.getClass().getSimpleName());
                    continue;
                }

                int acceptedOnPage = 0;
                for (VectorDiagram diagram : entry.getValue()) {
                    if (acceptedOnPage >= MAX_DIAGRAMS_PER_PAGE) {
                        break;
                    }
                    byte[] png;
                    try {
                        png = renderer.cropToPng(pageImage, page, diagram);
                    } catch (IOException | RuntimeException e) {
                        log.debug("Skipping diagram {} on PDF page {}: {}", diagram.ordinal(),
                                pageNumber, e.getClass().getSimpleName());
                        continue;
                    }
                    if (png.length == 0 || png.length > MAX_IMAGE_BYTES) {
                        continue;
                    }
                    String hash = Hashes.sha256Hex(png);
                    String blobPath = blobPathByHash.get(hash);
                    if (blobPath == null) {
                        if (totalBytes + png.length > MAX_DOCUMENT_BYTES) {
                            continue;
                        }
                        try {
                            blobPath = blobs.store(png, hash);
                        } catch (IOException | RuntimeException e) {
                            log.debug("Cannot store diagram {} on PDF page {}: {}",
                                    diagram.ordinal(), pageNumber, e.getClass().getSimpleName());
                            continue;
                        }
                        blobPathByHash.put(hash, blobPath);
                        totalBytes += png.length;
                    }
                    String logicalPath = logicalPath(pageNumber, diagram.ordinal());
                    assets.add(new DocumentAsset(docId, logicalPath, blobPath, "image/png",
                            png.length, description(diagram)));
                    acceptedOnPage++;
                }
            }
            return List.copyOf(assets);
        }
    }

    /** Token lines are matching hints only; they never exceed the DB column. */
    static String description(VectorDiagram diagram) {
        String text = String.join("\n", diagram.textLines());
        return text.length() <= MAX_DESCRIPTION_LENGTH
                ? text
                : text.substring(0, MAX_DESCRIPTION_LENGTH);
    }

    /** Logical path for a diagram raster, shared with the reader. */
    public static String logicalPath(int page, int ordinal) {
        return LOGICAL_PREFIX + page + "/" + ordinal + ".png";
    }
}
