package io.github.dkruempe.kb.admin;

import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.web.PageChrome;

final class AdminImportPageRenderer {

    private AdminImportPageRenderer() {
    }

    static String render(List<AdminImportService.Bundle> bundles,
            AdminImportService.Result result, String pendingId, long maxBytes,
            String targetDatabase, boolean targetSupportsDerby, String user,
            String csrf, String message, String error) {
        StringBuilder html = new StringBuilder(16384);
        html.append(AdminPageChrome.head("kb admin import"));
        html.append(AdminPageChrome.header("import", user, csrf));
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Admin · Data</p><h1>Import backup</h1>\n")
                .append("<p class=\"lead\">Upload a portable backup bundle. The live database ")
                .append("is never swapped inside this process: the container entrypoint applies ")
                .append("a pending bundle before the next JVM start and then rebuilds Lucene.")
                .append("</p>\n</div>\n</section>\n");

        if (message != null && !message.isBlank()) {
            callout(html, "callout-info", message);
        }
        if (error != null && !error.isBlank()) {
            callout(html, "callout-danger", error);
        }
        if (pendingId != null && !pendingId.isBlank()) {
            callout(html, "callout-warning", "Import " + pendingId
                    + " is pending. Restart the container to apply it: "
                    + "docker compose restart kb");
        }
        if (!targetSupportsDerby) {
            callout(html, "callout-danger", "Target database is " + targetDatabase
                    + ". The backup import supports Derby only. Set KB_DB_URL to a Derby URL "
                    + "and restart before uploading a bundle.");
        }

        html.append("<section class=\"card\" aria-labelledby=\"import-steps-title\">")
                .append("<div class=\"card-header\"><div><h2 id=\"import-steps-title\">")
                .append("How an import works</h2><p class=\"card-subtitle\">Three separate ")
                .append("steps keep the live database safe.</p></div></div>\n")
                .append("<ol class=\"hint-list\">\n")
                .append("<li><strong>Upload and validate:</strong> checks the manifest and ")
                .append("stores the bundle. Derby and Lucene are untouched.</li>\n")
                .append("<li><strong>Apply on next restart:</strong> marks the bundle pending; ")
                .append("the entrypoint swaps it before serve starts and keeps a pre-import copy.")
                .append("</li>\n")
                .append("<li><strong>Rebuild:</strong> the entrypoint rebuilds Lucene after a ")
                .append("successful swap; verify counts with <code>doctor</code>.</li>\n")
                .append("</ol></section>\n");

        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Upload bundle</h2><p class=\"card-subtitle\">")
                .append("ZIP with manifest.json and derby/kb from ")
                .append("<code>--kb.mode=export</code>. Maximum size: ")
                .append(bytes(maxBytes)).append(". Target: ")
                .append(PageChrome.escape(targetDatabase)).append(".</p></div></div>\n");
        if (targetSupportsDerby) {
            html.append("<form method=\"post\" action=\"/admin/import\" ")
                    .append("enctype=\"multipart/form-data\" class=\"admin-form\">\n");
            hidden(html, csrf);
            html.append("<label class=\"field\">Backup ZIP")
                    .append("<input type=\"file\" name=\"file\" accept=\".zip,application/zip\" required>")
                    .append("</label>\n")
                    .append("<button type=\"submit\">Upload and validate</button>\n")
                    .append("</form>\n");
        } else {
            html.append("<p class=\"empty-state\">Upload disabled for this database backend.</p>\n");
        }
        html.append("<p class=\"metric-hint\">The upload only validates the manifest and ")
                .append("stores the file. It does not touch Derby or Lucene.</p>\n")
                .append("<p class=\"metric-hint\">This GUI cannot restart its own container ")
                .append("and no Docker socket is mounted. Use Docker Desktop or ")
                .append("<code>docker compose restart kb</code> for maintenance.</p>\n")
                .append("</section>\n");

        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Uploaded bundles</h2><p class=\"card-subtitle\">")
                .append("Newest first. Applying marks the bundle pending; a container ")
                .append("restart performs the swap.</p></div></div>\n");
        if (bundles.isEmpty()) {
            html.append("<p class=\"empty-state\">No uploaded bundles.</p>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\"><thead><tr>")
                    .append("<th>File</th><th>Created</th><th>Schema</th><th>Content</th>")
                    .append("<th>Status</th><th></th></tr></thead><tbody>\n");
            for (AdminImportService.Bundle bundle : bundles) {
                AdminImportService.Manifest manifest = bundle.manifest();
                html.append("<tr><td><span class=\"cell-title\">")
                        .append(PageChrome.escape(bundle.originalName()))
                        .append("</span><span class=\"cell-sub\">")
                        .append(PageChrome.escape(shortHash(bundle.sha256())))
                        .append(" &middot; ").append(bytes(bundle.bytes()))
                        .append("</span></td><td>")
                        .append(PageChrome.escape(text(bundle.uploadedAt())))
                        .append("<span class=\"cell-sub\">")
                        .append(PageChrome.escape(text(bundle.uploadedBy())))
                        .append("</span></td><td>")
                        .append(manifest == null ? "?"
                                : PageChrome.escape(String.valueOf(manifest.schemaVersion())))
                        .append("<span class=\"cell-sub\">")
                        .append(manifest == null ? "" : PageChrome.escape(text(manifest.dbProduct())))
                        .append("</span></td><td>")
                        .append(manifest == null ? "?" : counts(manifest.counts()))
                        .append("</td><td>").append(PageChrome.badge(bundle.status()))
                        .append("</td><td class=\"nowrap\">");
                if (targetSupportsDerby && !"PENDING".equals(bundle.status())) {
                    form(html, "/admin/import/" + bundle.id() + "/pending", csrf,
                            "Apply on next restart", "button-link");
                }
                if (!"PENDING".equals(bundle.status())) {
                    form(html, "/admin/import/" + bundle.id() + "/delete", csrf,
                            "Delete", "button-link");
                }
                html.append("</td></tr>\n");
            }
            html.append("</tbody></table></div>\n");
        }
        html.append("</section>\n");

        html.append("<section class=\"card\"><div class=\"card-header\"><div>")
                .append("<h2>Last apply result</h2><p class=\"card-subtitle\">")
                .append("Written by the entrypoint before serve starts.</p></div></div>\n");
        if (result == null) {
            html.append("<p class=\"empty-state\">No import has been applied on this home yet.</p>\n");
        } else {
            html.append("<dl class=\"query-grid\">\n");
            fact(html, "Status", result.status());
            fact(html, "Import", result.id());
            fact(html, "Applied", result.appliedAt());
            fact(html, "Previous database", result.backupPath());
            fact(html, "Message", result.message());
            html.append("</dl>\n");
        }
        html.append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
    }

    private static void form(StringBuilder html, String action, String csrf, String label,
            String css) {
        html.append("<form method=\"post\" action=\"").append(action)
                .append("\" class=\"inline-form\">");
        hidden(html, csrf);
        html.append("<button type=\"submit\" class=\"").append(css).append("\">")
                .append(label).append("</button></form> ");
    }

    private static void fact(StringBuilder html, String label, String value) {
        html.append("<div class=\"query-fact\"><dt>").append(PageChrome.escape(label))
                .append("</dt><dd>").append(PageChrome.escape(text(value)))
                .append("</dd></div>\n");
    }

    private static void callout(StringBuilder html, String css, String message) {
        html.append("<div class=\"callout ").append(css).append("\"><div class=\"callout-body\">")
                .append("<p>").append(PageChrome.escape(message)).append("</p></div></div>\n");
    }

    private static void hidden(StringBuilder html, String csrf) {
        if (csrf != null && !csrf.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrf)).append("\">\n");
        }
    }

    private static String counts(Map<String, Long> counts) {
        if (counts == null || counts.isEmpty()) {
            return "?";
        }
        return PageChrome.escape("docs " + value(counts, "documents")
                + " · chunks " + value(counts, "chunks")
                + " · embeddings " + value(counts, "embeddings"));
    }

    private static String value(Map<String, Long> counts, String key) {
        Long value = counts.get(key);
        return value == null ? "?" : Long.toString(value);
    }

    private static String shortHash(String hash) {
        if (hash == null || hash.isBlank()) {
            return "no hash";
        }
        return hash.length() <= 16 ? hash : hash.substring(0, 16) + "…";
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "—" : value;
    }

    private static String bytes(long value) {
        if (value >= 1_073_741_824L) {
            return String.format(java.util.Locale.ROOT, "%.1f GiB", value / 1_073_741_824.0);
        }
        if (value >= 1_048_576L) {
            return String.format(java.util.Locale.ROOT, "%.1f MiB", value / 1_048_576.0);
        }
        return String.format(java.util.Locale.ROOT, "%.1f KiB", value / 1024.0);
    }
}
