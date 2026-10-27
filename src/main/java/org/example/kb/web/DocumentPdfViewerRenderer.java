package org.example.kb.web;

import org.example.kb.domain.DocumentRecord;

/**
 * Server-rendered HTML for the page-wise PDF viewer.
 *
 * <p>Large PDFs (for example a 1414-page manual) crash the browser-native PDF
 * viewer when it has to lay out the whole file. This page embeds exactly one
 * page in a same-origin iframe, so vectors and layout are preserved while the
 * browser only ever renders a single page. Navigation is plain
 * {@code /document/{id}/pdf/view?page=N} links and a GET form, so it keeps
 * working without JavaScript; the shared script only upgrades it in place.</p>
 *
 * <p>The original PDF stays available as a secondary link for printing,
 * zooming or downloading. Every dynamic value is HTML-escaped.</p>
 */
public final class DocumentPdfViewerRenderer {

    private DocumentPdfViewerRenderer() {
    }

    /**
     * @param document  the stored document; its title and id are rendered
     * @param page      current 1-based page, already clamped by the controller
     * @param pageCount highest page recorded in chunk metadata, or {@code null}
     *                  when the document has no page metadata
     * @return trusted HTML: complete document
     */
    public static String render(DocumentRecord document, int page, Integer pageCount) {
        String title = blankTo(document.title(), "(untitled document)");
        long docId = document.id();
        String pageTemplate = "/document/" + docId + "/pdf/page/{page}";
        String viewTemplate = "/document/" + docId + "/pdf/view?page={page}";
        String pageUrl = pageTemplate.replace("{page}", Integer.toString(page));
        String label = pageLabel(page, pageCount);
        String product = joined(document.product(), document.productVersion());

        StringBuilder html = new StringBuilder(8192);
        html.append(PageChrome.head(title + " \u00b7 PDF page " + page + " \u00b7 kb"));
        html.append(PageChrome.header(null));
        html.append("<main id=\"main\" class=\"site-main\">\n");

        appendHeader(html, docId, title, product, label);
        appendViewer(html, docId, page, pageCount, pageTemplate, viewTemplate, pageUrl, label);

        html.append("</main>\n");
        html.append(PageChrome.footer());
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
            String pageTemplate, String viewTemplate, String pageUrl, String label) {
        html.append("<div class=\"pdf-viewer\" data-pdf-viewer data-page=\"").append(page)
                .append("\" data-page-count=\"")
                .append(pageCount == null ? "" : Integer.toString(pageCount))
                .append("\" data-page-template=\"")
                .append(PageChrome.escape(pageTemplate))
                .append("\" data-view-template=\"")
                .append(PageChrome.escape(viewTemplate))
                .append("\">\n");

        appendToolbar(html, docId, page, pageCount, label);

        html.append("<iframe class=\"pdf-page-frame\" src=\"")
                .append(PageChrome.escape(pageUrl))
                .append("\" title=\"PDF page ").append(page)
                .append("\" loading=\"eager\"></iframe>\n")
                .append("</div>\n");
    }

    private static void appendToolbar(StringBuilder html, long docId, int page, Integer pageCount,
            String label) {
        html.append("<div class=\"pdf-toolbar\" role=\"group\" aria-label=\"PDF page navigation\">\n");

        appendPrevLink(html, docId, page);
        appendPageForm(html, docId, page, pageCount);
        html.append("<span class=\"pdf-page-count\" data-pdf-page-label aria-live=\"polite\">")
                .append(PageChrome.escape(label)).append("</span>\n");
        appendNextLink(html, docId, page, pageCount);

        html.append("<span class=\"pdf-toolbar-spacer\" aria-hidden=\"true\"></span>\n")
                .append("<a class=\"btn\" href=\"/document/").append(docId)
                .append("\">Back to document</a>\n")
                .append("<a class=\"btn pdf-link\" href=\"/document/").append(docId)
                .append("/pdf\" target=\"_blank\" rel=\"noopener\">Open original PDF</a>\n")
                .append("</div>\n");
    }

    /**
     * Without JavaScript the previous link is a real {@code ?page=N-1} URL. On
     * page 1 it is rendered without an {@code href} so it cannot navigate; the
     * script only re-enables it after moving forward.
     */
    private static void appendPrevLink(StringBuilder html, long docId, int page) {
        html.append("<a class=\"btn pdf-nav\" data-pdf-prev");
        if (page <= 1) {
            html.append(" aria-disabled=\"true\"");
        } else {
            html.append(" href=\"/document/").append(docId)
                    .append("/pdf/view?page=").append(page - 1).append('"');
        }
        html.append(">&larr; Previous page</a>\n");
    }

    /**
     * The next link stays a real URL whenever an upper bound is known and not
     * reached, and also when the document has no page metadata at all.
     */
    private static void appendNextLink(StringBuilder html, long docId, int page,
            Integer pageCount) {
        boolean hasNext = pageCount == null || page < pageCount;
        html.append("<a class=\"btn pdf-nav\" data-pdf-next");
        if (hasNext) {
            html.append(" href=\"/document/").append(docId)
                    .append("/pdf/view?page=").append(page + 1).append('"');
        } else {
            html.append(" aria-disabled=\"true\"");
        }
        html.append(">Next page &rarr;</a>\n");
    }

    private static void appendPageForm(StringBuilder html, long docId, int page,
            Integer pageCount) {
        html.append("<form class=\"pdf-page-form\" method=\"get\" action=\"/document/")
                .append(docId).append("/pdf/view\" data-pdf-page-form>\n")
                .append("<label class=\"pdf-page-label\" for=\"pdf-page-input\">Page</label>\n")
                .append("<input id=\"pdf-page-input\" class=\"pdf-page-input\" type=\"number\" ")
                .append("name=\"page\" value=\"").append(page).append("\" min=\"1\"");
        if (pageCount != null) {
            html.append(" max=\"").append(pageCount).append('"');
        }
        html.append(" inputmode=\"numeric\" data-pdf-page-input>\n")
                .append("<button class=\"btn\" type=\"submit\">Go</button>\n")
                .append("</form>\n");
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
