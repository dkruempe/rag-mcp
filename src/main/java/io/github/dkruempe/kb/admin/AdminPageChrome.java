package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.web.PageChrome;

/** Shared chrome for the admin pages. */
public final class AdminPageChrome {

    private AdminPageChrome() {
    }

    public static String head(String title) {
        return PageChrome.head(title);
    }

    public static String header(String active, String user, String csrfToken) {
        StringBuilder html = new StringBuilder(4096);
        html.append(PageChrome.header(""));
        html.append("<main id=\"main\" class=\"site-main\">\n");
        html.append("<nav class=\"admin-tabs\" aria-label=\"Admin\">\n");
        tab(html, active, "overview", "/admin", "Overview");
        tab(html, active, "jobs", "/admin/jobs", "Jobs");
        tab(html, active, "sources", "/admin/sources", "Sources");
        tab(html, active, "documents", "/admin/documents", "Documents");
        tab(html, active, "backups", "/admin/backups", "Backups");
        tab(html, active, "import", "/admin/import", "Import");
        tab(html, active, "evals", "/admin/evals", "Evals");
        tab(html, active, "settings", "/admin/settings", "Settings");
        html.append("</nav>\n");
        html.append("<div class=\"admin-identity\">Signed in as <strong>")
                .append(PageChrome.escape(user == null ? "admin" : user))
                .append("</strong>");
        html.append(" <form method=\"post\" action=\"/admin/logout\" class=\"inline-form\">");
        if (csrfToken != null && !csrfToken.isBlank()) {
            html.append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                    .append(PageChrome.escape(csrfToken)).append("\">");
        }
        html.append("<button type=\"submit\" class=\"button-link\">Sign out</button>")
                .append("</form></div>\n");
        return html.toString();
    }

    public static String footer() {
        return "</main>\n" + PageChrome.footer() + "</body>\n</html>\n";
    }

    private static void tab(StringBuilder html, String active, String key, String href,
            String label) {
        boolean current = key.equals(active);
        html.append("<a class=\"admin-tab");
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
