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
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Admin</p><h1>Sources</h1>\n")
                .append("<p class=\"lead\">A source describes where documents come from and ")
                .append("which product, version and language they belong to. Editing a source ")
                .append("never replaces its documents; the next ingest reconciles them.</p>\n")
                .append("</div>\n<div class=\"page-head-actions\">\n")
                .append("<a class=\"btn btn-primary\" href=\"/admin/sources/new\">Add a source</a>\n")
                .append("</div>\n</section>\n");
        html.append(PageChrome.notice("success", null, message, true));
        html.append(PageChrome.notice("danger", "Could not save the source", error, true));
        html.append("<section class=\"card\"><div class=\"admin-section-head\"><div>")
                .append("<h2>Configured sources</h2><p class=\"card-subtitle\">YAML only seeds ")
                .append("new sources; after the first start the database is authoritative. ")
                .append("Disabling a source stops new ingest runs but keeps existing documents ")
                .append("searchable until they are disabled on the Documents page.</p></div>")
                .append("</div>\n");
        if (sources.isEmpty()) {
            html.append("<div class=\"empty-state\"><p>No sources configured.</p>")
                    .append("<p class=\"empty-actions\"><a class=\"btn btn-primary\" ")
                    .append("href=\"/admin/sources/new\">Add the first source</a></p></div>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\">")
                    .append("<caption class=\"visually-hidden\">Configured sources</caption><thead><tr>")
                    .append("<th scope=\"col\">Name</th><th scope=\"col\">Kind</th>")
                    .append("<th scope=\"col\">Base URI</th><th scope=\"col\">License</th>")
                    .append("<th scope=\"col\">Status</th><th scope=\"col\">Last sync</th>")
                    .append("<th scope=\"col\">Actions</th></tr></thead><tbody>\n");
            for (SourceRecord source : sources) {
                html.append("<tr><td><a href=\"/admin/sources/").append(source.id()).append("\">")
                        .append(PageChrome.escape(source.name())).append("</a></td><td><code>")
                        .append(source.kind().name()).append("</code></td><td>")
                        .append(PageChrome.escape(source.baseUri())).append("</td><td>")
                        .append(PageChrome.escape(source.licenseTag())).append("</td><td>")
                        .append(PageChrome.badge(source.enabled() ? "ENABLED" : "DISABLED"))
                        .append("</td><td>")
                        .append(source.lastSyncAt() == null ? "-"
                                : PageChrome.escape(source.lastSyncAt().toString()))
                        .append("</td><td><div class=\"action-inline-row\">");
                if (source.enabled()) {
                    html.append("<form method=\"post\" action=\"/admin/sources/")
                            .append(source.id()).append("/test\" class=\"inline-form\">");
                    hidden(html, csrf);
                    hidden(html, "limit", "5");
                    hidden(html, "previewChunks", "2");
                    html.append("<button class=\"button-link\" type=\"submit\">Test</button>")
                            .append("</form>");
                }
                html.append("<form method=\"post\" action=\"/admin/sources/")
                        .append(source.id()).append("/ingest\" class=\"inline-form\">");
                hidden(html, csrf);
                html.append("<button class=\"button-link\" type=\"submit\">Ingest</button></form>");
                String toggle = source.enabled() ? "disable" : "enable";
                html.append("<form method=\"post\" action=\"/admin/sources/")
                        .append(source.id()).append('/').append(toggle)
                        .append("\" class=\"inline-form\">");
                hidden(html, csrf);
                html.append("<button class=\"button-link\" type=\"submit\">")
                        .append(source.enabled() ? "Disable" : "Enable")
                        .append("</button></form>");
                html.append("<a class=\"button-link\" href=\"/admin/sources/").append(source.id())
                        .append("\">Edit</a></div></td></tr>\n");
            }
            html.append("</tbody></table></div>\n");
        }
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    static String form(SourceRecord source, SourceConfig config, String user, String csrf,
            String error) {
        return form(source, config, user, csrf, null, error);
    }

    static String form(SourceRecord source, SourceConfig config, String user, String csrf,
            String message, String error) {
        boolean edit = source != null;
        StringBuilder html = new StringBuilder(16384);
        html.append(AdminPageChrome.head(edit ? "kb admin edit source" : "kb admin new source"));
        html.append(AdminPageChrome.header("sources", user, csrf));
        html.append(PageChrome.breadcrumbs(List.of(
                new PageChrome.Breadcrumb("Admin", "/admin"),
                new PageChrome.Breadcrumb("Sources", "/admin/sources"),
                new PageChrome.Breadcrumb(edit ? source.name() : "New source"))));
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Admin · Source</p><h1>")
                .append(edit ? "Edit source" : "Add a source")
                .append("</h1>\n<p class=\"lead\">")
                .append(edit
                        ? "Update metadata or start a test and ingest run. Name and kind are "
                                + "immutable because documents and jobs refer to them."
                        : "Four short steps: choose the type, point to the content, set the "
                                + "search metadata and review. Advanced connector options stay "
                                + "collapsed until you need them.")
                .append("</p>\n</div>\n</section>\n");
        html.append(PageChrome.notice("success", "Source saved", message, true));
        html.append(PageChrome.notice("danger", "Could not save the source", error, true));

        html.append("<form method=\"post\" action=\"/admin/sources\" class=\"source-form\" ")
                .append("data-source-form>\n");
        hidden(html, csrf);
        if (edit) {
            hidden(html, "id", Long.toString(source.id()));
        }
        html.append("<ol class=\"wizard-steps\">\n");

        html.append("<li class=\"wizard-step\"><div class=\"wizard-step-head\">")
                .append("<span class=\"wizard-step-number\" aria-hidden=\"true\"></span>")
                .append("<div><p class=\"wizard-step-title\">Type and identity</p>")
                .append("<p class=\"wizard-step-desc\">What kind of source is it, and how ")
                .append("should it be named in search and jobs?</p></div></div>")
                .append("<div class=\"wizard-grid\">\n");
        html.append("<label>Kind<span class=\"field-hint\">Connector used to discover and ")
                .append("fetch documents.</span><select name=\"kind\" id=\"source-kind\"")
                .append(edit ? " disabled" : "").append(" data-source-kind>");
        for (SourceKind kind : SourceKind.values()) {
            html.append("<option value=\"").append(kind.name()).append("\" data-hint=\"")
                    .append(PageChrome.escape(kindHint(kind))).append("\" data-base-label=\"")
                    .append(PageChrome.escape(kindBaseLabel(kind))).append("\" data-base-placeholder=\"")
                    .append(PageChrome.escape(kindPlaceholder(kind))).append("\"");
            if (edit ? kind == source.kind() : kind == SourceKind.PDF_DIR) {
                html.append(" selected");
            }
            html.append('>').append(kind.name()).append("</option>");
        }
        html.append("</select></label>\n");
        html.append("<label>Name<span class=\"field-hint\">Stable identifier; used by jobs ")
                .append("and the source parameter.<span class=\"field-required\"> *</span></span>")
                .append("<input name=\"name\" id=\"source-name\" required value=\"")
                .append(PageChrome.escape(edit ? source.name() : "")).append("\"")
                .append(edit ? " readonly aria-readonly=\"true\"" : "").append("></label>\n");
        html.append("<label>License tag<span class=\"field-hint\">Required. It overrides sidecar ")
                .append("metadata and appears in the search filter.<span class=\"field-required\">")
                .append(" *</span></span><input name=\"licenseTag\" id=\"source-license\" required value=\"")
                .append(PageChrome.escape(edit ? source.licenseTag() : "COMPANY_INTERNAL"))
                .append("\"></label>\n");
        html.append("</div></li>\n");

        html.append("<li class=\"wizard-step\"><div class=\"wizard-step-head\">")
                .append("<span class=\"wizard-step-number\" aria-hidden=\"true\"></span>")
                .append("<div><p class=\"wizard-step-title\">Location and discovery</p>")
                .append("<p class=\"wizard-step-desc\">Where the connector reads from and how ")
                .append("deep it searches.</p></div></div>")
                .append("<div class=\"wizard-grid\">\n");
        html.append("<label><span id=\"source-base-label\">")
                .append(PageChrome.escape(edit ? kindBaseLabel(source.kind())
                        : kindBaseLabel(SourceKind.PDF_DIR)))
                .append("</span><span class=\"field-hint\" id=\"source-base-hint\">")
                .append("Use a path inside the container, not a path on your workstation.")
                .append("</span><input name=\"baseUri\" id=\"source-base\" value=\"")
                .append(PageChrome.escape(edit ? source.baseUri() : "")).append("\" placeholder=\"")
                .append(PageChrome.escape(edit ? kindPlaceholder(source.kind())
                        : kindPlaceholder(SourceKind.PDF_DIR)))
                .append("\"></label>\n");
        html.append("<label class=\"checkbox-field\"><input type=\"checkbox\" name=\"recursive\" ")
                .append("value=\"true\"");
        if (config.recursiveEnabled()) {
            html.append(" checked");
        }
        html.append("><span><strong>Recursive discovery</strong><span class=\"field-hint\">")
                .append("Include subdirectories (directory sources) or follow links within ")
                .append("the configured scope.</span></span></label>\n");
        html.append("</div></li>\n");

        html.append("<li class=\"wizard-step\"><div class=\"wizard-step-head\">")
                .append("<span class=\"wizard-step-number\" aria-hidden=\"true\"></span>")
                .append("<div><p class=\"wizard-step-title\">Search metadata</p>")
                .append("<p class=\"wizard-step-desc\">Optional values that power the product, ")
                .append("version and language filters.</p></div></div>")
                .append("<div class=\"wizard-grid\">\n");
        html.append("<label>Product<span class=\"field-hint\">Canonical product key, for ")
                .append("example <code>db2</code> or <code>cics</code>.</span>")
                .append("<input name=\"product\" id=\"source-product\" value=\"")
                .append(PageChrome.escape(config.product())).append("\" placeholder=\"db2\">")
                .append("</label>\n");
        html.append("<label>Version<span class=\"field-hint\">Optional product version shown ")
                .append("next to the product in results.</span><input name=\"version\" ")
                .append("value=\"").append(PageChrome.escape(config.version())).append("\"></label>\n");
        html.append("<label>Language<span class=\"field-hint\">ISO language code such as ")
                .append("<code>en</code>; used by the language filter.</span>")
                .append("<input name=\"lang\" value=\"").append(PageChrome.escape(config.lang()))
                .append("\"></label>\n");
        html.append("</div></li>\n");

        html.append("<li class=\"wizard-step\"><div class=\"wizard-step-head\">")
                .append("<span class=\"wizard-step-number\" aria-hidden=\"true\"></span>")
                .append("<div><p class=\"wizard-step-title\">Review and enable</p>")
                .append("<p class=\"wizard-step-desc\">Enable the source now or keep it paused. ")
                .append("Saving never deletes existing documents.</p></div></div>")
                .append("<div class=\"wizard-grid\">\n");
        html.append("<label class=\"checkbox-field\"><input type=\"checkbox\" name=\"enabled\" ")
                .append("value=\"true\"");
        if (!edit || source.enabled()) {
            html.append(" checked");
        }
        html.append("><span><strong>Source enabled</strong><span class=\"field-hint\">")
                .append("Disabled sources are skipped by scheduled and all-source ingests.</span>")
                .append("</span></label>\n");
        html.append("</div>\n")
                .append("<details class=\"details-panel\"><summary>Advanced connector configuration ")
                .append("<span class=\"summary-hint\">JSON</span></summary>")
                .append("<div class=\"details-body\"><p class=\"field-hint\">Optional. The ")
                .append("structured product, version, language and recursive fields above are ")
                .append("merged into this object on save. Invalid JSON blocks the save.</p>")
                .append("<label>Advanced config JSON<textarea name=\"configJson\" rows=\"7\" ")
                .append("spellcheck=\"false\" data-config-json>")
                .append(PageChrome.escape(edit ? source.configJson() : "{}"))
                .append("</textarea></label>")
                .append("<p class=\"field-hint text-danger\" data-config-json-error ")
                .append("role=\"alert\" hidden></p>")
                .append("</div></details>\n")
                .append("<div class=\"form-actions\">")
                .append("<button class=\"btn btn-primary\" type=\"submit\">Save source</button> ")
                .append("<a class=\"btn btn-ghost\" href=\"/admin/sources\">Cancel</a>")
                .append("</div></li>\n");
        html.append("</ol>\n</form>\n");
        html.append("<p id=\"source-kind-hint\" class=\"metric-hint\" aria-live=\"polite\">")
                .append(PageChrome.escape(kindHint(edit ? source.kind() : SourceKind.PDF_DIR)))
                .append("</p>\n");
        if (edit) {
            actions(html, source, csrf);
        }
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static void actions(StringBuilder html, SourceRecord source, String csrf) {
        html.append("<section class=\"card\" aria-labelledby=\"source-actions-title\">")
                .append("<div class=\"card-header\"><div><h2 id=\"source-actions-title\">")
                .append("Test and ingest</h2><p class=\"card-subtitle\">Test reads, parses and ")
                .append("chunks documents without writing to Derby or Lucene. Ingest writes ")
                .append("the source into the knowledge base.</p></div></div>\n");
        html.append("<div class=\"admin-quick-actions\">\n");
        html.append("<article class=\"admin-action-card\"><h3>Test / preflight</h3>")
                .append("<p>Inspect a bounded sample before writing anything.</p>")
                .append("<form method=\"post\" action=\"/admin/sources/").append(source.id())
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
        html.append(">Run preflight</button>");
        if (!source.enabled()) {
            html.append("<span class=\"field-hint\">Enable the source to test it.</span>");
        }
        html.append("</form></article>\n");
        html.append("<article class=\"admin-action-card\"><h3>Ingest now</h3>")
                .append("<p>Incremental ingest skips unchanged raw bytes. A full rescan ")
                .append("re-parses and re-chunks every document.</p>")
                .append("<form method=\"post\" action=\"/admin/sources/").append(source.id())
                .append("/ingest\" class=\"admin-form\" data-confirm-form ")
                .append("data-confirm=\"Start a full rescan for this source?\">");
        hidden(html, csrf);
        html.append("<label class=\"checkbox\"><input type=\"checkbox\" name=\"fullRescan\" ")
                .append("value=\"true\" data-confirm-toggle> Full rescan</label>\n")
                .append("<button type=\"submit\">Start ingest</button></form></article>\n");
        html.append("<article class=\"admin-action-card\"><h3>")
                .append(source.enabled() ? "Pause this source" : "Resume this source")
                .append("</h3><p>")
                .append(source.enabled()
                        ? "Stops new ingest runs. Existing documents stay searchable."
                        : "Lets scheduled and all-source ingests include this source again.")
                .append("</p><form method=\"post\" action=\"/admin/sources/").append(source.id())
                .append(source.enabled() ? "/disable" : "/enable")
                .append("\" class=\"admin-form\">");
        hidden(html, csrf);
        html.append("<button type=\"submit\">")
                .append(source.enabled() ? "Disable source" : "Enable source")
                .append("</button></form></article>\n");
        html.append("</div></section>\n");
    }

    private static String kindHint(SourceKind kind) {
        if (kind == null) {
            return "";
        }
        return switch (kind) {
            case PDF_DIR -> "Reads PDF manuals from a local directory. Layout-aware extraction "
                    + "keeps columns, tables and diagrams.";
            case HTML_DIR -> "Reads local HTML files from a directory.";
            case DOC_DIR -> "Reads a mixed local directory; supported file types are detected "
                    + "automatically.";
            case GIT_REPO -> "Clones or updates a Git repository and ingests supported files.";
            case PUBLIC_WEB -> "Fetches public web pages from an explicit start URL.";
            case SITE_CRAWL -> "Crawls a same-origin site from a start URL, bounded by depth "
                    + "and page limits.";
            case CONFLUENCE -> "Reads pages from a Confluence space.";
            case IBM_DOCS -> "Reads IBM documentation through the dedicated IBM connector.";
            default -> "Connector-specific source.";
        };
    }

    private static String kindBaseLabel(SourceKind kind) {
        if (kind == null) {
            return "Base URI / local path";
        }
        return switch (kind) {
            case PDF_DIR, HTML_DIR, DOC_DIR -> "Local directory inside the container";
            case GIT_REPO -> "Git repository URL";
            case PUBLIC_WEB -> "Start URL";
            case SITE_CRAWL -> "Start URL";
            case CONFLUENCE -> "Confluence base URL";
            case IBM_DOCS -> "IBM documentation base URL";
            default -> "Base URI / local path";
        };
    }

    private static String kindPlaceholder(SourceKind kind) {
        if (kind == null) {
            return "/documents/ibm/db2";
        }
        return switch (kind) {
            case PDF_DIR, HTML_DIR, DOC_DIR -> "/documents/ibm/db2";
            case GIT_REPO -> "https://git.example/team/docs.git";
            case PUBLIC_WEB -> "https://docs.example/manuals";
            case SITE_CRAWL -> "https://docs.example/";
            case CONFLUENCE -> "https://confluence.example";
            case IBM_DOCS -> "https://www.ibm.com/docs/";
            default -> "/documents/source";
        };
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
