package org.example.kb.admin;

import org.example.kb.web.PageChrome;

/** Minimal login form for the admin area. */
final class AdminLoginPageRenderer {

    private AdminLoginPageRenderer() {
    }

    static String render(String csrfToken, boolean error, boolean logout) {
        StringBuilder html = new StringBuilder(4096);
        html.append(PageChrome.head("kb admin login"));
        html.append("<main id=\"main\" class=\"site-main\">\n");
        html.append("<section class=\"card admin-login\">\n")
                .append("<p class=\"eyebrow\">kb admin</p>\n")
                .append("<h1>Sign in</h1>\n")
                .append("<p class=\"lead\">Administration is protected because it can start ")
                .append("ingestions, rebuild the index and create backups.</p>\n");
        if (error) {
            html.append("<div class=\"callout callout-danger\" role=\"alert\">")
                    .append("<div class=\"callout-body\"><p>Invalid username or password.</p>")
                    .append("</div></div>\n");
        }
        if (logout) {
            html.append("<div class=\"callout callout-success\" role=\"status\">")
                    .append("<div class=\"callout-body\"><p>Signed out.</p></div></div>\n");
        }
        html.append("<form method=\"post\" action=\"/admin/login\" class=\"admin-form\">\n")
                .append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                .append(PageChrome.escape(csrfToken)).append("\">\n")
                .append("<label>Username<input name=\"username\" autocomplete=\"username\" ")
                .append("required autofocus></label>\n")
                .append("<label>Password<input type=\"password\" name=\"password\" ")
                .append("autocomplete=\"current-password\" required></label>\n")
                .append("<button type=\"submit\">Sign in</button>\n")
                .append("</form>\n")
                .append("</section>\n</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }
}
