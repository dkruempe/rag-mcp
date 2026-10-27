package org.example.kb.web;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Optional;
import java.util.regex.Pattern;

import org.example.kb.domain.DocumentRecord;
import org.example.kb.ingest.fetch.BlobStore;
import org.example.kb.ingest.fetch.BlobStore.BlobResource;
import org.example.kb.store.DocumentRepository;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.context.request.WebRequest;

/**
 * Serves the stored original bytes for a document. The document lookup only
 * touches the document row, so this endpoint never loads sections or chunks.
 */
@Controller
public class DocumentPdfController {

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);
    private static final String CACHE_CONTROL = "private, max-age=0, must-revalidate";
    private static final Pattern SAFE_ETAG = Pattern.compile("[A-Za-z0-9._~-]+");

    private final DocumentRepository documents;
    private final BlobStore blobs;

    public DocumentPdfController(DocumentRepository documents, BlobStore blobs) {
        this.documents = documents;
        this.blobs = blobs;
    }

    @GetMapping(value = "/document/{docId}/pdf", produces = MediaType.APPLICATION_PDF_VALUE)
    public ResponseEntity<Resource> pdf(@PathVariable("docId") String docId, WebRequest request) {
        Long id = parseId(docId);
        if (id == null) {
            return notFound();
        }
        Optional<DocumentRecord> found = documents.findById(id);
        if (found.isEmpty()) {
            return notFound();
        }
        DocumentRecord document = found.get();
        if (document.rawPath() == null || document.rawPath().isBlank()) {
            return notFound();
        }
        Optional<BlobResource> blob = blobs.find(document.rawPath());
        if (blob.isEmpty() || !isPdf(blob.get())) {
            return notFound();
        }

        String etag = etag(document.contentHash());
        if (etag != null && request.checkNotModified(etag)) {
            return withSecurityHeaders(ResponseEntity.status(HttpStatus.NOT_MODIFIED)).build();
        }

        ResponseEntity.BodyBuilder response = withSecurityHeaders(ResponseEntity.ok())
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(blob.get().size())
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(id));
        if (etag != null) {
            response.eTag(etag);
        }
        return response.body(new FileSystemResource(blob.get().path()));
    }

    private static ResponseEntity.BodyBuilder withSecurityHeaders(ResponseEntity.BodyBuilder builder) {
        return builder
                .header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
                .header("X-Content-Type-Options", "nosniff")
                .header("Cross-Origin-Resource-Policy", "same-origin")
                .header("X-Frame-Options", "SAMEORIGIN");
    }

    private static ResponseEntity<Resource> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    private static String contentDisposition(long id) {
        return ContentDisposition.inline()
                .filename("document-" + id + ".pdf")
                .build()
                .toString();
    }

    /**
     * The content hash is normally a hex digest. Only advertise it as an ETag
     * when it is visibly safe, so a malformed database value cannot inject
     * header content.
     */
    private static String etag(String contentHash) {
        if (contentHash == null) {
            return null;
        }
        String candidate = contentHash.strip();
        return SAFE_ETAG.matcher(candidate).matches() ? "\"" + candidate + "\"" : null;
    }

    private static boolean isPdf(BlobResource blob) {
        try (InputStream input = Files.newInputStream(blob.path())) {
            return Arrays.equals(input.readNBytes(PDF_MAGIC.length), PDF_MAGIC);
        } catch (IOException e) {
            return false;
        }
    }

    private static Long parseId(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long id = Long.parseLong(raw.strip());
            return id > 0 ? id : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
