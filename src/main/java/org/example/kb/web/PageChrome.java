package org.example.kb.web;

import org.springframework.web.util.HtmlUtils;

/**
 * Shared building blocks for the dependency-free read-only HTML pages: navigation,
 * escaping and query-string encoding. No JavaScript, CSS framework or external asset.
 */
final class PageChrome {

    static final String NAV_CSS = """
            .nav { display: flex; flex-wrap: wrap; gap: 1rem; margin: 0 0 1.25rem;
              font-size: .95rem; }
            .nav a { color: #245b9c; text-decoration: none; }
            .nav a:hover, .nav a:focus { text-decoration: underline; }
            """;

    private PageChrome() {
    }

    static String nav() {
        return """
                <nav class="nav" aria-label="Pages">
                <a href="/">Home</a>
                <a href="/dashboard">Dashboard</a>
                <a href="/status">Status</a>
                <a href="/search">Search</a>
                </nav>
                """;
    }

    static String escape(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value);
    }
}
