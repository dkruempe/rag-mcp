package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.domain.SourceKind;
import io.github.dkruempe.kb.domain.SourceRecord;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.web.PageChrome;

import java.util.List;

final class AdminSourcePageRenderer {

    private AdminSourcePageRenderer() {
    }

    static String list(List<SourceRecord> sources, String user, String csrf, String message,
            String error) {
        StringBuilder html = new StringBuilder(16384);
        html.append(AdminPageChrome.head("kb admin sources"));
        html.append(AdminPageChrome.header("sources", user, csrf));
        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Sources</h2><p class=\"card-subtitle\">YAML seeds new sources; ")
                .append("edits here are stored in the database. Disabling a source stops ")
                .append("new ingest runs but keeps existing documents searchable until they ")
                .append("are disabled on the Documents page.</p></div>")
                .append("<a class=\"button-link\" href=\"/admin/sources/new\">New source</a>")
                .append("</div>\n");
        callout(html, "adminMessage", message, "callout-info");
        callout(html, "adminError", error, "callout-danger");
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
                if (source.enabled()) {
                    html.append("<form method=\"post\" action=\"/admin/sources/")
                            .append(source.id()).append("/test\" class=\"inline-form\">");
                    hidden(html, csrf);
                    hidden(html, "limit", "5");
                    hidden(html, "previewChunks", "2");
                    html.append("<button class=\"button-link\" type=\"submit\">Test</button>")
                            .append("</form> ");
                }
                html.append("<form method=\"post\" action=\"/admin/sources/")
                        .append(source.id()).append("/ingest\" class=\"inline-form\">");
                hidden(html, csrf);
                html.append("<button class=\"button-link\" type=\"submit\">Ingest</button></form> ");
                String toggle = source.enabled() ? "disable" : "enable";
                html.append("<form method=\"post\" action=\"/admin/sources/")
                        .append(source.id()).append('/').append(toggle)
                        .append("\" class=\"inline-form\">");
                hidden(html, csrf);
                html.append("<button class=\"button-link\" type=\"submit\">")
                        .append(source.enabled() ? "Disable" : "Enable")
                        .append("</button></form>");
                html.append("</td></tr>\n");
            }
            html.append("</tbody></table></div>\n");
        }
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    static String form(SourceRecord source, SourceConfig config, String user, String csrf,
            String error) {
        boolean edit = source != null;
        StringBuilder html = new StringBuilder(12288);
        html.append(AdminPageChrome.head(edit ? "kb admin edit source" : "kb admin new source"));
        html.append(AdminPageChrome.header("sources", user, csrf));
        html.append("<section class=\"card\"><div class=\"card-header\"><div><h2>")
                .append(edit ? "Edit source" : "New source")
                .append("</h2><p class=\"card-subtitle\">For a local PDF/HTML collection, ")
                .append("point the path at a directory inside the container and set product, ")
                .append("version and language used by search filters.</p></div></div>\n");
        callout(html, "adminError", error, "callout-danger");
        html.append("<form method=\"post\" action=\"/admin/sources\" class=\"admin-form\">\n");
        hidden(html, csrf);
        if (edit) {
            hidden(html, "id", Long.toString(source.id()));
        }
        html.append("<label>Name<input name=\"name\" required value=\"")
                .append(PageChrome.escape(edit ? source.name() : "")).append("\"")
                .append(edit ? " readonly" : "").append("></label>\n");
        html.append("<label>Kind<select name=\"kind\"")
                .append(edit ? " disabled" : "").append(">");
        for (SourceKind kind : SourceKind.values()) {
            html.append("<option value=\"").append(kind.name()).append("\"");
            if (edit ? kind == source.kind() : kind == SourceKind.PDF_DIR) {
                html.append(" selected");
            }
            html.append('>').append(kind.name()).append("</option>");
        }
        html.append("</select></label>\n");
        html.append("<label>Base URI / local path<input name=\"baseUri\" value=\"")
                .append(PageChrome.escape(edit ? source.baseUri() : "")).append("\"")
                .append(" placeholder=\"/documents/ibm/db2\"></label>\n");
        html.append("<label>License tag<input name=\"licenseTag\" required value=\"")
                .append(PageChrome.escape(edit ? source.licenseTag() : "COMPANY_INTERNAL"))
                .append("\"></label>\n");
        html.append("<label>Product<input name=\"product\" value=\"")
                .append(PageChrome.escape(config.product())).append("\" ")
                .append("placeholder=\"db2\"></label>\n");
        html.append("<label>Version<input name=\"version\" value=\"")
                .append(PageChrome.escape(config.version())).append("\"></label>\n");
        html.append("<label>Language<input name=\"lang\" value=\"")
                .append(PageChrome.escape(config.lang())).append("\"></label>\n");
        html.append("<label class=\"checkbox\"><input type=\"checkbox\" name=\"recursive\" ")
                .append("value=\"true\"");
        if (config.recursiveEnabled()) {
            html.append(" checked");
        }
        html.append("> Recursive discovery</label>\n");
        html.append("<label>Advanced config JSON<textarea name=\"configJson\" rows=\"5\">")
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
        if (edit) {
            actions(html, source, csrf);
        }
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static void actions(StringBuilder html, SourceRecord source, String csrf) {
        html.append("<hr>\n<h3>Test and ingest</h3>\n")
                .append("<p class=\"card-subtitle\">Test reads, parses and chunks ")
                .append("documents without writing to Derby or Lucene.</p>\n");
        html.append("<form method=\"post\" action=\"/admin/sources/").append(source.id())
                .append("/test\" class=\"admin-form\">");
        hidden(html, csrf);
        html.append("<label>Documents to inspect<input type=\"number\" name=\"limit\" ")
                .append("min=\"1\" max=\"100\" value=\"5\"></label>\n")
                .append("<label>Chunk previews per document<input type=\"number\" ")
                .append("name=\"previewChunks\" min=\"0\" max=\"20\" value=\"2\"></label>\n")
                .append("<button type=\"submit\"");
        if (!source.enabled()) {
            html.append(" disabled");
        }
        html.append(">Test / preflight</button>");
        if (!source.enabled()) {
            html.append("<span class=\"card-subtitle\">Enable the source to test it.</span>");
        }
        html.append("</form>\n");
        html.append("<form method=\"post\" action=\"/admin/sources/").append(source.id())
                .append("/ingest\" class=\"admin-form\">");
        hidden(html, csrf);
        html.append("<label class=\"checkbox\"><input type=\"checkbox\" name=\"fullRescan\" ")
                .append("value=\"true\"> Full rescan</label>\n")
                .append("<button type=\"submit\">Ingest now</button></form>\n");
        html.append("<form method=\"post\" action=\"/admin/sources/").append(source.id())
                .append(source.enabled() ? "/disable" : "/enable")
                .append("\" class=\"admin-form\">");
        hidden(html, csrf);
        html.append("<button type=\"submit\">")
                .append(source.enabled() ? "Disable source" : "Enable source")
                .append("</button></form>\n");
    }

    private static void callout(StringBuilder html, String key, String message, String style) {
        if (message != null && !message.isBlank()) {
            html.append("<div class=\"callout ").append(style)
                    .append("\" data-flash=\"").append(key)
                    .append("\"><div class=\"callout-body\"><p>")
                    .append(PageChrome.escape(message)).append("</p></div></div>\n");
        }
    }

    private static void hidden(StringBuilder html, String csrf) {
        if (csrf != null && !csrf.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrf)).append("\">\n");
        }
    }

    private static void hidden(StringBuilder html, String name, String value) {
        html.append("<input type=\"hidden\" name=\"").append(PageChrome.escape(name))
                .append("\" value=\"").append(PageChrome.escape(value)).append("\">\n");
    }
}
