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
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Documents</h2><p class=\"card-subtitle\">Disable a document to ")
                .append("remove it from search without deleting its chunks. Re-enabling ")
                .append("reindexes those chunks. New documents arrive through a source ")
                .append("ingest.</p></div>")
                .append("<a class=\"button-link\" href=\"/admin/sources/new\">Add source</a>")
                .append("</div>\n");
        callout(html, "adminMessage", message, "callout-info");
        callout(html, "adminError", error, "callout-danger");
        html.append("<form method=\"get\" action=\"/admin/documents\" class=\"admin-form\">\n")
                .append("<label>Search title, id or URI<input name=\"q\" value=\"")
                .append(PageChrome.escape(query == null ? "" : query))
                .append("\"></label>\n")
                .append("<label>Status<select name=\"status\">")
                .append("<option value=\"\">All</option>");
        for (DocumentStatus value : DocumentStatus.values()) {
            html.append("<option value=\"").append(value.name()).append("\"");
            if (value == status) {
                html.append(" selected");
            }
            html.append('>').append(value.name()).append("</option>");
        }
        html.append("</select></label>\n")
                .append("<button type=\"submit\">Filter</button> ")
                .append("<a class=\"button-link\" href=\"/admin/documents\">Reset</a></form>\n");
        if (documents.isEmpty()) {
            html.append("<p class=\"empty-state\">No documents match.</p>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\"><thead><tr>")
                    .append("<th>Title</th><th>Source</th><th>Product</th><th>Status</th>")
                    .append("<th>Updated</th><th></th></tr></thead><tbody>\n");
            for (DocumentRecord document : documents) {
                String title = document.title() == null || document.title().isBlank()
                        ? document.externalId() : document.title();
                html.append("<tr><td><a href=\"/document/").append(document.id()).append("\">")
                        .append(PageChrome.escape(title)).append("</a><br>")
                        .append("<small class=\"text-muted\">")
                        .append(PageChrome.escape(document.externalId())).append("</small>")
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

    private static void callout(StringBuilder html, String key, String message, String style) {
        if (message != null && !message.isBlank()) {
            html.append("<div class=\"callout ").append(style)
                    .append("\" data-flash=\"").append(key)
                    .append("\"><div class=\"callout-body\"><p>")
                    .append(PageChrome.escape(message)).append("</p></div></div>\n");
        }
    }
}
