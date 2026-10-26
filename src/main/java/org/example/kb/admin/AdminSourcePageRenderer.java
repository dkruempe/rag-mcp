package org.example.kb.admin;

import org.example.kb.domain.SourceKind;
import org.example.kb.domain.SourceRecord;
import org.example.kb.web.PageChrome;

import java.util.List;

final class AdminSourcePageRenderer {

    private AdminSourcePageRenderer() {
    }

    static String list(List<SourceRecord> sources, String user, String csrf, String message) {
        StringBuilder html = new StringBuilder(12288);
        html.append(AdminPageChrome.head("kb admin sources"));
        html.append(AdminPageChrome.header("sources", user, csrf));
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Sources</h2><p class=\"card-subtitle\">YAML seeds new sources; ")
                .append("edits here are stored in the database.</p></div>")
                .append("<a class=\"button-link\" href=\"/admin/sources/new\">New source</a>")
                .append("</div>\n");
        if (message != null && !message.isBlank()) {
            html.append("<div class=\"callout callout-info\"><div class=\"callout-body\"><p>")
                    .append(PageChrome.escape(message)).append("</p></div></div>\n");
        }
        if (sources.isEmpty()) {
            html.append("<p class=\"empty-state\">No sources configured.</p>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\"><thead><tr>")
                    .append("<th>Name</th><th>Kind</th><th>Base URI</th><th>License</th>")
                    .append("<th>Enabled</th><th>Last sync</th><th></th></tr></thead><tbody>\n");
            for (SourceRecord source : sources) {
                html.append("<tr><td><a href=\"/admin/sources/").append(source.id()).append("\">")
                        .append(PageChrome.escape(source.name())).append("</a></td><td>")
                        .append(source.kind().name()).append("</td><td>")
                        .append(PageChrome.escape(source.baseUri())).append("</td><td>")
                        .append(PageChrome.escape(source.licenseTag())).append("</td><td>")
                        .append(PageChrome.badge(source.enabled() ? "ENABLED" : "DISABLED"))
                        .append("</td><td>")
                        .append(source.lastSyncAt() == null ? "-"
                                : PageChrome.escape(source.lastSyncAt().toString()))
                        .append("</td><td>");
                html.append("<form method=\"post\" action=\"/admin/sources/")
                        .append(source.id()).append("/test\" class=\"inline-form\">");
                hidden(html, csrf);
                html.append("<button class=\"button-link\" type=\"submit\">Test</button></form> ");
                html.append("<form method=\"post\" action=\"/admin/sources/")
                        .append(source.id()).append("/ingest\" class=\"inline-form\">");
                hidden(html, csrf);
                html.append("<button class=\"button-link\" type=\"submit\">Ingest</button></form>");
                html.append("</td></tr>\n");
            }
            html.append("</tbody></table></div>\n");
        }
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    static String form(SourceRecord source, String user, String csrf, String error) {
        boolean edit = source != null;
        StringBuilder html = new StringBuilder(8192);
        html.append(AdminPageChrome.head(edit ? "kb admin edit source" : "kb admin new source"));
        html.append(AdminPageChrome.header("sources", user, csrf));
        html.append("<section class=\"card\"><div class=\"card-header\"><div><h2>")
                .append(edit ? "Edit source" : "New source")
                .append("</h2></div></div>\n");
        if (error != null && !error.isBlank()) {
            html.append("<div class=\"callout callout-danger\"><div class=\"callout-body\"><p>")
                    .append(PageChrome.escape(error)).append("</p></div></div>\n");
        }
        html.append("<form method=\"post\" action=\"/admin/sources\" class=\"admin-form\">\n");
        hidden(html, csrf);
        if (edit) {
            html.append("<input type=\"hidden\" name=\"id\" value=\"")
                    .append(source.id()).append("\">\n");
        }
        html.append("<label>Name<input name=\"name\" required value=\"")
                .append(PageChrome.escape(edit ? source.name() : "")).append("\"")
                .append(edit ? " readonly" : "").append("></label>\n");
        html.append("<label>Kind<select name=\"kind\"")
                .append(edit ? " disabled" : "").append(">");
        for (SourceKind kind : SourceKind.values()) {
            html.append("<option value=\"").append(kind.name()).append("\"");
            if (edit && kind == source.kind()) {
                html.append(" selected");
            }
            html.append('>').append(kind.name()).append("</option>");
        }
        html.append("</select></label>\n");
        html.append("<label>Base URI<input name=\"baseUri\" value=\"")
                .append(PageChrome.escape(edit ? source.baseUri() : "")).append("\"></label>\n");
        html.append("<label>License tag<input name=\"licenseTag\" required value=\"")
                .append(PageChrome.escape(edit ? source.licenseTag() : "COMPANY_INTERNAL"))
                .append("\"></label>\n");
        html.append("<label>Config JSON<textarea name=\"configJson\" rows=\"5\">")
                .append(PageChrome.escape(edit ? source.configJson() : "{}"))
                .append("</textarea></label>\n");
        html.append("<label class=\"checkbox\"><input type=\"checkbox\" name=\"enabled\" ")
                .append("value=\"true\"");
        if (!edit || source.enabled()) {
            html.append(" checked");
        }
        html.append("> Enabled</label>\n");
        html.append("<button type=\"submit\">Save</button> ")
                .append("<a class=\"button-link\" href=\"/admin/sources\">Cancel</a></form>\n");
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static void hidden(StringBuilder html, String csrf) {
        if (csrf != null && !csrf.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrf)).append("\">\n");
        }
    }
}
