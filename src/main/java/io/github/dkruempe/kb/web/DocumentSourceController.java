package io.github.dkruempe.kb.web;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.ingest.fetch.BlobStore;
import io.github.dkruempe.kb.ingest.fetch.BlobStore.BlobResource;
import io.github.dkruempe.kb.store.DocumentRepository;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.context.request.WebRequest;

/**
 * Read-only ASCII/source viewer for text originals (AsciiDoc, Markdown, plain
 * text). The page shows the exact stored bytes, one list item per line, so a
 * citation can deep-link to {@code #L<n>}. The raw endpoint serves the same
 * bytes as {@code text/plain}; the viewer never renders source as HTML.
 */
@Controller
public class DocumentSourceController {

    private static final long MAX_VIEW_BYTES = 16L * 1024 * 1024;
    private static final Pattern LINE_RANGE = Pattern.compile("L?(\\d+)-L?(\\d+)");
    private static final Pattern SAFE_ETAG = Pattern.compile("[A-Za-z0-9._~-]+");
    private static final String CACHE_CONTROL = "private, max-age=0, must-revalidate";

    private final DocumentRepository documents;
    private final BlobStore blobs;

    public DocumentSourceController(DocumentRepository documents, BlobStore blobs) {
        this.documents = documents;
        this.blobs = blobs;
    }

    @GetMapping(value = "/document/{docId}/source", produces = MediaType.TEXT_HTML_VALUE)
    @ResponseBody
    public ResponseEntity<String> source(
            @PathVariable("docId") String docId,
            @RequestParam(name = "line", required = false) String line,
            @RequestParam(name = "highlight", required = false) String highlight) {
        Optional<DocumentRecord> found = document(docId);
        if (found.isEmpty()) {
            return notFound(docId);
        }
        DocumentRecord document = found.get();
        Optional<byte[]> bytes = textBytes(document);
        if (bytes.isEmpty()) {
            return notFound(docId);
        }
        List<String> lines = lines(bytes.get());
        boolean truncated = lines.size() > DocumentSourceRenderer.MAX_LINES;
        if (truncated) {
            lines = List.copyOf(lines.subList(0, DocumentSourceRenderer.MAX_LINES));
        }
        int requested = parseLine(line, lines.size());
        int[] range = parseRange(highlight, requested, lines.size());
        String html = DocumentSourceRenderer.render(document, lines, range[0], range[1],
                requested, truncated);
        return securityHeaders(ResponseEntity.ok())
                .contentType(MediaType.TEXT_HTML)
                .body(html);
    }

    @GetMapping("/document/{docId}/source/raw")
    public ResponseEntity<Resource> raw(@PathVariable("docId") String docId, WebRequest request) {
        Optional<DocumentRecord> found = document(docId);
        if (found.isEmpty()) {
            return notFoundResource();
        }
        DocumentRecord document = found.get();
        if (!DocumentPageRenderer.hasOriginalText(document) || document.rawPath() == null) {
            return notFoundResource();
        }
        Optional<BlobResource> blob = blobs.find(document.rawPath());
        if (blob.isEmpty()) {
            return notFoundResource();
        }
        String etag = etag(document.contentHash());
        if (etag != null && request.checkNotModified(etag)) {
            return securityHeaders(ResponseEntity.status(HttpStatus.NOT_MODIFIED)).build();
        }
        ResponseEntity.BodyBuilder response = securityHeaders(ResponseEntity.ok())
                .contentType(MediaType.parseMediaType("text/plain;charset=UTF-8"))
                .contentLength(blob.get().size())
                .header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.inline()
                        .filename("document-" + document.id() + ".txt").build().toString());
        if (etag != null) {
            response.eTag(etag);
        }
        return response.body(new FileSystemResource(blob.get().path()));
    }

    private Optional<DocumentRecord> document(String docId) {
        Long id = parseId(docId);
        if (id == null) {
            return Optional.empty();
        }
        Optional<DocumentRecord> found = documents.findById(id);
        if (found.isEmpty() || !DocumentPageRenderer.hasOriginalText(found.get())) {
            return Optional.empty();
        }
        return found;
    }

    private Optional<byte[]> textBytes(DocumentRecord document) {
        if (document.rawPath() == null || document.rawPath().isBlank()) {
            return Optional.empty();
        }
        Optional<BlobResource> blob = blobs.find(document.rawPath());
        if (blob.isEmpty() || blob.get().size() > MAX_VIEW_BYTES) {
            return Optional.empty();
        }
        try {
            return Optional.of(Files.readAllBytes(blob.get().path()));
        } catch (IOException e) {
            return Optional.empty();
        }
    }

    private static List<String> lines(byte[] bytes) {
        String text = new String(bytes, StandardCharsets.UTF_8).replace("\r\n", "\n")
                .replace('\r', '\n');
        if (text.endsWith("\n")) {
            text = text.substring(0, text.length() - 1);
        }
        if (text.isEmpty()) {
            return List.of();
        }
        return new ArrayList<>(List.of(text.split("\n", -1)));
    }

    private static int parseLine(String raw, int lineCount) {
        if (raw == null || raw.isBlank()) {
            return 1;
        }
        try {
            int line = Integer.parseInt(raw.strip());
            return Math.max(1, Math.min(Math.max(1, lineCount), line));
        } catch (NumberFormatException e) {
            return 1;
        }
    }

    private static int[] parseRange(String raw, int requested, int lineCount) {
        if (raw == null || raw.isBlank()) {
            return new int[] {requested, requested};
        }
        Matcher matcher = LINE_RANGE.matcher(raw.strip());
        if (!matcher.matches()) {
            return new int[] {requested, requested};
        }
        try {
            int start = Math.max(1, Math.min(Math.max(1, lineCount),
                    Integer.parseInt(matcher.group(1))));
            int end = Math.max(start, Math.min(Math.max(1, lineCount),
                    Integer.parseInt(matcher.group(2))));
            return new int[] {start, end};
        } catch (NumberFormatException e) {
            return new int[] {requested, requested};
        }
    }

    private static ResponseEntity.BodyBuilder securityHeaders(ResponseEntity.BodyBuilder builder) {
        return builder.header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
                .header("X-Content-Type-Options", "nosniff")
                .header("Cross-Origin-Resource-Policy", "same-origin");
    }

    private static ResponseEntity<String> notFound(String docId) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .contentType(MediaType.TEXT_HTML)
                .body(DocumentPageRenderer.renderNotFound(docId));
    }

    private static ResponseEntity<Resource> notFoundResource() {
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

    private static String etag(String contentHash) {
        if (contentHash == null) {
            return null;
        }
        String candidate = contentHash.strip();
        return SAFE_ETAG.matcher(candidate).matches() ? "\"" + candidate + "\"" : null;
    }
}
