package org.example.kb.web;

import java.util.Map;

import org.example.kb.config.RuntimeStatus;
import org.example.kb.search.StatsService.KbStats;
import org.springframework.web.util.HtmlUtils;

/**
 * Minimal, dependency-free HTML for the read-only status page. No JavaScript, no
 * external assets and no template engine; every dynamic value is HTML-escaped.
 */
public final class StatusPageRenderer {

    private StatusPageRenderer() {
    }

    /**
     * @param stats      nullable; the page keeps rendering when stats are unavailable
     * @param statsError nullable; shown escaped when {@code stats} is null
     */
    public static String render(RuntimeStatus status, KbStats stats, String statsError) {
        String state = status.status().name();
        String css = state.toLowerCase(java.util.Locale.ROOT);
        StringBuilder html = new StringBuilder(6144);
        html.append("""
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex">
                <title>kb status</title>
                <style>
                :root { color-scheme: light dark; }
                * { box-sizing: border-box; }
                body { margin: 0; background: #f5f6f8; color: #1b1f24;
                  font-family: system-ui, -apple-system, "Segoe UI", sans-serif; line-height: 1.55; }
                main { max-width: 62rem; margin: 0 auto; padding: 2rem 1.25rem 3rem; }
                h1 { margin: 0 0 .25rem; font-size: 1.55rem; }
                h2 { margin: 0 0 .75rem; font-size: 1.05rem; }
                p { margin: .4rem 0; }
                .muted { color: #5c6672; font-size: .9rem; }
                .card { background: #ffffff; border: 1px solid #dfe3e8; border-radius: .65rem;
                  padding: 1.1rem 1.2rem; margin-top: 1rem; }
                .badge { display: inline-block; padding: .15rem .6rem; border-radius: 999px;
                  font-weight: 700; letter-spacing: .02em; }
                .ready { background: #e6f4ea; color: #1e6b34; }
                .degraded { background: #fff4e5; color: #8a4b00; }
                .down { background: #fde8e8; color: #9b1c1c; }
                ul { margin: .3rem 0 .3rem 1.2rem; padding: 0; }
                table { width: 100%; border-collapse: collapse; font-size: .92rem; }
                th, td { text-align: left; padding: .3rem .5rem; border-bottom: 1px solid #eceff2;
                  vertical-align: top; word-break: break-word; }
                th { width: 15rem; font-weight: 600; color: #3c4650; }
                dl { display: grid; grid-template-columns: max-content 1fr; gap: .25rem 1rem; margin: 0; }
                dt { color: #3c4650; }
                dd { margin: 0; font-variant-numeric: tabular-nums; }
                code { font-family: ui-monospace, "SFMono-Regular", Consolas, monospace;
                  font-size: .9em; background: #f0f2f5; padding: .05rem .25rem; border-radius: .25rem; }
                .warn { color: #8a4b00; }
                footer { margin-top: 1.5rem; }
                </style>
                <style>
                """);
        html.append(PageChrome.NAV_CSS);
        html.append("""
                </style>
                </head>
                <body>
                <main>
                """);
        html.append(PageChrome.nav());
        html.append("""
                <h1>kb <span class="muted">/ status</span></h1>
                <p class="muted">Read-only runtime view of Derby, Lucene and the index. No actions are available here.</p>
                """);

        html.append("<section class=\"card\">\n<h2>Status: <span class=\"badge ")
                .append(css).append("\">").append(escape(state)).append("</span></h2>\n");
        Object checkedAt = status.details().get("checked_at");
        if (checkedAt != null) {
            html.append("<p class=\"muted\">Checked at ").append(escape(String.valueOf(checkedAt)))
                    .append("</p>\n");
        }
        html.append("<h2 style=\"margin-top:1rem\">Next step</h2>\n<p>")
                .append(escape(status.nextStep())).append("</p>\n</section>\n");

        html.append("<section class=\"card\">\n<h2>Reasons</h2>\n");
        if (status.reasons().isEmpty()) {
            html.append("<p>None.</p>\n");
        } else {
            html.append("<ul>\n");
            for (String reason : status.reasons()) {
                html.append("<li>").append(escape(reason)).append("</li>\n");
            }
            html.append("</ul>\n");
        }
        html.append("</section>\n");

        html.append("<section class=\"card\">\n<h2>Counts</h2>\n");
        if (stats == null) {
            html.append("<p class=\"warn\">Stats unavailable");
            if (statsError != null && !statsError.isBlank()) {
                html.append(": ").append(escape(statsError));
            }
            html.append(".</p>\n");
        } else {
            html.append("<dl>\n");
            count(html, "Documents", stats.documents());
            count(html, "Chunks (Derby)", stats.chunks());
            count(html, "Chunks (Lucene)", stats.indexedChunks());
            count(html, "Derby rev", stats.derbyRev());
            count(html, "Lucene generation", stats.luceneGen());
            count(html, "Queries logged", stats.queryCount());
            count(html, "Embedded chunks", stats.embeddedChunks());
            count(html, "Sources", stats.sources() == null ? 0 : stats.sources().size());
            html.append("<dt>Embeddings</dt><dd>")
                    .append(escape(stats.embeddingAvailable()
                            ? "available (" + stats.embeddingModel() + ")"
                            : "unavailable; keyword search only"))
                    .append("</dd>\n");
            if (stats.indexedAt() != null) {
                html.append("<dt>Indexed at</dt><dd>")
                        .append(escape(stats.indexedAt().toString())).append("</dd>\n");
            }
            html.append("</dl>\n");
        }
        html.append("</section>\n");

        html.append("<section class=\"card\">\n<h2>Details</h2>\n<table>\n<tbody>\n");
        status.details().entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(entry -> html.append("<tr><th>").append(escape(entry.getKey()))
                        .append("</th><td>").append(escape(String.valueOf(entry.getValue())))
                        .append("</td></tr>\n"));
        html.append("</tbody>\n</table>\n</section>\n");

        html.append("""
                <footer class="muted">
                <p>Same source as <code>--kb.mode=status</code> and the MCP tool <code>kb_health</code>.
                Refresh the page to re-check. Health endpoint: <code>/actuator/health</code>.</p>
                </footer>
                </main>
                </body>
                </html>
                """);
        return html.toString();
    }

    private static void count(StringBuilder html, String label, long value) {
        html.append("<dt>").append(escape(label)).append("</dt><dd>")
                .append(value).append("</dd>\n");
    }

    private static String escape(String value) {
        return HtmlUtils.htmlEscape(value == null ? "" : value);
    }
}
