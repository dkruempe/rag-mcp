package io.github.dkruempe.kb.web;

import io.github.dkruempe.kb.web.pdf.PdfPageService;
import io.github.dkruempe.kb.web.pdf.PdfPageService.PagePdf;
import org.springframework.core.io.ByteArrayResource;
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
 * Serves one physical page of a stored PDF so the browser-native viewer can
 * load a small document instead of a thousand-page original.
 *
 * <p>The public URL contract is
 * {@code GET /document/{docId}/pdf/page/{page}} with a 1-based page number.
 * Like the full-PDF endpoint it is anonymous, returns 404 for anything that
 * cannot be served and never renders a redirect or a title/path in the body.</p>
 */
@Controller
public class DocumentPdfPageController {

    private static final String CACHE_CONTROL = "private, max-age=3600, must-revalidate";

    private final PdfPageService pages;

    public DocumentPdfPageController(PdfPageService pages) {
        this.pages = pages;
    }

    @GetMapping("/document/{docId}/pdf/page/{page}")
    public ResponseEntity<Resource> page(@PathVariable("docId") String docId,
            @PathVariable("page") String page, WebRequest request) {
        Long id = parseId(docId);
        Integer number = parsePage(page);
        if (id == null || number == null) {
            return notFound();
        }

        PagePdf pdf;
        try {
            pdf = pages.page(id, number);
        } catch (PdfPageService.PdfPageNotFoundException e) {
            return notFound();
        }

        String etag = pdf.etag();
        if (etag != null && request.checkNotModified(etag)) {
            return withSecurityHeaders(ResponseEntity.status(HttpStatus.NOT_MODIFIED)).build();
        }

        ResponseEntity.BodyBuilder response = withSecurityHeaders(ResponseEntity.ok())
                .contentType(MediaType.APPLICATION_PDF)
                .contentLength(pdf.bytes().length)
                .header(HttpHeaders.CONTENT_DISPOSITION, contentDisposition(id, number));
        if (etag != null) {
            response.eTag(etag);
        }
        return response.body(new ByteArrayResource(pdf.bytes()));
    }

    private static ResponseEntity.BodyBuilder withSecurityHeaders(ResponseEntity.BodyBuilder builder) {
        return builder
                .header(HttpHeaders.CACHE_CONTROL, CACHE_CONTROL)
                .header("X-Content-Type-Options", "nosniff")
                .header("Cross-Origin-Resource-Policy", "same-origin");
    }

    private static ResponseEntity<Resource> notFound() {
        return ResponseEntity.status(HttpStatus.NOT_FOUND).build();
    }

    private static String contentDisposition(long id, int page) {
        return ContentDisposition.inline()
                .filename("document-" + id + "-page-" + page + ".pdf")
                .build()
                .toString();
    }

    private static Integer parsePage(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            int page = Integer.parseInt(raw.strip());
            return page > 0 ? page : null;
        } catch (NumberFormatException e) {
            return null;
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
