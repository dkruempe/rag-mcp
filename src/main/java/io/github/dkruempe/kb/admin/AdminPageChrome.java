package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.web.PageChrome;

/**
 * Shared shell for the admin pages.
 *
 * <p>The admin area gets its own sidebar so it is visually and structurally
 * distinct from the read-only knowledge base. Groups follow the operator's
 * task (operate, data, quality, system) instead of a flat row of eight tabs.
 * The shell is plain HTML and collapses to a wrapped navigation block on
 * narrow screens.</p>
 */
public final class AdminPageChrome {

    private AdminPageChrome() {
    }

    public static String head(String title) {
        return PageChrome.head(title);
    }

    public static String header(String active, String user, String csrfToken) {
        StringBuilder html = new StringBuilder(6144);
        html.append(PageChrome.header(""));
        html.append("<main id=\"main\" class=\"site-main site-main-admin\">\n");
        html.append("<div class=\"admin-shell\">\n");
        html.append("<aside class=\"admin-sidebar\" aria-label=\"Admin navigation\">\n");
        html.append("<div class=\"admin-sidebar-head\">\n")
                .append("<p class=\"eyebrow\">Administration</p>\n")
                .append("<p class=\"admin-sidebar-title\">Admin console</p>\n")
                .append("<p class=\"admin-sidebar-note\">Mutating actions are audited and run ")
                .append("one at a time.</p>\n")
                .append("</div>\n");
        html.append("<nav class=\"admin-nav\" aria-label=\"Admin sections\">\n");
        html.append("<p class=\"admin-nav-group\">Operate</p>\n");
        tab(html, active, "overview", "/admin", "Overview");
        tab(html, active, "jobs", "/admin/jobs", "Jobs");
        tab(html, active, "sources", "/admin/sources", "Sources");
        tab(html, active, "documents", "/admin/documents", "Documents");
        html.append("<p class=\"admin-nav-group\">Data</p>\n");
        tab(html, active, "backups", "/admin/backups", "Backups");
        tab(html, active, "import", "/admin/import", "Import");
        html.append("<p class=\"admin-nav-group\">Quality</p>\n");
        tab(html, active, "evals", "/admin/evals", "Evaluations");
        html.append("<p class=\"admin-nav-group\">System</p>\n");
        tab(html, active, "settings", "/admin/settings", "Settings");
        html.append("</nav>\n");
        html.append("<div class=\"admin-sidebar-foot\">\n");
        html.append("<div class=\"admin-identity\">Signed in as <strong>")
                .append(PageChrome.escape(user == null ? "admin" : user))
                .append("</strong></div>\n");
        html.append("<form method=\"post\" action=\"/admin/logout\" class=\"inline-form\">");
        if (csrfToken != null && !csrfToken.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrfToken)).append("\">");
        }
        html.append("<button type=\"submit\" class=\"button-link\">Sign out</button>")
                .append("</form>\n");
        html.append("<a class=\"button-link\" href=\"/dashboard\">Back to knowledge base</a>\n");
        html.append("</div>\n");
        html.append("</aside>\n");
        html.append("<div class=\"admin-content\">\n");
        return html.toString();
    }

    public static String footer() {
        return "</div>\n</div>\n</main>\n" + PageChrome.footer() + "</body>\n</html>\n";
    }

    private static void tab(StringBuilder html, String active, String key, String href,
            String label) {
        boolean current = key.equals(active);
        html.append("<a class=\"admin-nav-link");
        if (current) {
            html.append(" is-active");
        }
        html.append("\" href=\"").append(href).append('"');
        if (current) {
            html.append(" aria-current=\"page\"");
        }
        html.append('>').append(label).append("</a>\n");
    }
}
