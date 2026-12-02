package io.github.dkruempe.kb.web;

import java.util.Locale;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.web.pdf.PdfPageService;

/**
 * Server-rendered HTML for the page-wise PDF viewer.
 *
 * <p>Large PDFs (for example a 1414-page manual) crash the browser-native PDF
 * viewer when it has to lay out the whole file. This page therefore shows
 * exactly one page at a time. The default {@code mode=image} renders that page
 * as a PNG, which stays readable and pinch-zoomable on iOS Safari; the legacy
 * {@code mode=pdf} embeds the extracted single page in a same-origin iframe so
 * vectors and text selection are preserved. Navigation is plain
 * {@code /document/{id}/pdf/view?page=N} links and a GET form, so it keeps
 * working without JavaScript; the shared script only upgrades it in place.</p>
 *
 * <p>{@code full=1} renders a minimal page without the site header, document
 * card or footer, so the viewer can fill the viewport. The link back to
 * {@code full=0} is an ordinary URL, so entering and leaving full view works
 * without JavaScript.</p>
 *
 * <p>The original PDF stays available as a secondary link for printing,
 * zooming or downloading. Every dynamic value is HTML-escaped.</p>
 */
public final class DocumentPdfViewerRenderer {

    /** Default viewer mode: one rendered page image. */
    public static final String MODE_IMAGE = "image";
    /** Legacy viewer mode: the native PDF plugin in an iframe. */
    public static final String MODE_PDF = "pdf";

    private DocumentPdfViewerRenderer() {
    }

    /**
     * Renders the default image-mode, non-full viewer.
     *
     * @param document  the stored document; its title and id are rendered
     * @param page      current 1-based page, already clamped by the controller
     * @param pageCount highest page recorded in chunk metadata, or {@code null}
     *                  when the document has no page metadata
     * @return trusted HTML: complete document
     */
    public static String render(DocumentRecord document, int page, Integer pageCount) {
        return render(document, page, pageCount, MODE_IMAGE, false);
    }

    /**
     * @param document  the stored document; its title and id are rendered
     * @param page      current 1-based page, already clamped by the controller
     * @param pageCount highest page recorded in chunk metadata, or {@code null}
     *                  when the document has no page metadata
     * @param mode      {@link #MODE_IMAGE} or {@link #MODE_PDF}; unknown values
     *                  fall back to image mode
     * @param full      render only the viewer so it can fill the viewport
     * @return trusted HTML: complete document
     */
    public static String render(DocumentRecord document, int page, Integer pageCount,
            String mode, boolean full) {
        String title = blankTo(document.title(), "(untitled document)");
        long docId = document.id();
        boolean pdfMode = MODE_PDF.equals(normalizeMode(mode));
        String pageTemplate = "/document/" + docId + "/pdf/page/{page}";
        String imageTemplate = "/document/" + docId + "/pdf/page/{page}/image?width="
                + PdfPageService.DEFAULT_IMAGE_WIDTH;
        String viewTemplate = viewUrl(docId, "{page}", pdfMode, full);
        String pageUrl = pageTemplate.replace("{page}", Integer.toString(page));
        String imageUrl = imageTemplate.replace("{page}", Integer.toString(page));
        String label = pageLabel(page, pageCount);
        String product = joined(document.product(), document.productVersion());

        StringBuilder html = new StringBuilder(8192);
        html.append(PageChrome.head(title + " \u00b7 PDF page " + page + " \u00b7 kb"));
        if (!full) {
            html.append(PageChrome.header(null));
        }
        html.append("<main id=\"main\" class=\"site-main pdf-main");
        if (full) {
            html.append(" is-full");
        }
        html.append("\">\n");

        if (!full) {
            appendHeader(html, docId, title, product, label);
        }

        appendViewer(html, docId, page, pageCount, pdfMode, full, pageTemplate, imageTemplate,
                viewTemplate, pageUrl, imageUrl, label);

        html.append("</main>\n");
        if (!full) {
            html.append(PageChrome.footer());
        }
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static void appendHeader(StringBuilder html, long docId, String title, String product,
            String label) {
        html.append("<header class=\"card doc-header pdf-header\">\n")
                .append("<div class=\"doc-header-main\">\n")
                .append("<p class=\"eyebrow\">PDF viewer &middot; Document <code>")
                .append(docId).append("</code></p>\n")
                .append("<h1>").append(PageChrome.escape(title)).append("</h1>\n")
                .append("<p class=\"doc-byline\">")
                .append(product.isBlank()
                        ? "No product or version recorded"
                        : PageChrome.escape(product))
                .append("</p>\n")
                .append("<p class=\"doc-meta\"><span class=\"doc-meta-item\">")
                .append("<span class=\"meta-label\">Page</span>")
                .append(PageChrome.escape(label))
                .append("</span></p>\n")
                .append("</div>\n")
                .append("</header>\n");
    }

    private static void appendViewer(StringBuilder html, long docId, int page, Integer pageCount,
            boolean pdfMode, boolean full, String pageTemplate, String imageTemplate,
            String viewTemplate, String pageUrl, String imageUrl, String label) {
        html.append("<div class=\"pdf-viewer");
        if (full) {
            html.append(" is-full");
        }
        html.append("\" data-pdf-viewer data-page=\"").append(page)
                .append("\" data-page-count=\"")
                .append(pageCount == null ? "" : Integer.toString(pageCount))
                .append("\" data-page-template=\"")
                .append(PageChrome.escape(pageTemplate))
                .append("\" data-image-template=\"")
                .append(PageChrome.escape(imageTemplate))
                .append("\" data-view-template=\"")
                .append(PageChrome.escape(viewTemplate))
                .append("\" data-render-mode=\"").append(pdfMode ? MODE_PDF : MODE_IMAGE)
                .append("\" data-full=\"").append(full ? "1" : "0")
                .append("\">\n");

        appendToolbar(html, docId, page, pageCount, pdfMode, full, label);

        if (pdfMode) {
            html.append("<iframe class=\"pdf-page-frame\" src=\"")
                    .append(PageChrome.escape(pageUrl))
                    .append("\" title=\"PDF page ").append(page)
                    .append("\" loading=\"eager\"></iframe>\n");
        } else {
            html.append("<div class=\"pdf-stage\" data-pdf-stage>\n")
                    .append("<img class=\"pdf-page-image\" data-pdf-image src=\"")
                    .append(PageChrome.escape(imageUrl))
                    .append("\" alt=\"PDF page ").append(page)
                    .append("\" loading=\"eager\" decoding=\"async\">\n")
                    .append("</div>\n");
        }
        html.append("</div>\n");
    }

    private static void appendToolbar(StringBuilder html, long docId, int page, Integer pageCount,
            boolean pdfMode, boolean full, String label) {
        html.append("<div class=\"pdf-toolbar\" role=\"group\" aria-label=\"PDF page navigation\">\n");

        appendPrevLink(html, docId, page, pdfMode, full);
        appendNextLink(html, docId, page, pageCount, pdfMode, full);
        appendPageForm(html, docId, page, pageCount, pdfMode, full);
        html.append("<span class=\"pdf-page-count\" data-pdf-page-label aria-live=\"polite\">")
                .append(PageChrome.escape(label)).append("</span>\n");

        html.append("<span class=\"pdf-toolbar-spacer\" aria-hidden=\"true\"></span>\n");

        if (!pdfMode) {
            appendZoomControls(html);
        }

        html.append("<a class=\"btn pdf-full-link\" data-pdf-fullscreen href=\"")
                .append(PageChrome.escape(viewUrl(docId, page, pdfMode, !full)))
                .append("\">").append(full ? "Exit full view" : "Full view").append("</a>\n")
                .append("<a class=\"btn pdf-mode-link\" data-pdf-mode href=\"")
                .append(PageChrome.escape(viewUrl(docId, page, !pdfMode, full)))
                .append("\">")
                .append(pdfMode ? "Page image" : "Original PDF page")
                .append("</a>\n")
                .append("<a class=\"btn\" href=\"/document/").append(docId)
                .append("\">Back to document</a>\n")
                .append("<a class=\"btn pdf-link\" href=\"/document/").append(docId)
                .append("/pdf\" target=\"_blank\" rel=\"noopener\">Open original PDF</a>\n")
                .append("</div>\n");
    }

    private static void appendZoomControls(StringBuilder html) {
        html.append("<span class=\"pdf-zoom\" role=\"group\" aria-label=\"Page zoom\">\n")
                .append("<button class=\"btn pdf-zoom-button\" type=\"button\"")
                .append(" data-pdf-zoom=\"out\" aria-label=\"Zoom out\">&minus;</button>\n")
                .append("<button class=\"btn pdf-zoom-button\" type=\"button\"")
                .append(" data-pdf-zoom=\"in\" aria-label=\"Zoom in\">+</button>\n")
                .append("<button class=\"btn pdf-zoom-button\" type=\"button\"")
                .append(" data-pdf-zoom=\"fit\" aria-label=\"Fit page to width\">Fit</button>\n")
                .append("<span class=\"pdf-zoom-label\" data-pdf-zoom-label aria-live=\"polite\">Fit</span>\n")
                .append("</span>\n");
    }

    /**
     * Without JavaScript the previous link is a real {@code ?page=N-1} URL. On
     * page 1 it is rendered without an {@code href} so it cannot navigate; the
     * script only re-enables it after moving forward.
     */
    private static void appendPrevLink(StringBuilder html, long docId, int page, boolean pdfMode,
            boolean full) {
        html.append("<a class=\"btn pdf-nav\" data-pdf-prev");
        if (page <= 1) {
            html.append(" aria-disabled=\"true\"");
        } else {
            html.append(" href=\"")
                    .append(PageChrome.escape(viewUrl(docId, page - 1, pdfMode, full)))
                    .append('"');
        }
        html.append(">&larr; Previous page</a>\n");
    }

    /**
     * The next link stays a real URL whenever an upper bound is known and not
     * reached, and also when the document has no page metadata at all.
     */
    private static void appendNextLink(StringBuilder html, long docId, int page,
            Integer pageCount, boolean pdfMode, boolean full) {
        boolean hasNext = pageCount == null || page < pageCount;
        html.append("<a class=\"btn pdf-nav\" data-pdf-next");
        if (hasNext) {
            html.append(" href=\"")
                    .append(PageChrome.escape(viewUrl(docId, page + 1, pdfMode, full)))
                    .append('"');
        } else {
            html.append(" aria-disabled=\"true\"");
        }
        html.append(">Next page &rarr;</a>\n");
    }

    private static void appendPageForm(StringBuilder html, long docId, int page,
            Integer pageCount, boolean pdfMode, boolean full) {
        html.append("<form class=\"pdf-page-form\" method=\"get\" action=\"/document/")
                .append(docId).append("/pdf/view\" data-pdf-page-form>\n")
                .append("<label class=\"pdf-page-label\" for=\"pdf-page-input\">Page</label>\n")
                .append("<input id=\"pdf-page-input\" class=\"pdf-page-input\" type=\"number\" ")
                .append("name=\"page\" value=\"").append(page).append("\" min=\"1\"");
        if (pageCount != null) {
            html.append(" max=\"").append(pageCount).append('"');
        }
        html.append(" inputmode=\"numeric\" data-pdf-page-input>\n")
                .append("<button class=\"btn\" type=\"submit\">Go</button>\n");
        if (pdfMode) {
            html.append("<input type=\"hidden\" name=\"mode\" value=\"pdf\">\n");
        }
        if (full) {
            html.append("<input type=\"hidden\" name=\"full\" value=\"1\">\n");
        }
        html.append("</form>\n");
    }

    private static String normalizeMode(String mode) {
        return mode != null && MODE_PDF.equals(mode.strip().toLowerCase(Locale.ROOT))
                ? MODE_PDF
                : MODE_IMAGE;
    }

    /**
     * Builds a viewer URL, omitting the defaults so the common image-mode URL
     * stays as short as it was before full view and mode switching existed.
     */
    static String viewUrl(long docId, int page, boolean pdfMode, boolean full) {
        return viewUrl(docId, Integer.toString(page), pdfMode, full);
    }

    static String viewUrl(long docId, String pageToken, boolean pdfMode, boolean full) {
        StringBuilder url = new StringBuilder("/document/").append(docId)
                .append("/pdf/view?page=").append(pageToken);
        if (pdfMode) {
            url.append("&mode=pdf");
        }
        if (full) {
            url.append("&full=1");
        }
        return url.toString();
    }

    private static String pageLabel(int page, Integer pageCount) {
        return pageCount == null ? "Page " + page : "Page " + page + " of " + pageCount;
    }

    private static String joined(String first, String second) {
        String left = first == null ? "" : first.strip();
        String right = second == null ? "" : second.strip();
        if (left.isEmpty()) {
            return right;
        }
        if (right.isEmpty()) {
            return left;
        }
        return left + " " + right;
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
