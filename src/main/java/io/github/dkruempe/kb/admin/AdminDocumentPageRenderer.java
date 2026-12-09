package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.domain.DocumentRecord;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.web.PageChrome;

import java.time.Instant;
import java.util.List;
import java.util.Map;

final class AdminDocumentPageRenderer {

    private AdminDocumentPageRenderer() {
    }

    static String list(List<DocumentRecord> documents, Map<Long, String> sourceNames,
            String query, DocumentStatus status, String user, String csrf, String message,
            String error) {
        StringBuilder html = new StringBuilder(16384);
        html.append(AdminPageChrome.head("kb admin documents"));
        html.append(AdminPageChrome.header("documents", user, csrf));
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Admin</p><h1>Documents</h1>\n")
                .append("<p class=\"lead\">Find documents, open the reader and control whether ")
                .append("they stay searchable. Disabling removes a document from search without ")
                .append("deleting its chunks; re-enabling reindexes them. New documents arrive ")
                .append("through a source ingest.</p>\n")
                .append("</div>\n<div class=\"page-head-actions\">\n")
                .append("<a class=\"btn\" href=\"/admin/sources\">Manage sources</a>\n")
                .append("<a class=\"btn btn-primary\" href=\"/admin/sources/new\">Add source</a>\n")
                .append("</div>\n</section>\n");
        html.append(PageChrome.notice("success", null, message, true));
        html.append(PageChrome.notice("danger", "Document action failed", error, true));
        html.append("<section class=\"card\"><div class=\"admin-section-head\"><div>")
                .append("<h2>Document list</h2><p class=\"card-subtitle\">")
                .append(documents.size() == 1 ? "1 document matches the current filter."
                        : documents.size() + " documents match the current filter.")
                .append(" Statuses: ACTIVE is searchable, DISABLED is kept but hidden, ")
                .append("FAILED needs a retry.</p></div></div>\n");
        html.append("<form method=\"get\" action=\"/admin/documents\" class=\"filter-form\">")
                .append("<label class=\"field\">Search title, id or URI<input name=\"q\" ")
                .append("type=\"search\" value=\"")
                .append(PageChrome.escape(query == null ? "" : query))
                .append("\" placeholder=\"e.g. DB2 or manual.pdf\"></label>\n")
                .append("<label class=\"field\">Status<select name=\"status\">")
                .append("<option value=\"\">All statuses</option>");
        for (DocumentStatus value : DocumentStatus.values()) {
            html.append("<option value=\"").append(value.name()).append("\"");
            if (value == status) {
                html.append(" selected");
            }
            html.append('>').append(value.name()).append("</option>");
        }
        html.append("</select></label>\n")
                .append("<div class=\"filter-toolbar-actions\">")
                .append("<button class=\"btn btn-primary\" type=\"submit\">Filter</button> ")
                .append("<a class=\"btn btn-ghost\" href=\"/admin/documents\">Reset</a></div>")
                .append("</form>\n");
        if (documents.isEmpty()) {
            html.append("<div class=\"empty-state\"><p>No documents match this filter.</p>")
                    .append("<p class=\"empty-actions\"><a class=\"btn\" href=\"/admin/documents\">")
                    .append("Clear the filter</a> <a class=\"btn btn-primary\" ")
                    .append("href=\"/admin/sources\">Open sources</a></p></div>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\">")
                    .append("<caption class=\"visually-hidden\">Documents</caption><thead><tr>")
                    .append("<th scope=\"col\">Title</th><th scope=\"col\">Source</th>")
                    .append("<th scope=\"col\">Product</th><th scope=\"col\">Status</th>")
                    .append("<th scope=\"col\">Updated</th><th scope=\"col\">Action</th>")
                    .append("</tr></thead><tbody>\n");
            for (DocumentRecord document : documents) {
                String title = document.title() == null || document.title().isBlank()
                        ? document.externalId() : document.title();
                html.append("<tr><td><a href=\"/document/").append(document.id()).append("\">")
                        .append(PageChrome.escape(title)).append("</a>")
                        .append("<span class=\"cell-sub\">")
                        .append(PageChrome.escape(document.externalId())).append("</span>")
                        .append("</td><td>")
                        .append(PageChrome.escape(sourceNames.get(document.sourceId())))
                        .append("</td><td>")
                        .append(PageChrome.escape(product(document))).append("</td><td>")
                        .append(PageChrome.badge(document.status() == null
                                ? null : document.status().name()))
                        .append("</td><td>").append(text(document.updatedAt()))
                        .append("</td><td>");
                if (document.status() == DocumentStatus.ACTIVE) {
                    statusForm(html, document.id(), "disable", csrf, "Disable");
                } else if (document.status() == DocumentStatus.DISABLED) {
                    statusForm(html, document.id(), "enable", csrf, "Enable");
                } else {
                    html.append("<span class=\"text-muted\">Use ingest or retry</span>");
                }
                html.append("</td></tr>\n");
            }
            html.append("</tbody></table></div>\n");
        }
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static void statusForm(StringBuilder html, long id, String action, String csrf,
            String label) {
        html.append("<form method=\"post\" action=\"/admin/documents/").append(id)
                .append('/').append(action).append("\" class=\"inline-form\">");
        if (csrf != null && !csrf.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrf)).append("\">");
        }
        html.append("<button class=\"button-link\" type=\"submit\">").append(label)
                .append("</button></form>");
    }

    private static String product(DocumentRecord document) {
        String product = document.product();
        if (product == null || product.isBlank()) {
            return "-";
        }
        String version = document.productVersion();
        return version == null || version.isBlank() ? product : product + " " + version;
    }

    private static String text(Instant instant) {
        return instant == null ? "-" : PageChrome.escape(instant.toString());
    }
}
