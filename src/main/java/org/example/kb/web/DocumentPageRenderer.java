package org.example.kb.web;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.SectionRecord;
import org.example.kb.search.DocumentService.SectionDetail;

/**
 * Dependency-free HTML for the read-only document view. Sections and chunks are
 * plain text; every value is escaped and each chunk gets a stable line anchor that
 * matches the deep links produced by the search page.
 */
public final class DocumentPageRenderer {

    private DocumentPageRenderer() {
    }

    /**
     * @param outlineSections all sections known for the document, in ordinal order
     * @param bodySections    sections to render as bodies (all or just the selected one)
     * @param selectedSection nullable ordinal from {@code ?section=}
     * @param maxTokens       echoed in prev/next links
     */
    public static String render(DocumentRecord document, List<SectionDetail> outlineSections,
            List<SectionDetail> bodySections, Integer selectedSection, int maxTokens) {
        List<SectionDetail> outline = sorted(outlineSections);
        List<SectionDetail> bodies = sorted(bodySections);
        StringBuilder html = new StringBuilder(8192);
        html.append("""
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex">
                <title>kb document</title>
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
                dl { display: grid; grid-template-columns: max-content 1fr; gap: .25rem 1rem; margin: 0; }
                dt { color: #3c4650; }
                dd { margin: 0; word-break: break-word; }
                code { font-family: ui-monospace, "SFMono-Regular", Consolas, monospace;
                  font-size: .9em; background: #f0f2f5; padding: .05rem .25rem; border-radius: .25rem; }
                ul { margin: .3rem 0 .3rem 1.2rem; padding: 0; }
                li { margin: .2rem 0; }
                .outline small { color: #5c6672; }
                .section { border-top: 1px solid #dfe3e8; margin-top: 1.25rem; padding-top: 1.1rem; }
                .section:first-of-type { border-top: 0; margin-top: 0; padding-top: 0; }
                .chunk { margin-top: .9rem; }
                .chunk:first-of-type { margin-top: .4rem; }
                .meta { color: #5c6672; font-size: .88rem; }
                .text { white-space: pre-wrap; }
                .section-nav { display: flex; justify-content: space-between; gap: 1rem; margin-top: 1rem;
                  font-size: .9rem; }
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
        String title = blankTo(document.title(), "(untitled)");
        html.append("<h1>").append(PageChrome.escape(title)).append("</h1>\n")
                .append("<p class=\"muted\">Document ").append(document.id())
                .append(" &middot; read-only view with stable line anchors.</p>\n");

        appendMetadata(html, document);
        appendOutline(html, document, outline);
        appendBodies(html, document, outline, bodies, selectedSection, maxTokens);

        html.append("""
                <footer class="muted">
                <p>Anchors use <code>#Lstart-Lend</code> from the cited search hit. Use
                <code>?section=&lt;ordinal&gt;&amp;max_tokens=&lt;n&gt;</code> to focus one section.</p>
                </footer>
                </main>
                </body>
                </html>
                """);
        return html.toString();
    }

    public static String renderNotFound(String docId) {
        StringBuilder html = new StringBuilder(2048);
        html.append("""
                <!doctype html>
                <html lang="en">
                <head>
                <meta charset="utf-8">
                <meta name="viewport" content="width=device-width, initial-scale=1">
                <meta name="robots" content="noindex">
                <title>kb document not found</title>
                <style>
                :root { color-scheme: light dark; }
                body { margin: 0; background: #f5f6f8; color: #1b1f24;
                  font-family: system-ui, -apple-system, "Segoe UI", sans-serif; line-height: 1.55; }
                main { max-width: 62rem; margin: 0 auto; padding: 2rem 1.25rem 3rem; }
                h1 { margin: 0 0 .25rem; font-size: 1.55rem; }
                .muted { color: #5c6672; font-size: .9rem; }
                .card { background: #ffffff; border: 1px solid #dfe3e8; border-radius: .65rem;
                  padding: 1.1rem 1.2rem; margin-top: 1rem; }
                code { font-family: ui-monospace, "SFMono-Regular", Consolas, monospace;
                  font-size: .9em; background: #f0f2f5; padding: .05rem .25rem; border-radius: .25rem; }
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
        html.append("<h1>Document not found</h1>\n<section class=\"card\">\n")
                .append("<p>No document with id <code>").append(PageChrome.escape(docId))
                .append("</code> exists in the local knowledge base.</p>\n")
                .append("<p><a href=\"/search\">Back to search</a></p>\n</section>\n")
                .append("</main>\n</body>\n</html>\n");
        return html.toString();
    }

    private static void appendMetadata(StringBuilder html, DocumentRecord document) {
        html.append("<section class=\"card\">\n<h2>Metadata</h2>\n<dl>\n");
        definition(html, "Title", blankTo(document.title(), "(untitled)"));
        definition(html, "Product", blankTo(document.product(), "(not recorded)"));
        definition(html, "Product version", blankTo(document.productVersion(), "(not recorded)"));
        definition(html, "Language", blankTo(document.lang(), "(not recorded)"));
        definition(html, "License", blankTo(document.licenseTag(), "(not recorded)"));
        definition(html, "Status", document.status() == null ? "(unknown)" : document.status().name());
        if (document.uri() != null && !document.uri().isBlank()) {
            definition(html, "URI", document.uri());
        }
        html.append("</dl>\n</section>\n");
    }

    private static void appendOutline(StringBuilder html, DocumentRecord document,
            List<SectionDetail> outline) {
        html.append("<section class=\"card\">\n<h2>Outline</h2>\n");
        if (outline.isEmpty()) {
            html.append("<p>No sections were indexed for this document.</p>\n</section>\n");
            return;
        }
        html.append("<ul class=\"outline\">\n");
        for (SectionDetail detail : outline) {
            SectionRecord section = detail.section();
            html.append("<li>");
            Optional<ChunkRecord> firstChunk = firstChunk(detail);
            String heading = blankTo(section.headingPath(), "(untitled section)");
            if (firstChunk.isPresent()) {
                html.append("<a href=\"#").append(anchor(firstChunk.get())).append("\">")
                        .append(PageChrome.escape(heading)).append("</a>");
            } else {
                html.append(PageChrome.escape(heading));
            }
            html.append(" <small>section ").append(section.ordinal())
                    .append(" &middot; level ").append(section.level());
            if (section.pageFrom() != null || section.pageTo() != null) {
                html.append(" &middot; pages ").append(pageRange(section));
            }
            html.append("</small></li>\n");
        }
        html.append("</ul>\n</section>\n");
    }

    private static void appendBodies(StringBuilder html, DocumentRecord document,
            List<SectionDetail> outline, List<SectionDetail> bodies, Integer selectedSection,
            int maxTokens) {
        html.append("<section class=\"card\">\n<h2>Sections</h2>\n");
        if (selectedSection != null && bodies.isEmpty()) {
            html.append("<p class=\"warn\">Section ").append(selectedSection)
                    .append(" was not found in this document. <a href=\"/document/")
                    .append(document.id()).append("?max_tokens=").append(maxTokens)
                    .append("\">Show the full document</a>.</p>\n");
        } else if (bodies.isEmpty()) {
            html.append("<p>No section bodies are available for this document.</p>\n");
        } else {
            for (SectionDetail detail : bodies) {
                appendSection(html, document, outline, detail, maxTokens);
            }
        }
        html.append("</section>\n");
    }

    private static void appendSection(StringBuilder html, DocumentRecord document,
            List<SectionDetail> outline, SectionDetail detail, int maxTokens) {
        SectionRecord section = detail.section();
        html.append("<article class=\"section\">\n<h2>")
                .append(PageChrome.escape(blankTo(section.headingPath(), "(untitled section)")))
                .append("</h2>\n<p class=\"meta\">section ").append(section.ordinal())
                .append(" &middot; level ").append(section.level());
        if (section.pageFrom() != null || section.pageTo() != null) {
            html.append(" &middot; pages ").append(pageRange(section));
        }
        if (section.anchor() != null && !section.anchor().isBlank()) {
            html.append(" &middot; anchor ").append(PageChrome.escape(section.anchor()));
        }
        html.append("</p>\n");

        if (detail.chunks().isEmpty()) {
            html.append("<p class=\"muted\">No chunks are available for this section within the "
                    + "token budget.</p>\n");
        } else {
            List<ChunkRecord> chunks = new ArrayList<>(detail.chunks());
            chunks.sort(Comparator.comparingInt(ChunkRecord::ordinal));
            for (ChunkRecord chunk : chunks) {
                html.append("<div class=\"chunk\">\n<a id=\"").append(anchor(chunk))
                        .append("\"></a>\n<p class=\"meta\"><code>")
                        .append(PageChrome.escape(citation(chunk))).append("</code> &middot; lines ")
                        .append(chunk.lineStart()).append("-").append(chunk.lineEnd())
                        .append(" &middot; chunk ").append(chunk.ordinal());
                if (chunk.kind() != null) {
                    html.append(" &middot; ").append(chunk.kind().name().toLowerCase(java.util.Locale.ROOT));
                }
                html.append("</p>\n<div class=\"text\">")
                        .append(PageChrome.escape(chunk.text())).append("</div>\n</div>\n");
            }
        }

        appendSectionNav(html, document, outline, section, maxTokens);
        html.append("</article>\n");
    }

    private static void appendSectionNav(StringBuilder html, DocumentRecord document,
            List<SectionDetail> outline, SectionRecord section, int maxTokens) {
        int index = -1;
        for (int i = 0; i < outline.size(); i++) {
            if (outline.get(i).section().ordinal() == section.ordinal()) {
                index = i;
                break;
            }
        }
        html.append("<nav class=\"section-nav\" aria-label=\"Section navigation\">\n");
        if (index > 0) {
            html.append("<span>").append(sectionLink(document, outline.get(index - 1), maxTokens,
                    "&larr; Previous section")).append("</span>\n");
        } else {
            html.append("<span></span>\n");
        }
        if (index >= 0 && index + 1 < outline.size()) {
            html.append("<span>").append(sectionLink(document, outline.get(index + 1), maxTokens,
                    "Next section &rarr;")).append("</span>\n");
        } else {
            html.append("<span></span>\n");
        }
        html.append("</nav>\n");
    }

    private static String sectionLink(DocumentRecord document, SectionDetail detail, int maxTokens,
            String label) {
        SectionRecord section = detail.section();
        StringBuilder link = new StringBuilder();
        link.append("<a href=\"/document/").append(document.id()).append("?section=")
                .append(section.ordinal()).append("&amp;max_tokens=").append(maxTokens);
        firstChunk(detail).ifPresent(chunk -> link.append("#").append(anchor(chunk)));
        link.append("\">").append(label).append("</a>");
        return link.toString();
    }

    private static Optional<ChunkRecord> firstChunk(SectionDetail detail) {
        return detail.chunks().stream()
                .min(Comparator.comparingInt(ChunkRecord::ordinal));
    }

    private static List<SectionDetail> sorted(List<SectionDetail> sections) {
        List<SectionDetail> sorted = new ArrayList<>(sections == null ? List.of() : sections);
        sorted.sort(Comparator.comparingInt(detail -> detail.section().ordinal()));
        return sorted;
    }

    private static String anchor(ChunkRecord chunk) {
        return "L" + chunk.lineStart() + "-L" + chunk.lineEnd();
    }

    private static String citation(ChunkRecord chunk) {
        return "[" + chunk.docId() + ":L" + chunk.lineStart() + "-L" + chunk.lineEnd() + "]";
    }

    private static String pageRange(SectionRecord section) {
        if (section.pageFrom() != null && section.pageTo() != null) {
            return section.pageFrom() + "-" + section.pageTo();
        }
        if (section.pageFrom() != null) {
            return section.pageFrom() + "-";
        }
        return "-" + section.pageTo();
    }

    private static void definition(StringBuilder html, String name, String value) {
        if (value == null || value.isBlank()) {
            return;
        }
        html.append("<dt>").append(PageChrome.escape(name)).append("</dt><dd>")
                .append(PageChrome.escape(value)).append("</dd>\n");
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
