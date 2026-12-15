package io.github.dkruempe.kb.web.pdf;

import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import javax.imageio.ImageIO;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.parse.PdfOutlineParser;
import io.github.dkruempe.kb.ingest.fetch.BlobStore.BlobResource;
import io.github.dkruempe.kb.store.DocumentRepository;
import org.springframework.stereotype.Service;

/**
 * Extracts a single physical page from the stored original PDF.
 *
 * <p>The full document is opened per request with PDFBox, but only the
 * extracted page is saved into memory. Both the page count and the rendered
 * page bytes are cached: the page count by content hash (or raw path), the
 * extracted PDF bytes and the rendered PNG images in small bounded LRUs, so
 * scrolling through one document does not re-parse the same pages. The
 * multi-page {@link PDDocument} is never cached. Cache entries are immutable,
 * so concurrent requests can share them safely.</p>
 */
@Service
public class PdfPageService {

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final Pattern SAFE_ETAG = Pattern.compile("[A-Za-z0-9._~-]+");
    private static final int PAGE_COUNT_CACHE_LIMIT = 256;
    private static final int PAGE_CACHE_CAPACITY = 32;
    private static final int IMAGE_CACHE_CAPACITY = 16;
    private static final int OUTLINE_CACHE_LIMIT = 64;

    /** Smallest served page image width in pixels. */
    public static final int MIN_IMAGE_WIDTH = 480;
    /** Largest served page image width in pixels. */
    public static final int MAX_IMAGE_WIDTH = 2400;
    /** Width used by the viewer when the caller does not ask for one. */
    public static final int DEFAULT_IMAGE_WIDTH = 1600;

    private final DocumentRepository documents;
    private final BlobStore blobs;
    private final Map<String, Integer> pageCounts = new ConcurrentHashMap<>();
    private final Map<String, Outline> outlines = new ConcurrentHashMap<>();
    private final PageCache pages = new PageCache(PAGE_CACHE_CAPACITY);
    private final ImageCache images = new ImageCache(IMAGE_CACHE_CAPACITY);

    public PdfPageService(DocumentRepository documents, BlobStore blobs) {
        this.documents = documents;
        this.blobs = blobs;
    }

    /**
     * Renders one physical page, counting from 1.
     *
     * @throws PdfPageNotFoundException when the document, blob, PDF or page
     *         does not exist or the blob is not a readable PDF
     */
    public PagePdf page(long documentId, int page) {
        if (page < 1) {
            throw new PdfPageNotFoundException();
        }
        DocumentRecord document = documents.findById(documentId)
                .orElseThrow(PdfPageNotFoundException::new);
        String rawPath = document.rawPath();
        if (rawPath == null || rawPath.isBlank()) {
            throw new PdfPageNotFoundException();
        }

        String identity = identity(document, rawPath);
        PagePdf cached = pages.get(identity, page);
        if (cached != null) {
            return cached;
        }

        Integer knownPageCount = pageCounts.get(identity);
        if (knownPageCount != null && page > knownPageCount) {
            throw new PdfPageNotFoundException();
        }

        BlobResource blob = blobs.find(rawPath)
                .orElseThrow(PdfPageNotFoundException::new);
        if (!isPdf(blob)) {
            throw new PdfPageNotFoundException();
        }

        try (PDDocument source = Loader.loadPDF(blob.path().toFile())) {
            int pageCount = source.getNumberOfPages();
            rememberPageCount(identity, pageCount);
            if (page > pageCount) {
                throw new PdfPageNotFoundException();
            }
            byte[] bytes = extract(source, page);
            PagePdf result = new PagePdf(bytes, page, pageCount, etag(document.contentHash(), page));
            pages.put(identity, page, result);
            return result;
        } catch (IOException e) {
            throw new PdfPageNotFoundException();
        }
    }


    /**
     * Returns the page count of the stored PDF, or {@code null} when the
     * document has no readable PDF original. The value is cached by content
     * hash; the full document is never cached.
     */
    public Integer pageCount(long documentId) {
        DocumentRecord document = documents.findById(documentId).orElse(null);
        if (document == null || document.rawPath() == null || document.rawPath().isBlank()) {
            return null;
        }
        String identity = identity(document, document.rawPath());
        Integer known = pageCounts.get(identity);
        if (known != null) {
            return known;
        }
        BlobResource blob = blobs.find(document.rawPath()).orElse(null);
        if (blob == null || !isPdf(blob)) {
            return null;
        }
        try (PDDocument source = Loader.loadPDF(blob.path().toFile())) {
            int count = source.getNumberOfPages();
            rememberPageCount(identity, count);
            return count;
        } catch (IOException e) {
            return null;
        }
    }

    /**
     * Bookmarks from the original PDF, independent of the chunks stored at
     * ingest time. Existing documents whose sections were ingested before the
     * outline resolver learned named destinations still get navigation.
     */
    public Outline outline(long documentId) {
        DocumentRecord document = documents.findById(documentId)
                .orElseThrow(PdfPageNotFoundException::new);
        String rawPath = document.rawPath();
        if (rawPath == null || rawPath.isBlank()) {
            throw new PdfPageNotFoundException();
        }
        String identity = identity(document, rawPath);
        Outline cached = outlines.get(identity);
        if (cached != null) {
            return cached;
        }
        BlobResource blob = blobs.find(rawPath).orElseThrow(PdfPageNotFoundException::new);
        if (!isPdf(blob)) {
            throw new PdfPageNotFoundException();
        }
        try (PDDocument source = Loader.loadPDF(blob.path().toFile())) {
            int pageCount = source.getNumberOfPages();
            rememberPageCount(identity, pageCount);
            List<PdfOutlineParser.OutlineEntry> entries = PdfOutlineParser.readEntries(source);
            Outline outline = new Outline(pageCount, List.copyOf(entries));
            if (outlines.size() >= OUTLINE_CACHE_LIMIT) {
                outlines.clear();
            }
            outlines.put(identity, outline);
            return outline;
        } catch (IOException e) {
            throw new PdfPageNotFoundException();
        }
    }

    private static byte[] extract(PDDocument source, int page) throws IOException {
        try (PDDocument singlePage = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            singlePage.importPage(source.getPage(page - 1));
            singlePage.save(out);
            return out.toByteArray();
        }
    }

    /**
     * Renders one physical page to a PNG at (approximately) the requested
     * pixel width, counting pages from 1.
     *
     * <p>The width is clamped to {@value #MIN_IMAGE_WIDTH}..{@value #MAX_IMAGE_WIDTH}
     * pixels. The PDFBox {@link PDDocument} is opened per call and never cached;
     * only the finished PNG bytes are kept in a small bounded LRU.</p>
     *
     * @param documentId stored document id
     * @param page       1-based page number
     * @param width      requested image width in pixels; clamped to the
     *                   supported range
     * @return PNG bytes plus the metadata needed to serve them
     * @throws PdfPageNotFoundException when the document, blob, PDF or page
     *         does not exist or the blob is not a readable PDF
     */
    public PageImage image(long documentId, int page, int width) {
        if (page < 1) {
            throw new PdfPageNotFoundException();
        }
        int targetWidth = clampImageWidth(width);
        DocumentRecord document = documents.findById(documentId)
                .orElseThrow(PdfPageNotFoundException::new);
        String rawPath = document.rawPath();
        if (rawPath == null || rawPath.isBlank()) {
            throw new PdfPageNotFoundException();
        }

        String identity = identity(document, rawPath);
        PageImage cached = images.get(identity, page, targetWidth);
        if (cached != null) {
            return cached;
        }

        Integer knownPageCount = pageCounts.get(identity);
        if (knownPageCount != null && page > knownPageCount) {
            throw new PdfPageNotFoundException();
        }

        BlobResource blob = blobs.find(rawPath)
                .orElseThrow(PdfPageNotFoundException::new);
        if (!isPdf(blob)) {
            throw new PdfPageNotFoundException();
        }

        try (PDDocument source = Loader.loadPDF(blob.path().toFile())) {
            int pageCount = source.getNumberOfPages();
            rememberPageCount(identity, pageCount);
            if (page > pageCount) {
                throw new PdfPageNotFoundException();
            }
            byte[] bytes = renderPng(source, page, targetWidth);
            PageImage result = new PageImage(bytes, page, pageCount, targetWidth,
                    imageEtag(document.contentHash(), page, targetWidth));
            images.put(identity, page, targetWidth, result);
            return result;
        } catch (IOException e) {
            throw new PdfPageNotFoundException();
        }
    }

    private static byte[] renderPng(PDDocument source, int page, int width) throws IOException {
        PDFRenderer renderer = new PDFRenderer(source);
        PDPage sourcePage = source.getPage(page - 1);

        // Render close to the target width, then scale the last pixel or two
        // away so callers can rely on an exact width. Rotated pages swap the
        // physical width and height.
        PDRectangle box = sourcePage.getCropBox();
        boolean rotated = sourcePage.getRotation() % 180 != 0;
        float pointsWidth = rotated ? box.getHeight() : box.getWidth();
        float dpi = pointsWidth > 0
                ? (width * 72f) / pointsWidth
                : 150f;
        dpi = Math.max(72f, Math.min(600f, dpi));

        BufferedImage rendered = renderer.renderImageWithDPI(page - 1, dpi, ImageType.RGB);
        BufferedImage sized = exactWidth(rendered, width);

        try (ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            ImageIO.write(sized, "png", out);
            return out.toByteArray();
        }
    }

    private static BufferedImage exactWidth(BufferedImage source, int width) {
        if (source.getWidth() == width) {
            return source;
        }
        int height = Math.max(1, Math.round(source.getHeight() * (width / (float) source.getWidth())));
        BufferedImage scaled = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
        Graphics2D graphics = scaled.createGraphics();
        try {
            graphics.setColor(Color.WHITE);
            graphics.fillRect(0, 0, width, height);
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,
                    RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            graphics.drawImage(source, 0, 0, width, height, null);
        } finally {
            graphics.dispose();
        }
        return scaled;
    }

    /** Clamps a requested image width into the supported range. */
    static int clampImageWidth(int width) {
        return Math.max(MIN_IMAGE_WIDTH, Math.min(MAX_IMAGE_WIDTH, width));
    }

    private void rememberPageCount(String identity, int pageCount) {
        // The map is tiny and this is only a cache; clearing on overflow keeps
        // it bounded without another dependency.
        if (pageCounts.size() >= PAGE_COUNT_CACHE_LIMIT) {
            pageCounts.clear();
        }
        pageCounts.put(identity, pageCount);
    }

    /**
     * Content-addressed documents are identified by their hash. Without a
     * hash the stored path is the only stable identity available.
     */
    private static String identity(DocumentRecord document, String rawPath) {
        String hash = document.contentHash();
        return hash == null || hash.isBlank() ? rawPath.strip() : hash.strip();
    }

    /**
     * The content hash is normally a hex digest. Only advertise it as an ETag
     * when it is visibly safe, so a malformed database value cannot inject
     * header content.
     */
    static String etag(String contentHash, int page) {
        return safeEtag(contentHash, "-p" + page);
    }

    /**
     * Image ETags additionally carry the rendered width, because the same
     * page at another width has different bytes.
     */
    static String imageEtag(String contentHash, int page, int width) {
        return safeEtag(contentHash, "-p" + page + "-w" + width);
    }

    private static String safeEtag(String contentHash, String suffix) {
        if (contentHash == null) {
            return null;
        }
        String candidate = contentHash.strip();
        if (!SAFE_ETAG.matcher(candidate).matches()) {
            return null;
        }
        return "\"" + candidate + suffix + "\"";
    }

    private static boolean isPdf(BlobResource blob) {
        try (InputStream input = Files.newInputStream(blob.path())) {
            return Arrays.equals(input.readNBytes(PDF_MAGIC.length), PDF_MAGIC);
        } catch (IOException e) {
            return false;
        }
    }

    /** Number of rendered pages currently cached, exposed for tests. */
    int cachedPageCount() {
        return pages.size();
    }

    /** Number of rendered PNG images currently cached, exposed for tests. */
    int cachedImageCount() {
        return images.size();
    }

    /** Page count plus the source PDF's own bookmarks, in document order. */
    public record Outline(int pageCount, List<PdfOutlineParser.OutlineEntry> entries) {
    }

    /** One extracted page and the metadata needed to serve it. */
    public record PagePdf(byte[] bytes, int page, int pageCount, String etag) {
    }

    /** One rendered PNG page image and the metadata needed to serve it. */
    public record PageImage(byte[] bytes, int page, int pageCount, int width, String etag) {
    }

    /** Signals a document/page that cannot be served as a PDF page. */
    public static class PdfPageNotFoundException extends RuntimeException {
        public PdfPageNotFoundException() {
            super("PDF page not found");
        }
    }

    /**
     * Access-ordered bounded map. Synchronizing the few map operations is
     * enough because rendering happens outside the lock.
     */
    private static final class PageCache {

        private final int capacity;
        private final Map<String, PagePdf> entries;

        PageCache(int capacity) {
            this.capacity = Math.max(1, capacity);
            this.entries = new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PagePdf> eldest) {
                    return size() > PageCache.this.capacity;
                }
            };
        }

        synchronized PagePdf get(String identity, int page) {
            return entries.get(key(identity, page));
        }

        synchronized void put(String identity, int page, PagePdf pdf) {
            entries.put(key(identity, page), pdf);
        }

        synchronized int size() {
            return entries.size();
        }

        private static String key(String identity, int page) {
            return identity + "#" + page;
        }
    }

    /**
     * Bounded access-ordered cache for rendered PNGs. Keyed by identity, page
     * and width, because a wider render is a different byte stream.
     */
    private static final class ImageCache {

        private final int capacity;
        private final Map<String, PageImage> entries;

        ImageCache(int capacity) {
            this.capacity = Math.max(1, capacity);
            this.entries = new LinkedHashMap<>(16, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, PageImage> eldest) {
                    return size() > ImageCache.this.capacity;
                }
            };
        }

        synchronized PageImage get(String identity, int page, int width) {
            return entries.get(key(identity, page, width));
        }

        synchronized void put(String identity, int page, int width, PageImage image) {
            entries.put(key(identity, page, width), image);
        }

        synchronized int size() {
            return entries.size();
        }

        private static String key(String identity, int page, int width) {
            return identity + "#" + page + "@" + width;
        }
    }
}
