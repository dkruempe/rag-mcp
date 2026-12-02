package io.github.dkruempe.kb.web;

import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.fetch.BlobStore.BlobResource;
import io.github.dkruempe.kb.store.DocumentAssetRepository;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.context.request.WebRequest;

/**
 * Serves images captured at ingest time. The request path is only a lookup key
 * in {@code document_asset}; it is never resolved against the filesystem.
 */
@Controller
public class DocumentAssetController {

    private static final Pattern SAFE_ETAG = Pattern.compile("[A-Za-z0-9._~-]+");
    private static final Set<String> SAFE_IMAGE_MIME = Set.of(
            "image/png", "image/jpeg", "image/gif", "image/webp");
    private static final String CACHE_CONTROL = "private, max-age=3600, must-revalidate";

    private final DocumentAssetRepository assets;
    private final BlobStore blobs;

    public DocumentAssetController(DocumentAssetRepository assets, BlobStore blobs) {
        this.assets = assets;
        this.blobs = blobs;
    }

    @GetMapping("/document/{docId}/asset")
    public ResponseEntity<Resource> asset(@PathVariable("docId") String docId,
            @RequestParam(name = "path", required = false) String path, WebRequest request) {
        Long id = parseId(docId);
        if (id == null || path == null || path.isBlank()) {
            return notFound();
        }
        Optional<DocumentAsset> found = assets.find(id, path.strip());
        if (found.isEmpty()) {
            return notFound();
        }
        DocumentAsset asset = found.get();
        String mime = asset.mime() == null ? "" : asset.mime().strip().toLowerCase();
        if (!SAFE_IMAGE_MIME.contains(mime)) {
            return notFound();
        }
        Optional<BlobResource> blob = blobs.find(asset.blobPath());
        if (blob.isEmpty()) {
            return notFound();
        }
        String etag = etag(asset.blobPath());
        if (etag != null && request.checkNotModified(etag)) {
            return headers(ResponseEntity.status(HttpStatus.NOT_MODIFIED)).build();
        }
        ResponseEntity.BodyBuilder response = headers(ResponseEntity.ok())
                .contentType(mediaType(asset.mime()))
                .contentLength(blob.get().size());
        if (etag != null) {
            response.eTag(etag);
        }
        return response.body(new FileSystemResource(blob.get().path()));
    }

    private static MediaType mediaType(String raw) {
        try {
            return MediaType.parseMediaType(raw);
        } catch (RuntimeException e) {
            return MediaType.APPLICATION_OCTET_STREAM;
        }
    }

    private static ResponseEntity.BodyBuilder headers(ResponseEntity.BodyBuilder builder) {
        return builder.header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
                .header("X-Content-Type-Options", "nosniff")
                .header("Cross-Origin-Resource-Policy", "same-origin");
    }

    private static ResponseEntity<Resource> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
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

    private static String etag(String blobPath) {
        if (blobPath == null) {
            return null;
        }
        String token = blobPath.replace('/', '-').replace("..", "");
        return SAFE_ETAG.matcher(token).matches() ? "\"" + token + "\"" : null;
    }
}
