package io.github.dkruempe.kb.web;

import java.util.ArrayList;
import java.util.List;

import io.github.dkruempe.kb.domain.DocumentSummary;
import io.github.dkruempe.kb.domain.SourceSummary;
import io.github.dkruempe.kb.search.SearchFilterOptions;
import io.github.dkruempe.kb.search.SearchFilterOptions.FilterOption;

/**
 * Server-rendered corpus browser. The page is read-only, works without
 * JavaScript and lists only ACTIVE documents. Its filters and paging map
 * one-to-one to the existing {@code findSummaries}/{@code countSummaries}
 * repository query.
 */
public final class DocumentsPageRenderer {

    private DocumentsPageRenderer() {
    }

    public static String render(String product, String lang, String source, int page,
            SearchFilterOptions options, List<SourceSummary> sources, long total,
            List<DocumentSummary> rows, String error) {
        String selectedProduct = product == null ? "" : product;
        String selectedLang = lang == null ? "" : lang;
        String selectedSource = source == null ? "" : source;
        List<DocumentSummary> documents = rows == null ? List.of() : rows;
        SearchFilterOptions filters = options == null ? SearchFilterOptions.defaults() : options;
        long totalPages = total <= 0 ? 0 : (total + DocumentsPageController.PAGE_SIZE - 1)
                / DocumentsPageController.PAGE_SIZE;

        StringBuilder html = new StringBuilder(16384);
        html.append(PageChrome.head("kb documents"));
        html.append(PageChrome.header("documents"));
        html.append("<main id=\"main\" class=\"site-main\">\n");

        html.append("<section class=\"hero hero-compact\" aria-labelledby=\"documents-title\">\n")
                .append("<div class=\"hero-copy\">\n")
                .append("<p class=\"eyebrow\">Knowledge base</p>\n")
                .append("<h1 id=\"documents-title\">Documents</h1>\n")
                .append("<p class=\"lead\">Browse the indexed corpus by source, product and ")
                .append("language. Use <a href=\"/search\">Search</a> when you are looking for ")
                .append("a passage rather than a document.</p>\n")
                .append("</div>\n")
                .append("<form class=\"filter-toolbar\" method=\"get\" action=\"/documents\" ")
                .append("role=\"group\" aria-label=\"Document filters\">\n");
        productSelect(html, filters.products(), selectedProduct);
        langSelect(html, filters.languages(), selectedLang);
        sourceSelect(html, sources, selectedSource);
        html.append("<div class=\"filter-toolbar-actions\">")
                .append("<button class=\"btn btn-sm btn-primary\" type=\"submit\">Apply</button>")
                .append("<a class=\"filter-reset\" href=\"/documents\">Reset filters</a>")
                .append("</div>\n")
                .append("</form>\n")
                .append("</section>\n");

        html.append(PageChrome.notice("danger", "Document list unavailable", error, false));
        html.append(filterChips(selectedProduct, selectedLang, selectedSource));

        if (error == null || error.isBlank()) {
            html.append("<section class=\"card\" aria-labelledby=\"document-list-title\">\n")
                    .append("<div class=\"card-header\">\n<div>\n")
                    .append("<h2 id=\"document-list-title\">Indexed documents</h2>\n")
                    .append("<p class=\"card-subtitle\">")
                    .append(total == 1 ? "1 active document" : total + " active documents")
                    .append(" match the current filters. Only ACTIVE documents are shown; ")
                    .append("administrators can inspect disabled or failed rows in the admin ")
                    .append("console.</p>\n</div>\n");
            if (total > 0) {
                html.append("<span class=\"badge badge-neutral\">Page ").append(page);
                if (totalPages > 0) {
                    html.append(" / ").append(totalPages);
                }
                html.append("</span>\n");
            }
            html.append("</div>\n");

            if (documents.isEmpty()) {
                appendEmpty(html, total, page, selectedProduct, selectedLang, selectedSource);
            } else {
                appendTable(html, documents);
                appendPaging(html, page, totalPages, selectedProduct, selectedLang, selectedSource);
            }
            html.append("</section>\n");
        }

        html.append("</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static void productSelect(StringBuilder html, List<FilterOption> options,
            String selected) {
        filterSelect(html, "product", "Product", "Any product", options, selected);
    }

    private static void langSelect(StringBuilder html, List<FilterOption> options,
            String selected) {
        filterSelect(html, "lang", "Language", "Any language", options, selected);
    }

    private static void sourceSelect(StringBuilder html, List<SourceSummary> sources,
            String selected) {
        html.append("<label class=\"field field-compact\" for=\"document-source\">Source\n")
                .append("<select id=\"document-source\" name=\"source\">\n")
                .append("<option value=\"\">Any source</option>\n");
        String current = selected == null ? "" : selected.strip();
        boolean matched = false;
        List<SourceSummary> ordered = new ArrayList<>(sources == null ? List.of() : sources);
        ordered.sort(java.util.Comparator.comparing(SourceSummary::name,
                String.CASE_INSENSITIVE_ORDER));
        for (SourceSummary source : ordered) {
            if (source.name() == null || source.name().isBlank()) {
                continue;
            }
            boolean isSelected = !matched && source.name().equalsIgnoreCase(current);
            if (isSelected) {
                matched = true;
            }
            html.append("<option value=\"").append(PageChrome.escape(source.name())).append('"');
            if (isSelected) {
                html.append(" selected");
            }
            html.append('>').append(PageChrome.escape(source.name())).append("</option>\n");
        }
        if (!current.isEmpty() && !matched) {
            html.append("<option value=\"").append(PageChrome.escape(current))
                    .append("\" selected>").append(PageChrome.escape(current)).append("</option>\n");
        }
        html.append("</select>\n</label>\n");
    }

    private static void filterSelect(StringBuilder html, String name, String label,
            String emptyLabel, List<FilterOption> options, String selected) {
        String current = selected == null ? "" : selected.strip();
        html.append("<label class=\"field field-compact\" for=\"document-").append(name)
                .append("\">").append(label).append("\n<select id=\"document-").append(name)
                .append("\" name=\"").append(name).append("\">\n")
                .append("<option value=\"\">").append(PageChrome.escape(emptyLabel))
                .append("</option>\n");
        boolean matched = false;
        for (FilterOption option : options) {
            boolean isSelected = !matched && !current.isEmpty()
                    && current.equalsIgnoreCase(option.value());
            if (isSelected) {
                matched = true;
            }
            html.append("<option value=\"").append(PageChrome.escape(option.value())).append('"');
            if (isSelected) {
                html.append(" selected");
            }
            html.append('>').append(PageChrome.escape(option.label())).append("</option>\n");
        }
        if (!current.isEmpty() && !matched) {
            String extraLabel = "db2".equalsIgnoreCase(current)
                    ? "Db2 (both platforms)" : current;
            html.append("<option value=\"").append(PageChrome.escape(current))
                    .append("\" selected>").append(PageChrome.escape(extraLabel))
                    .append("</option>\n");
        }
        html.append("</select>\n</label>\n");
    }

    private static String filterChips(String product, String lang, String source) {
        List<String> chips = new ArrayList<>();
        if (product != null && !product.isBlank()) {
            chips.add(chip("Product: " + product,
                    href(1, null, lang, source)));
        }
        if (lang != null && !lang.isBlank()) {
            chips.add(chip("Language: " + lang,
                    href(1, product, null, source)));
        }
        if (source != null && !source.isBlank()) {
            chips.add(chip("Source: " + source,
                    href(1, product, lang, null)));
        }
        if (chips.isEmpty()) {
            return "";
        }
        StringBuilder html = new StringBuilder(512);
        html.append("<div class=\"filter-chip-row\" aria-label=\"Active filters\">\n")
                .append("<span class=\"mode-hint\">Active:</span>\n");
        for (String chip : chips) {
            html.append(chip);
        }
        html.append("<a class=\"filter-chip\" href=\"/documents\">Clear all ")
                .append("<span class=\"filter-chip-remove\" aria-hidden=\"true\">&times;</span>")
                .append("</a>\n</div>\n");
        return html.toString();
    }

    private static String chip(String label, String href) {
        return "<a class=\"filter-chip\" href=\"" + PageChrome.escape(href) + "\">"
                + PageChrome.escape(label)
                + " <span class=\"filter-chip-remove\" aria-hidden=\"true\">&times;</span></a>\n";
    }

    private static void appendEmpty(StringBuilder html, long total, int page, String product,
            String lang, String source) {
        if (total == 0) {
            html.append("<div class=\"empty-state\"><p>No active documents match these ")
                    .append("filters.</p><p class=\"empty-actions\">")
                    .append("<a class=\"btn\" href=\"/documents\">Clear filters</a> ")
                    .append("<a class=\"btn btn-primary\" href=\"/search\">Search instead</a>")
                    .append("</p></div>\n");
            return;
        }
        html.append("<div class=\"empty-state\"><p>Page ").append(page)
                .append(" is past the end of the result set.</p><p class=\"empty-actions\">")
                .append("<a class=\"btn btn-primary\" href=\"")
                .append(PageChrome.escape(href(1, product, lang, source)))
                .append("\">Back to the first page</a>")
                .append("</p></div>\n");
    }

    private static void appendTable(StringBuilder html, List<DocumentSummary> documents) {
        html.append("<div class=\"table-wrap\"><table class=\"data-table\">")
                .append("<caption class=\"visually-hidden\">Active documents</caption><thead><tr>")
                .append("<th scope=\"col\">Title</th><th scope=\"col\">Source</th>")
                .append("<th scope=\"col\">Product</th><th scope=\"col\">Language</th>")
                .append("<th scope=\"col\" class=\"numeric\">Chunks</th>")
                .append("<th scope=\"col\">Open</th></tr></thead><tbody>\n");
        for (DocumentSummary document : documents) {
            String title = document.title() == null || document.title().isBlank()
                    ? "Document " + document.id() : document.title();
            html.append("<tr><td><a class=\"cell-title\" href=\"/document/")
                    .append(document.id()).append("\">")
                    .append(PageChrome.escape(title)).append("</a>");
            if (document.uri() != null && !document.uri().isBlank()) {
                html.append("<span class=\"cell-sub\">")
                        .append(PageChrome.escape(document.uri())).append("</span>");
            }
            html.append("</td><td>").append(PageChrome.escape(
                    document.source() == null ? "-" : document.source()))
                    .append("</td><td>")
                    .append(PageChrome.escape(product(document)))
                    .append("</td><td>")
                    .append(PageChrome.escape(document.lang() == null ? "-" : document.lang()))
                    .append("</td><td class=\"numeric\">")
                    .append(document.chunks())
                    .append("</td><td><a class=\"result-doc-action\" href=\"/document/")
                    .append(document.id()).append("\">Open document</a></td></tr>\n");
        }
        html.append("</tbody></table></div>\n");
    }

    private static void appendPaging(StringBuilder html, int page, long totalPages,
            String product, String lang, String source) {
        if (totalPages <= 1) {
            return;
        }
        html.append("<nav class=\"pagination\" aria-label=\"Document pages\">\n");
        if (page > 1) {
            html.append("<a class=\"btn btn-sm\" href=\"")
                    .append(PageChrome.escape(href(page - 1, product, lang, source)))
                    .append("\">&larr; Previous</a>");
        } else {
            html.append("<span class=\"btn btn-sm is-disabled\" aria-disabled=\"true\">")
                    .append("&larr; Previous</span>");
        }
        html.append("<span class=\"pagination-status\">Page ").append(page).append(" of ")
                .append(totalPages).append("</span>");
        if (page < totalPages) {
            html.append("<a class=\"btn btn-sm\" href=\"")
                    .append(PageChrome.escape(href(page + 1, product, lang, source)))
                    .append("\">Next &rarr;</a>");
        } else {
            html.append("<span class=\"btn btn-sm is-disabled\" aria-disabled=\"true\">")
                    .append("Next &rarr;</span>");
        }
        html.append("</nav>\n");
    }

    private static String product(DocumentSummary document) {
        String product = document.product();
        if (product == null || product.isBlank()) {
            return "-";
        }
        String version = document.productVersion();
        return version == null || version.isBlank() ? product : product + " " + version;
    }

    private static String href(int page, String product, String lang, String source) {
        StringBuilder href = new StringBuilder("/documents");
        String separator = "?";
        if (product != null && !product.isBlank()) {
            href.append(separator).append("product=").append(encode(product));
            separator = "&";
        }
        if (lang != null && !lang.isBlank()) {
            href.append(separator).append("lang=").append(encode(lang));
            separator = "&";
        }
        if (source != null && !source.isBlank()) {
            href.append(separator).append("source=").append(encode(source));
            separator = "&";
        }
        if (page > 1) {
            href.append(separator).append("page=").append(page);
        }
        return href.toString();
    }

    private static String encode(String value) {
        return java.net.URLEncoder.encode(value == null ? "" : value,
                java.nio.charset.StandardCharsets.UTF_8);
    }
}
