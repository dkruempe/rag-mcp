package io.github.dkruempe.kb.web;

import java.util.List;
import java.util.Locale;

import org.springframework.web.util.HtmlUtils;

/**
 * Shared server-rendered layout and HTML helpers for the read-only web UI.
 *
 * <p>The intended usage from a page renderer is:</p>
 *
 * <pre>{@code
 * StringBuilder html = new StringBuilder(8192);
 * html.append(PageChrome.head("kb dashboard"));
 * html.append(PageChrome.header("dashboard"));
 * html.append("<main id=\"main\" class=\"site-main\">\n");
 * // ... page content ...
 * html.append("</main>\n");
 * html.append(PageChrome.footer());
 * html.append("</body>\n</html>\n");
 * }</pre>
 *
 * <p>Layout contract:</p>
 * <ul>
 *   <li>{@link #head(String)} opens the document and links the shared
 *       {@code /assets/app.css} and deferred {@code /assets/app.js}.</li>
 *   <li>{@link #header(String)} renders the brand, primary navigation, theme
 *       toggle and mobile navigation button. Pass the active key:
 *       {@code "dashboard"}, {@code "status"}, {@code "search"},
 *       {@code "documents"}, or {@code ""}/{@code null} for none.</li>
 *   <li>{@link #footer()} renders the small read-only footer and closes no tags.</li>
 *   <li>{@link #escape(String)} escapes every dynamic value. {@link #badge(String)}
 *       and {@link #metricCard(String, String, String)} escape their own
 *       arguments and return trusted HTML.</li>
 * </ul>
 *
 * <p>The layout stays fully usable without JavaScript; the script only adds a
 * persisted theme toggle, a mobile menu, copy-citation buttons and optional
 * table row links. No inline event handlers are emitted.</p>
 */
public final class PageChrome {

    private static final List<NavItem> NAV_ITEMS = List.of(
            new NavItem("dashboard", "Dashboard", "/dashboard"),
            new NavItem("search", "Search", "/search"),
            new NavItem("documents", "Documents", "/documents"),
            new NavItem("status", "Status", "/status"));

    private PageChrome() {
    }

    /**
     * Opens the HTML document, sets an escaped title, and links the shared
     * stylesheet and deferred script. The returned string ends with the opening
     * {@code <body>} tag and a skip link; callers append {@link #header(String)}
     * next and close the document with {@code </body></html>} after
     * {@link #footer()}.
     *
     * @param title page title, escaped; {@code "kb"} when blank
     * @return trusted HTML: doctype through the opening body tag
     */
    public static String head(String title) {
        String safeTitle = escape(title == null || title.isBlank() ? "kb" : title);
        return """
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">
                <meta name="robots" content="noindex">
                <meta name="color-scheme" content="light dark">
                <meta name="theme-color" content="#1d4ed8" media="(prefers-color-scheme: light)">
                <meta name="theme-color" content="#0b1220" media="(prefers-color-scheme: dark)">
                <meta name="format-detection" content="telephone=no">
                <meta name="apple-mobile-web-app-capable" content="yes">
                <meta name="apple-mobile-web-app-status-bar-style" content="black-translucent">
                <meta name="apple-mobile-web-app-title" content="kb">
                <meta name="mobile-web-app-capable" content="yes">
                <title>%s</title>
                <link rel="manifest" href="/assets/manifest.webmanifest">
                <link rel="apple-touch-icon" sizes="180x180" href="/assets/icon-180.png">
                <link rel="icon" type="image/svg+xml" href="/assets/favicon.svg">
                <link rel="icon" type="image/png" sizes="192x192" href="/assets/icon-192.png">
                <link rel="stylesheet" href="/assets/app.css">
                <script defer src="/assets/app.js"></script>
                </head>
                <body>
                <a class="skip-link" href="#main">Skip to content</a>
                """.formatted(safeTitle);
    }

    /**
     * Renders the sticky site header: brand, primary navigation, theme toggle and
     * a mobile navigation button. The current page receives
     * {@code class="nav-link is-active"} and {@code aria-current="page"}.
     *
     * @param active active navigation key: {@code dashboard}, {@code status},
     *               {@code search}, or blank for none
     * @return trusted HTML for the complete {@code <header>} element
     */
    public static String header(String active) {
        String key = active == null ? "" : active.strip().toLowerCase(Locale.ROOT);
        StringBuilder html = new StringBuilder(2048);
        html.append("""
                <header class="site-header">
                <div class="header-inner">
                <a class="brand" href="/" aria-label="kb home">
                <span class="brand-mark" aria-hidden="true">kb</span>
                <span class="brand-text"><span class="brand-name">kb</span><span class="brand-tag">local knowledge base</span></span>
                </a>
                <nav id="site-nav" class="site-nav" aria-label="Main">
                """);
        for (NavItem item : NAV_ITEMS) {
            boolean current = item.key().equals(key);
            html.append("<a class=\"nav-link");
            if (current) {
                html.append(" is-active");
            }
            html.append("\" href=\"").append(item.href()).append('"');
            if (current) {
                html.append(" aria-current=\"page\"");
            }
            html.append('>').append(item.label()).append("</a>\n");
        }
        html.append("""
                </nav>
                <div class="header-actions">
                <button class="theme-toggle icon-button" type="button" data-theme-toggle aria-pressed="false" title="Switch color theme">
                <svg class="icon icon-sun" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" aria-hidden="true" focusable="false"><circle cx="12" cy="12" r="4"/><path d="M12 2v2M12 20v2M4.93 4.93l1.42 1.42M17.66 17.66l1.41 1.41M2 12h2M20 12h2M4.93 19.07l1.42-1.42M17.66 6.34l1.41-1.41"/></svg>
                <svg class="icon icon-moon" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" focusable="false"><path d="M21 12.8A8.5 8.5 0 1 1 11.2 3a7 7 0 0 0 9.8 9.8Z"/></svg>
                <span class="visually-hidden" data-theme-label>Switch color theme</span>
                </button>
                <button class="nav-toggle" type="button" data-nav-toggle aria-expanded="false" aria-controls="site-nav">
                <span class="nav-toggle-box" aria-hidden="true"></span>
                <span class="visually-hidden">Toggle navigation</span>
                </button>
                </div>
                </div>
                </header>
                """);
        return html.toString();
    }

    /**
     * Renders the read-only site footer. It deliberately contains no version
     * number or environment details, only the product note and safe links.
     *
     * @return trusted HTML for the complete {@code <footer>} element
     */
    public static String footer() {
        return """
                <footer class="site-footer">
                <div class="footer-inner">
                <p class="footer-brand"><span class="brand-mark brand-mark-sm" aria-hidden="true">kb</span><span>kb &middot; local knowledge base</span></p>
                <nav class="footer-nav" aria-label="Footer">
                <a href="/dashboard">Dashboard</a>
                <a href="/search">Search</a>
                <a href="/documents">Documents</a>
                <a href="/status">Status</a>
                <a href="/actuator/health">Health</a>
                </nav>
                <p class="footer-note">Read-only, server-rendered view. Refresh the page to re-check runtime state.</p>
                </div>
                </footer>
                """;
    }

    /**
     * Escapes a dynamic value for HTML text or a quoted attribute. {@code null}
     * becomes an empty string.
     *
     * @param value untrusted value
     * @return escaped text safe to append to the page
     */
    public static String escape(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value);
    }

    /**
     * Renders a compact breadcrumb trail. The last entry is plain text; earlier
     * entries link to their {@code href}. A {@code null} href renders a plain
     * label. No {@code aria-current} is emitted so pages that intentionally have
     * no active primary navigation (the document reader) stay consistent.
     *
     * @param items ordered trail; empty input renders an empty string
     * @return trusted HTML for a {@code <nav class="breadcrumbs">}
     */
    public static String breadcrumbs(List<Breadcrumb> items) {
        if (items == null || items.isEmpty()) {
            return "";
        }
        StringBuilder html = new StringBuilder(256);
        html.append("<nav class=\"breadcrumbs\" aria-label=\"Breadcrumb\">\n");
        for (int i = 0; i < items.size(); i++) {
            Breadcrumb item = items.get(i);
            if (i > 0) {
                html.append("<span class=\"breadcrumb-sep\" aria-hidden=\"true\">/</span>");
            }
            if (item.href() != null && !item.href().isBlank()) {
                html.append("<a href=\"").append(escape(item.href())).append("\">")
                        .append(escape(item.label())).append("</a>");
            } else {
                html.append("<span class=\"breadcrumb-current\">")
                        .append(escape(item.label())).append("</span>");
            }
        }
        html.append("</nav>\n");
        return html.toString();
    }

    /**
     * Renders an inline notice. Both title and message are escaped and the tone
     * selects the existing callout styles; ambiguous tones fall back to info.
     *
     * @param tone    {@code success}, {@code warning}, {@code danger} or
     *                {@code info} (default)
     * @param title   optional short heading; omitted when blank
     * @param message message body
     * @param live    true for {@code role="status"}, false for a static note
     * @return trusted HTML for the notice, or an empty string when blank
     */
    public static String notice(String tone, String title, String message, boolean live) {
        if (message == null || message.isBlank()) {
            return "";
        }
        String css = switch (tone == null ? "" : tone.strip().toLowerCase(Locale.ROOT)) {
            case "success" -> "callout-success";
            case "warning" -> "callout-warning";
            case "danger", "error" -> "callout-danger";
            default -> "callout-info";
        };
        StringBuilder html = new StringBuilder(384);
        html.append("<section class=\"callout ").append(css).append("\" role=\"")
                .append(live ? "status" : "note").append("\">\n")
                .append("<span class=\"callout-icon\" aria-hidden=\"true\">")
                .append(switch (css) {
                    case "callout-success" -> "&#10003;";
                    case "callout-warning" -> "!";
                    case "callout-danger" -> "&times;";
                    default -> "i";
                })
                .append("</span>\n<div class=\"callout-body\">\n");
        if (title != null && !title.isBlank()) {
            html.append("<h2>").append(escape(title)).append("</h2>\n");
        }
        html.append("<p>").append(escape(message)).append("</p>\n</div>\n</section>\n");
        return html.toString();
    }

    /**
     * A breadcrumb entry. {@code href == null} renders the current, non-linked
     * position.
     */
    public record Breadcrumb(String label, String href) {
        public Breadcrumb(String label) {
            this(label, null);
        }
    }

    /**
     * Renders a status badge and escapes the label.
     *
     * <p>READY/COMPLETED/SUCCESS/ENABLED render green,
     * DEGRADED/STARTED/RUNNING render amber, DOWN/FAILED/ABANDONED render red,
     * and anything else renders neutral.</p>
     *
     * @param status status label, for example {@code RuntimeStatus.Status.name()}
     *               or a Spring Batch status; blank becomes {@code UNKNOWN}
     * @return trusted HTML for a {@code <span class="badge ...">}
     */
    public static String badge(String status) {
        String label = status == null || status.isBlank() ? "UNKNOWN" : status.strip();
        return "<span class=\"badge " + badgeClass(label) + "\">" + escape(label) + "</span>";
    }

    /**
     * Renders a metric card with no hint.
     *
     * @param label short metric name, escaped
     * @param value metric value, escaped; blank renders an "unknown" value
     * @return trusted HTML for the card
     */
    public static String metricCard(String label, String value) {
        return metricCard(label, value, null);
    }

    /**
     * Renders a metric card. All three arguments are escaped.
     *
     * @param label short metric name
     * @param value metric value; blank renders an "unknown" hint
     * @param hint  optional secondary line; omitted when blank
     * @return trusted HTML for the card
     */
    public static String metricCard(String label, String value, String hint) {
        StringBuilder html = new StringBuilder(256);
        html.append("<article class=\"metric-card\">\n")
                .append("<p class=\"metric-label\">").append(escape(label)).append("</p>\n")
                .append("<p class=\"metric-value\">");
        if (value == null || value.isBlank()) {
            html.append("<span class=\"text-muted\">unknown</span>");
        } else {
            html.append(escape(value));
        }
        html.append("</p>\n");
        if (hint != null && !hint.isBlank()) {
            html.append("<p class=\"metric-hint\">").append(escape(hint)).append("</p>\n");
        }
        html.append("</article>\n");
        return html.toString();
    }

    private static String badgeClass(String label) {
        return switch (label.toUpperCase(Locale.ROOT)) {
            case "READY", "COMPLETED", "SUCCESS", "OK", "UP", "ENABLED" -> "badge-success";
            case "DEGRADED", "WARNING", "WARN", "STARTED", "STARTING", "RUNNING",
                    "STOPPED", "STOPPING", "PENDING" -> "badge-warning";
            case "DOWN", "FAILED", "FAILURE", "ABANDONED", "ERROR" -> "badge-danger";
            default -> "badge-neutral";
        };
    }

    private record NavItem(String key, String label, String href) {
    }
}
