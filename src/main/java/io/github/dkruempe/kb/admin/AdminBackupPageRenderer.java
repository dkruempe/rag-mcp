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
        html.append("<section class=\"card\"><div class=\"card-header\"><div><h2>Backups</h2>")
                .append("<p class=\"card-subtitle\">Backups live under KB_HOME/backup and ")
                .append("survive container restarts.</p></div></div>\n");
        if (message != null && !message.isBlank()) {
            html.append("<div class=\"callout callout-info\"><div class=\"callout-body\"><p>")
                    .append(PageChrome.escape(message)).append("</p></div></div>\n");
        }
        html.append("<form method=\"post\" action=\"/admin/backups\" class=\"inline-form\">");
        hidden(html, csrf);
        html.append("<button type=\"submit\">Create backup</button></form>\n");
        html.append("<p class=\"metric-hint\">The UI creates and verifies online database ")
                .append("backups. Restore and restore drills remain CLI-only; starting or ")
                .append("stopping the container is a Docker/Compose action.</p>\n");
        if (backups.isEmpty()) {
            html.append("<p class=\"empty-state\">No backups found.</p>\n");
        } else {
            html.append("<div class=\"table-wrap\"><table class=\"data-table\"><thead><tr>")
                    .append("<th>Name</th><th>Modified</th><th>Size</th><th>Status</th>")
                    .append("<th></th></tr></thead><tbody>\n");
            for (AdminBackupService.BackupEntry backup : backups) {
                html.append("<tr><td>").append(PageChrome.escape(backup.name()))
                        .append("</td><td>").append(PageChrome.escape(backup.modified().toString()))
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
