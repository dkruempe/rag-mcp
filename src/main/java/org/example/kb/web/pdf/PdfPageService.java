package org.example.kb.web.pdf;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.ingest.fetch.BlobStore;
import org.example.kb.ingest.fetch.BlobStore.BlobResource;
import org.example.kb.store.DocumentRepository;
import org.springframework.stereotype.Service;

/**
 * Extracts a single physical page from the stored original PDF.
 *
 * <p>The full document is opened per request with PDFBox, but only the
 * extracted page is saved into memory. Both the page count and the rendered
 * page bytes are cached: the page count by content hash (or raw path) and the
 * bytes in a small bounded LRU, so scrolling through one document does not
 * re-parse the same pages. The multi-page {@link PDDocument} is never cached.
 * Cache entries are immutable, so concurrent requests can share them safely.</p>
 */
@Service
public class PdfPageService {

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final Pattern SAFE_ETAG = Pattern.compile("[A-Za-z0-9._~-]+");
    private static final int PAGE_COUNT_CACHE_LIMIT = 256;
    private static final int PAGE_CACHE_CAPACITY = 32;

    private final DocumentRepository documents;
    private final BlobStore blobs;
    private final Map<String, Integer> pageCounts = new ConcurrentHashMap<>();
    private final PageCache pages = new PageCache(PAGE_CACHE_CAPACITY);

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

    private static byte[] extract(PDDocument source, int page) throws IOException {
        try (PDDocument singlePage = new PDDocument();
                ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            singlePage.importPage(source.getPage(page - 1));
            singlePage.save(out);
            return out.toByteArray();
        }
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
        if (contentHash == null) {
            return null;
        }
        String candidate = contentHash.strip();
        if (!SAFE_ETAG.matcher(candidate).matches()) {
            return null;
        }
        return "\"" + candidate + "-p" + page + "\"";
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

    /** One extracted page and the metadata needed to serve it. */
    public record PagePdf(byte[] bytes, int page, int pageCount, String etag) {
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
}
