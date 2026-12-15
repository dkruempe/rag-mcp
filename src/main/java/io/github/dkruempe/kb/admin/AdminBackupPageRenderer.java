package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.web.PageChrome;
import org.springframework.web.util.UriUtils;

import java.nio.charset.StandardCharsets;
import java.util.List;

final class AdminBackupPageRenderer {

    private AdminBackupPageRenderer() {
    }

    static String render(List<AdminBackupService.BackupEntry> backups, String user,
            String csrf, String message) {
        StringBuilder html = new StringBuilder(8192);
        html.append(AdminPageChrome.head("kb admin backups"));
        html.append(AdminPageChrome.header("backups", user, csrf));
        html.append("<section class=\"page-head\">\n<div class=\"page-head-copy\">\n")
                .append("<p class=\"eyebrow\">Admin</p><h1>Backups</h1>\n")
                .append("<p class=\"lead\">Create and verify online backups. A backup is only ")
                .append("useful when it has been restored at least once; restore remains a ")
                .append("CLI action and needs the service stopped.</p>\n")
                .append("</div>\n<div class=\"page-head-actions\">\n")
                .append("<form method=\"post\" action=\"/admin/backups\" class=\"inline-form\">");
        hidden(html, csrf);
        html.append("<button class=\"btn btn-primary\" type=\"submit\">Create backup</button>")
                .append("</form>\n</div>\n</section>\n");
        html.append(PageChrome.notice("success", null, message, true));
        html.append("<section class=\"card\"><div class=\"admin-section-head\"><div>")
                .append("<h2>Available backups</h2><p class=\"card-subtitle\">Stored under ")
                .append("KB_HOME/backup and surviving container restarts. Verify checks the ")
                .append("manifest checksums; it does not restore anything.</p></div></div>\n");
        if (backups.isEmpty()) {
            html.append("<div class=\"empty-state\"><p>No backups found.</p>")
                    .append("<p class=\"empty-actions\">Create the first backup with the ")
                    .append("button above.</p></div>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\">")
                    .append("<caption class=\"visually-hidden\">Backups</caption><thead><tr>")
                    .append("<th scope=\"col\">Name</th><th scope=\"col\">Modified</th>")
                    .append("<th scope=\"col\">Size</th><th scope=\"col\">Status</th>")
                    .append("<th scope=\"col\">Action</th></tr></thead><tbody>\n");
            for (AdminBackupService.BackupEntry backup : backups) {
                html.append("<tr><td><span class=\"cell-title\">")
                        .append(PageChrome.escape(backup.name())).append("</span></td><td>")
                        .append(PageChrome.escape(backup.modified().toString()))
                        .append("</td><td>").append(bytes(backup.bytes()))
                        .append("</td><td>")
                        .append(PageChrome.badge(backup.valid() ? "COMPLETED" : "FAILED"))
                        .append("</td><td><form method=\"post\" action=\"/admin/backups/")
                        .append(UriUtils.encodePathSegment(backup.name(), StandardCharsets.UTF_8))
                        .append("/verify\" ")
                        .append("class=\"inline-form\">");
                hidden(html, csrf);
                html.append("<button class=\"button-link\" type=\"submit\">Verify</button>")
                        .append("</form></td></tr>\n");
            }
            html.append("</tbody></table></div>\n");
        }
        html.append("</section>\n");

        html.append("<section class=\"card\" aria-labelledby=\"restore-title\">")
                .append("<div class=\"card-header\"><div><h2 id=\"restore-title\">Restore and ")
                .append("drills</h2><p class=\"card-subtitle\">Restore is deliberately not a ")
                .append("button in this process: the live database cannot be swapped safely ")
                .append("while serve is running.</p></div></div>\n")
                .append("<ol class=\"hint-list\">\n")
                .append("<li>Stop the service and the container first (Docker/Compose action).</li>\n")
                .append("<li>Restore on the host: <code>java -jar target/kb.jar ")
                .append("--kb.home=./data --kb.mode=restore --kb.restore-from=&lt;bundle&gt;</code>")
                .append("</li>\n")
                .append("<li>Rebuild the derived index with <code>--kb.mode=rebuild-index</code>, ")
                .append("then run <code>--kb.mode=doctor</code>.</li>\n")
                .append("<li>Verify the backup without stopping serve: ")
                .append("<code>--kb.mode=verify-backup --kb.restore-from=&lt;bundle&gt;</code></li>\n")
                .append("</ol>\n")
                .append("<p class=\"metric-hint\">The UI creates and verifies online database ")
                .append("backups. Restore and restore drills remain CLI-only; starting or ")
                .append("stopping the container is a Docker/Compose action. See ")
                .append("<code>docs/BACKUP.md</code> for the full drill.</p>\n")
                .append("</section>\n");
        html.append(AdminPageChrome.footer());
        return html.toString();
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

    private static void hidden(StringBuilder html, String csrf) {
        if (csrf != null && !csrf.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrf)).append("\">\n");
        }
    }
}
