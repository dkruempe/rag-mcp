package io.github.dkruempe.kb.ingest.present;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.cos.COSDictionary;
import org.apache.pdfbox.cos.COSName;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDResources;
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject;
import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.util.Hashes;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Extracts raster images from the pages of a PDF and stores them as document
 * assets. Extraction is presentation-only: it never changes the parsed text,
 * the chunk text, the content hash or the Lucene documents.
 *
 * <p>Only images smaller than the caps below are kept. Masks and soft masks
 * are skipped because they are not standalone figures. Images are written as
 * PNG, or as JPEG when the embedded stream already is JPEG, and deduplicated
 * by the SHA-256 of the encoded bytes. The logical asset path encodes the
 * physical page and the image ordinal on that page, for example
 * {@code pdf/page-12/image-0.png}.</p>
 */
@Service
public class PdfImageExtractor {

    private static final Logger log = LoggerFactory.getLogger(PdfImageExtractor.class);

    /** Ignore icons, rules and bullet glyphs. */
    static final int MIN_DIMENSION = 32;

    /** Do not decode very large scans into a full {@link BufferedImage}. */
    static final long MAX_PIXELS = 16_000_000L;

    /** Per-encoded-image cap; matches the source-asset cap. */
    static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;

    /** Per-document budget so a single scan cannot fill the blob store. */
    static final long MAX_DOCUMENT_BYTES = 50L * 1024 * 1024;

    static final int MAX_IMAGES_PER_PAGE = 12;

    static final int MAX_IMAGES_PER_DOCUMENT = 200;

    private final BlobStore blobs;

    public PdfImageExtractor(BlobStore blobs) {
        this.blobs = blobs;
    }

    /**
     * Extracts and stores the raster images of one PDF.
     *
     * @param docId    owning document row, used for the asset rows
     * @param pdfBytes original PDF bytes
     * @return assets in page order, deduplicated by encoded content
     * @throws IOException when the PDF cannot be opened or a blob write fails
     */
    public List<DocumentAsset> extract(long docId, byte[] pdfBytes) throws IOException {
        if (docId <= 0 || pdfBytes == null || pdfBytes.length == 0) {
            return List.of();
        }
        List<DocumentAsset> assets = new ArrayList<>();
        Set<String> seenHashes = new HashSet<>();
        long totalBytes = 0;
        try (PDDocument pdf = Loader.loadPDF(pdfBytes)) {
            int pages = pdf.getNumberOfPages();
            for (int pageIndex = 0; pageIndex < pages; pageIndex++) {
                if (assets.size() >= MAX_IMAGES_PER_DOCUMENT) {
                    break;
                }
                PDPage page = pdf.getPage(pageIndex);
                List<PDImageXObject> images = images(page.getResources());
                if (images.isEmpty()) {
                    continue;
                }
                Set<COSDictionary> masks = masks(images);
                int pageNumber = pageIndex + 1;
                int ordinal = 0;
                int acceptedOnPage = 0;
                for (PDImageXObject image : images) {
                    if (assets.size() >= MAX_IMAGES_PER_DOCUMENT
                            || acceptedOnPage >= MAX_IMAGES_PER_PAGE) {
                        break;
                    }
                    if (image == null || image.isStencil() || masks.contains(image.getCOSObject())) {
                        continue;
                    }
                    int width = image.getWidth();
                    int height = image.getHeight();
                    if (width < MIN_DIMENSION || height < MIN_DIMENSION
                            || (long) width * height > MAX_PIXELS) {
                        continue;
                    }
                    byte[] encoded;
                    try {
                        encoded = encode(image);
                    } catch (IOException | RuntimeException e) {
                        log.debug("Skipping unreadable PDF image on page {}: {}", pageNumber,
                                e.getClass().getSimpleName());
                        continue;
                    }
                    if (encoded.length == 0 || encoded.length > MAX_IMAGE_BYTES
                            || totalBytes + encoded.length > MAX_DOCUMENT_BYTES) {
                        continue;
                    }
                    String hash = Hashes.sha256Hex(encoded);
                    if (!seenHashes.add(hash)) {
                        continue;
                    }
                    String extension = extension(image);
                    String mime = "jpg".equals(extension) ? "image/jpeg" : "image/png";
                    String logicalPath = "pdf/page-" + pageNumber + "/image-" + ordinal + "."
                            + extension;
                    String blobPath = blobs.store(encoded, hash);
                    assets.add(new DocumentAsset(docId, logicalPath, blobPath, mime,
                            encoded.length));
                    totalBytes += encoded.length;
                    ordinal++;
                    acceptedOnPage++;
                }
            }
        }
        return assets;
    }

    private static List<PDImageXObject> images(PDResources resources) {
        if (resources == null) {
            return List.of();
        }
        List<PDImageXObject> images = new ArrayList<>();
        for (COSName name : resources.getXObjectNames()) {
            if (!resources.isImageXObject(name)) {
                continue;
            }
            try {
                PDImageXObject image = (PDImageXObject) resources.getXObject(name);
                if (image != null) {
                    images.add(image);
                }
            } catch (IOException | RuntimeException e) {
                log.debug("Skipping unreadable PDF XObject {}: {}", name.getName(),
                        e.getClass().getSimpleName());
            }
        }
        return images;
    }

    /**
     * Collects the /Mask and /SMask images referenced by the page images so
     * they are not emitted as figures of their own.
     */
    private static Set<COSDictionary> masks(List<PDImageXObject> images) {
        Set<COSDictionary> masks = Collections.newSetFromMap(new IdentityHashMap<>());
        for (PDImageXObject image : images) {
            try {
                PDImageXObject mask = image.getMask();
                if (mask != null) {
                    masks.add(mask.getCOSObject());
                }
            } catch (IOException | RuntimeException ignored) {
                // A broken mask reference must not hide the visible image.
            }
            try {
                PDImageXObject softMask = image.getSoftMask();
                if (softMask != null) {
                    masks.add(softMask.getCOSObject());
                }
            } catch (IOException | RuntimeException ignored) {
                // A broken soft mask reference must not hide the visible image.
            }
        }
        return masks;
    }

    private static byte[] encode(PDImageXObject image) throws IOException {
        BufferedImage rendered = image.getImage();
        if (rendered == null) {
            return new byte[0];
        }
        String format = extension(image);
        BufferedImage target = rendered;
        if ("jpg".equals(format) && rendered.getColorModel().hasAlpha()) {
            target = new BufferedImage(rendered.getWidth(), rendered.getHeight(),
                    BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics = target.createGraphics();
            try {
                graphics.setColor(Color.WHITE);
                graphics.fillRect(0, 0, target.getWidth(), target.getHeight());
                graphics.drawImage(rendered, 0, 0, null);
            } finally {
                graphics.dispose();
            }
        }
        ByteArrayOutputStream output = new ByteArrayOutputStream();
        if (!ImageIO.write(target, format, output)) {
            return new byte[0];
        }
        return output.toByteArray();
    }

    /** PNG unless the embedded stream is already JPEG. */
    private static String extension(PDImageXObject image) {
        String suffix = image.getSuffix();
        if (suffix != null) {
            String normalized = suffix.toLowerCase(Locale.ROOT);
            if ("jpg".equals(normalized) || "jpeg".equals(normalized)) {
                return "jpg";
            }
        }
        return "png";
    }
}
