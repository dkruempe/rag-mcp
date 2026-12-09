package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.web.PageChrome;

/** Sign-in page for the admin area. */
final class AdminLoginPageRenderer {

    private AdminLoginPageRenderer() {
    }

    static String render(String csrfToken, boolean error, boolean logout) {
        StringBuilder html = new StringBuilder(4096);
        html.append(PageChrome.head("kb admin login"));
        html.append(PageChrome.header(null));
        html.append("<main id=\"main\" class=\"site-main\">\n");
        html.append("<div class=\"login-shell\">\n");
        html.append("<section class=\"card login-card\">\n")
                .append("<div class=\"login-brand\">")
                .append("<span class=\"brand-mark\" aria-hidden=\"true\">kb</span>")
                .append("<span class=\"login-brand-copy\"><strong>Admin console</strong>")
                .append("<span>local knowledge base</span></span></div>\n")
                .append("<p class=\"eyebrow\">Restricted area</p>\n")
                .append("<h1>Sign in</h1>\n")
                .append("<p class=\"lead\">Administration can start ingestions, rebuild the ")
                .append("index, run evaluations and create backups. Sign in with the operator ")
                .append("account configured for this instance.</p>\n");
        if (error) {
            html.append("<div class=\"callout callout-danger\" role=\"alert\">")
                    .append("<span class=\"callout-icon\" aria-hidden=\"true\">&times;</span>")
                    .append("<div class=\"callout-body\"><h2>Sign-in failed</h2>")
                    .append("<p>Invalid username or password. Check the credentials and try ")
                    .append("again; repeated failures temporarily lock this address.</p>")
                    .append("</div></div>\n");
        }
        if (logout) {
            html.append("<div class=\"callout callout-success\" role=\"status\">")
                    .append("<span class=\"callout-icon\" aria-hidden=\"true\">&#10003;</span>")
                    .append("<div class=\"callout-body\"><h2>Signed out</h2>")
                    .append("<p>The admin session ended.</p></div></div>\n");
        }
        html.append("<form method=\"post\" action=\"/admin/login\" class=\"admin-form\">\n")
                .append("<input type=\"hidden\" name=\"_csrf\" value=\"")
                .append(PageChrome.escape(csrfToken)).append("\">\n")
                .append("<label>Username<input name=\"username\" autocomplete=\"username\" ")
                .append("required autofocus></label>\n")
                .append("<label>Password<input type=\"password\" name=\"password\" ")
                .append("autocomplete=\"current-password\" required></label>\n")
                .append("<button class=\"btn btn-primary\" type=\"submit\">Sign in</button>\n")
                .append("</form>\n")
                .append("<p class=\"login-links\"><a href=\"/dashboard\">Back to the ")
                .append("knowledge base</a><a href=\"/status\">System status</a></p>\n")
                .append("</section>\n</div>\n</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    /**
     * Generic lockout page. It does not receive the username on purpose: the
     * same page is shown for existing and unknown accounts.
     */
    static String renderRateLimited(long retryAfterSeconds) {
        long minutes = Math.max(1, (retryAfterSeconds + 59) / 60);
        StringBuilder html = new StringBuilder(2048);
        html.append(PageChrome.head("kb admin login"));
        html.append(PageChrome.header(null));
        html.append("<main id=\"main\" class=\"site-main\">\n");
        html.append("<div class=\"login-shell\">\n");
        html.append("<section class=\"card login-card\">\n")
                .append("<div class=\"login-brand\">")
                .append("<span class=\"brand-mark\" aria-hidden=\"true\">kb</span>")
                .append("<span class=\"login-brand-copy\"><strong>Admin console</strong>")
                .append("<span>local knowledge base</span></span></div>\n")
                .append("<p class=\"eyebrow\">Sign in</p>\n")
                .append("<h1>Too many attempts</h1>\n")
                .append("<div class=\"callout callout-danger\" role=\"alert\">")
                .append("<span class=\"callout-icon\" aria-hidden=\"true\">!</span>")
                .append("<div class=\"callout-body\"><h2>Temporarily locked</h2>")
                .append("<p>Too many failed sign-in attempts. Try again in about ")
                .append(minutes)
                .append(minutes == 1 ? " minute." : " minutes.")
                .append("</p></div></div>\n")
                .append("<p class=\"login-links\"><a href=\"/admin/login\">Back to the ")
                .append("sign-in page</a><a href=\"/dashboard\">Knowledge base</a></p>\n")
                .append("</section>\n</div>\n</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }
}
