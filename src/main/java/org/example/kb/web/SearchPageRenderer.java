package org.example.kb.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.example.kb.domain.SearchHit;
import org.example.kb.domain.SearchResult;

/**
 * Dependency-free HTML for the read-only search page. The form uses a plain GET
 * request; there is no JavaScript and every value from the search result is escaped.
 */
public final class SearchPageRenderer {

    private SearchPageRenderer() {
    }

    /**
     * @param result nullable; when null the page only shows the form (blank query)
     *               or the escaped error message
     * @param error  nullable; a search failure that should still keep the form usable
     */
    public static String render(String query, String requestedMode, String product, String lang,
            String licenseTag, int topK, SearchResult result, String error) {
        String q = query == null ? "" : query;
        String mode = requestedMode == null || requestedMode.isBlank() ? "hybrid" : requestedMode;
        StringBuilder html = new StringBuilder(8192);
        html.append("""
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex">
                <title>kb search</title>
                <style>
                :root { color-scheme: light dark; }
                * { box-sizing: border-box; }
                body { margin: 0; background: #f5f6f8; color: #1b1f24;
                  font-family: system-ui, -apple-system, "Segoe UI", sans-serif; line-height: 1.55; }
                main { max-width: 62rem; margin: 0 auto; padding: 2rem 1.25rem 3rem; }
                h1 { margin: 0 0 .25rem; font-size: 1.55rem; }
                h2 { margin: 0 0 .75rem; font-size: 1.05rem; }
                h3 { margin: 0 0 .35rem; font-size: 1rem; }
                p { margin: .4rem 0; }
                .muted { color: #5c6672; font-size: .9rem; }
                .card { background: #ffffff; border: 1px solid #dfe3e8; border-radius: .65rem;
                  padding: 1.1rem 1.2rem; margin-top: 1rem; }
                form .grid { display: grid; grid-template-columns: repeat(auto-fit, minmax(11rem, 1fr));
                  gap: .75rem 1rem; }
                label { display: flex; flex-direction: column; gap: .25rem; font-size: .9rem;
                  color: #3c4650; }
                input, select, button { font: inherit; }
                input, select { padding: .4rem .5rem; border: 1px solid #c7ced6; border-radius: .35rem;
                  background: #ffffff; color: inherit; }
                button { margin-top: .9rem; padding: .45rem .9rem; border: 0; border-radius: .35rem;
                  background: #245b9c; color: #ffffff; cursor: pointer; }
                dl { display: grid; grid-template-columns: max-content 1fr; gap: .25rem 1rem; margin: 0; }
                dt { color: #3c4650; }
                dd { margin: 0; word-break: break-word; }
                code { font-family: ui-monospace, "SFMono-Regular", Consolas, monospace;
                  font-size: .9em; background: #f0f2f5; padding: .05rem .25rem; border-radius: .25rem; }
                .doc { border-top: 1px solid #dfe3e8; margin-top: 1.1rem; padding-top: 1rem; }
                .doc:first-of-type { border-top: 0; margin-top: 0; padding-top: 0; }
                .hit { margin-top: .9rem; }
                .hit:first-of-type { margin-top: 0; }
                .meta { color: #5c6672; font-size: .88rem; }
                .heading { font-weight: 600; }
                .snippet { white-space: pre-wrap; }
                .citation { font-size: .9rem; }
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
                <h1>kb <span class="muted">/ search</span></h1>
                <p class="muted">Read-only search over the local Derby/Lucene knowledge base. The same
                ranking and filters as the MCP tool <code>kb_search</code>.</p>
                """);

        appendForm(html, q, mode, product, lang, licenseTag, topK);

        if (error != null && !error.isBlank()) {
            html.append("<section class=\"card\">\n<h2>Search failed</h2>\n<p class=\"warn\">")
                    .append(PageChrome.escape(error)).append("</p>\n</section>\n");
        } else if (result == null) {
            if (q.isBlank()) {
                html.append("""
                        <section class="card">
                        <p>Enter a query to search the knowledge base.</p>
                        </section>
                        """);
            }
        } else {
            appendTransparency(html, result);
            if (result.hits().isEmpty()) {
                appendZeroHits(html);
            } else {
                appendHits(html, result);
            }
        }

        html.append("""
                <footer class="muted">
                <p>Hits link to a read-only document view with stable line anchors and citations.</p>
                </footer>
                </main>
                </body>
                </html>
                """);
        return html.toString();
    }

    private static void appendForm(StringBuilder html, String query, String mode, String product,
            String lang, String licenseTag, int topK) {
        html.append("<section class=\"card\">\n<form method=\"get\" action=\"/search\">\n")
                .append("<div class=\"grid\">\n");
        html.append("<label>Query\n<input type=\"search\" name=\"q\" value=\"")
                .append(PageChrome.escape(query)).append("\" required></label>\n");
        html.append("<label>Mode\n<select name=\"mode\">\n");
        modeOption(html, "hybrid", mode);
        modeOption(html, "keyword", mode);
        modeOption(html, "vector", mode);
        html.append("</select></label>\n");
        textInput(html, "product", "Product", product);
        textInput(html, "lang", "Language", lang);
        textInput(html, "license_tag", "License tag", licenseTag);
        html.append("<label>Top K\n<input type=\"number\" name=\"top_k\" min=\"1\" max=\"20\" value=\"")
                .append(topK).append("\"></label>\n");
        html.append("</div>\n<button type=\"submit\">Search</button>\n</form>\n</section>\n");
    }

    private static void modeOption(StringBuilder html, String value, String selected) {
        html.append("<option value=\"").append(value).append("\"");
        if (value.equalsIgnoreCase(selected)) {
            html.append(" selected");
        }
        html.append(">").append(value).append("</option>\n");
    }

    private static void textInput(StringBuilder html, String name, String label, String value) {
        html.append("<label>").append(label).append("\n<input type=\"text\" name=\"")
                .append(name).append("\" value=\"").append(PageChrome.escape(value))
                .append("\"></label>\n");
    }

    private static void appendTransparency(StringBuilder html, SearchResult result) {
        html.append("<section class=\"card\">\n<h2>Query</h2>\n<dl>\n");
        definition(html, "original_query", result.query());
        definition(html, "expanded_query", result.expandedQuery());
        definition(html, "mode_used", result.mode());
        definition(html, "total_matches", Long.toString(result.totalMatches()));
        definition(html, "returned", Integer.toString(result.returned()));
        definition(html, "truncated", Boolean.toString(result.truncated()));
        if (result.retrievedAt() != null) {
            definition(html, "retrieved_at", result.retrievedAt().toString());
        }
        html.append("</dl>\n</section>\n");
    }

    private static void definition(StringBuilder html, String name, String value) {
        html.append("<dt>").append(PageChrome.escape(name)).append("</dt><dd><code>")
                .append(PageChrome.escape(value)).append("</code></dd>\n");
    }

    private static void appendZeroHits(StringBuilder html) {
        html.append("""
                <section class="card">
                <h2>No hits</h2>
                <p><code>total_matches=0</code>. Try a different product or filter, or set
                <code>mode=keyword</code> to search BM25 without the vector branch.</p>
                </section>
                """);
    }

    private static void appendHits(StringBuilder html, SearchResult result) {
        Map<Long, List<SearchHit>> byDocument = new LinkedHashMap<>();
        for (SearchHit hit : result.hits()) {
            byDocument.computeIfAbsent(hit.docId(), ignored -> new ArrayList<>()).add(hit);
        }

        html.append("<section class=\"card\">\n<h2>Results</h2>\n");
        for (Map.Entry<Long, List<SearchHit>> group : byDocument.entrySet()) {
            List<SearchHit> hits = group.getValue();
            SearchHit first = hits.get(0);
            String title = first.title() == null || first.title().isBlank() ? "(untitled)" : first.title();
            html.append("<section class=\"doc\">\n<h3><a href=\"/document/")
                    .append(first.docId()).append("\">").append(PageChrome.escape(Long.toString(first.docId())))
                    .append(" &middot; ").append(PageChrome.escape(title))
                    .append("</a></h3>\n");
            for (SearchHit hit : hits) {
                appendHit(html, hit);
            }
            html.append("</section>\n");
        }
        html.append("</section>\n");
    }

    private static void appendHit(StringBuilder html, SearchHit hit) {
        html.append("<article class=\"hit\">\n");
        String product = joined(hit.product(), hit.productVersion());
        if (!product.isBlank()) {
            html.append("<p class=\"meta\">").append(PageChrome.escape(product));
            List<String> extras = new ArrayList<>();
            if (hit.sourceKind() != null && !hit.sourceKind().isBlank()) {
                extras.add(hit.sourceKind());
            }
            if (hit.lang() != null && !hit.lang().isBlank()) {
                extras.add(hit.lang());
            }
            if (hit.licenseTag() != null && !hit.licenseTag().isBlank()) {
                extras.add(hit.licenseTag());
            }
            if (!extras.isEmpty()) {
                html.append(" &middot; ").append(PageChrome.escape(String.join(" · ", extras)));
            }
            html.append("</p>\n");
        }
        if (hit.headingPath() != null && !hit.headingPath().isBlank()) {
            html.append("<p class=\"heading\">").append(PageChrome.escape(hit.headingPath()))
                    .append("</p>\n");
        }
        html.append("<p class=\"snippet\">").append(PageChrome.escape(hit.snippet()))
                .append("</p>\n<p class=\"citation\"><code>")
                .append(PageChrome.escape(hit.citation())).append("</code>");
        html.append(" &middot; <a href=\"/document/").append(hit.docId())
                .append("?lines=L").append(hit.lineStart()).append("-L").append(hit.lineEnd())
                .append("#L").append(hit.lineStart()).append("-L").append(hit.lineEnd())
                .append("\">open exact lines</a></p>\n</article>\n");
    }

    private static String joined(String first, String second) {
        String left = first == null ? "" : first.strip();
        String right = second == null ? "" : second.strip();
        if (left.isEmpty()) {
            return right;
        }
        if (right.isEmpty()) {
            return left;
        }
        return left + " " + right;
    }
}
