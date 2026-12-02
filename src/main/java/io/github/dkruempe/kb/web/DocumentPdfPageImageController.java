package io.github.dkruempe.kb.web;

import io.github.dkruempe.kb.web.pdf.PdfPageService;
import io.github.dkruempe.kb.web.pdf.PdfPageService.PageImage;
import org.springframework.core.io.ByteArrayResource;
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
 * Serves one physical PDF page as a PNG so the page-wise viewer can show a
 * plain image instead of relying on the browser-native PDF plugin.
 *
 * <p>The public URL contract is
 * {@code GET /document/{docId}/pdf/page/{page}/image?width=1600}. The width is
 * optional and must lie inside {@link PdfPageService#MIN_IMAGE_WIDTH}..
 * {@link PdfPageService#MAX_IMAGE_WIDTH}; anything invalid is a 404 rather
 * than a silent resize. Like the PDF endpoints this is anonymous, returns 404
 * for anything that cannot be served and never echoes a title or path.</p>
 */
@Controller
public class DocumentPdfPageImageController {

    private static final String CACHE_CONTROL = "private, max-age=3600, must-revalidate";

    private final PdfPageService pages;

    public DocumentPdfPageImageController(PdfPageService pages) {
        this.pages = pages;
    }

    @GetMapping("/document/{docId}/pdf/page/{page}/image")
    public ResponseEntity<Resource> image(@PathVariable("docId") String docId,
            @PathVariable("page") String page,
            @RequestParam(name = "width", required = false) String width,
            WebRequest request) {
        Long id = parseId(docId);
        Integer number = parsePage(page);
        Integer pixels = parseWidth(width);
        if (id == null || number == null || pixels == null) {
            return notFound();
        }

        PageImage image;
        try {
            image = pages.image(id, number, pixels);
        } catch (PdfPageService.PdfPageNotFoundException e) {
            return notFound();
        }

        String etag = image.etag();
        if (etag != null && request.checkNotModified(etag)) {
            return withSecurityHeaders(ResponseEntity.status(HttpStatus.NOT_MODIFIED)).build();
        }

        ResponseEntity.BodyBuilder response = withSecurityHeaders(ResponseEntity.ok())
                .contentType(MediaType.IMAGE_PNG)
                .contentLength(image.bytes().length);
        if (etag != null) {
            response.eTag(etag);
        }
        return response.body(new ByteArrayResource(image.bytes()));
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

    /**
     * Missing or blank means the default width. Values outside the supported
     * range are rejected so the cache cannot be filled with arbitrary sizes.
     */
    private static Integer parseWidth(String raw) {
        if (raw == null || raw.isBlank()) {
            return PdfPageService.DEFAULT_IMAGE_WIDTH;
        }
        try {
            int width = Integer.parseInt(raw.strip());
            if (width < PdfPageService.MIN_IMAGE_WIDTH || width > PdfPageService.MAX_IMAGE_WIDTH) {
                return null;
            }
            return width;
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
