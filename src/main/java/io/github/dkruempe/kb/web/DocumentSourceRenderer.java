package io.github.dkruempe.kb.web;

import java.util.List;

import io.github.dkruempe.kb.domain.DocumentRecord;

/**
 * Server-rendered view of the original text source. It deliberately escapes
 * every line and shows the file as preformatted text; AsciiDoc rendering is
 * only used for search/reader excerpts, never for the raw original.
 */
final class DocumentSourceRenderer {

    static final int MAX_LINES = 20_000;

    private DocumentSourceRenderer() {
    }

    static String render(DocumentRecord document, List<String> lines, int highlightStart,
            int highlightEnd, int requestedLine, boolean truncated) {
        String title = blankTo(document.title(), "(untitled document)");
        long docId = document.id();
        int lineCount = lines.size();
        int start = Math.max(0, Math.min(lineCount, highlightStart));
        int end = Math.max(start, Math.min(lineCount, highlightEnd));
        int current = Math.max(1, Math.min(Math.max(1, lineCount), requestedLine));

        StringBuilder html = new StringBuilder(Math.min(2_000_000, 4096 + lineCount * 80));
        html.append(PageChrome.head(title + " \u00b7 source \u00b7 kb"));
        html.append(PageChrome.header(null));
        html.append("<main id=\"main\" class=\"site-main source-main\">\n");
        html.append("<header class=\"card doc-header source-header\">\n")
                .append("<div class=\"doc-header-main\">\n")
                .append("<p class=\"eyebrow\">Original source &middot; Document <code>")
                .append(docId).append("</code></p>\n")
                .append("<h1>").append(PageChrome.escape(title)).append("</h1>\n")
                .append("<p class=\"doc-byline\">")
                .append(PageChrome.escape(blankTo(document.uri(), "no URI recorded")))
                .append("</p>\n")
                .append("<p class=\"doc-meta\"><span class=\"doc-meta-item\">")
                .append("<span class=\"meta-label\">Lines</span>").append(lineCount)
                .append("</span><span class=\"doc-meta-item\">")
                .append("<span class=\"meta-label\">MIME</span>")
                .append(PageChrome.escape(blankTo(document.mime(), "unknown")))
                .append("</span></p>\n")
                .append("</div>\n")
                .append("<div class=\"doc-header-actions\">\n")
                .append("<a class=\"btn\" href=\"/document/").append(docId)
                .append("\">Back to document</a>\n")
                .append("<a class=\"btn\" href=\"/document/").append(docId)
                .append("/source/raw\" target=\"_blank\" rel=\"noopener\">Open raw file</a>\n")
                .append("</div>\n</header>\n");

        html.append("<div class=\"source-toolbar\" role=\"group\" aria-label=\"Source navigation\">\n")
                .append("<form class=\"source-line-form\" method=\"get\" action=\"/document/")
                .append(docId).append("/source\">\n")
                .append("<label for=\"source-line-input\">Go to line</label>\n")
                .append("<input id=\"source-line-input\" type=\"number\" name=\"line\" min=\"1\"")
                .append(lineCount > 0 ? " max=\"" + lineCount + "\"" : "")
                .append(" value=\"").append(current).append("\" inputmode=\"numeric\">\n")
                .append("<button class=\"btn\" type=\"submit\">Go</button>\n")
                .append("</form>\n")
                .append("<span class=\"source-hint\">Line links use <code>#L&lt;n&gt;</code> and work without JavaScript.</span>\n")
                .append("</div>\n");

        if (truncated) {
            html.append("<p class=\"callout callout-warning\" role=\"status\">")
                    .append("This source is larger than the viewer limit; only the first ")
                    .append(MAX_LINES).append(" lines are shown. Use the raw file for the rest.</p>\n");
        }

        html.append("<section class=\"card source-card\" aria-label=\"Source lines\">\n")
                .append("<ol class=\"source-lines\" start=\"1\" data-source-viewer data-line=\"")
                .append(current).append("\">\n");
        for (int i = 0; i < lines.size(); i++) {
            int number = i + 1;
            boolean highlighted = number >= start && number <= end;
            html.append("<li id=\"L").append(number).append("\" class=\"source-line");
            if (highlighted) {
                html.append(" is-highlighted");
            }
            html.append("\"><span class=\"source-line-number\" aria-hidden=\"true\">")
                    .append(number).append("</span><code>")
                    .append(PageChrome.escape(lines.get(i))).append("</code></li>\n");
        }
        html.append("</ol>\n</section>\n");
        html.append("</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
