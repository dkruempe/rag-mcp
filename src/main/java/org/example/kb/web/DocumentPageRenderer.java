package org.example.kb.web;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import org.example.kb.domain.ChunkKind;
import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.SectionRecord;
import org.example.kb.search.DocumentService.SectionDetail;

/**
 * Server-rendered HTML for the read-only document reader.
 *
 * <p>The page uses the shared layout from {@link PageChrome}: a document header,
 * a sticky outline on wide screens and one section card per rendered section.
 * Chunks keep their exact text, expose a {@code #Lstart-Lend} fragment for legacy
 * links plus a {@code #chunk-{id}} anchor for citations, and carry a verifiable
 * citation. Search deep links such as {@code ?chunk=101&lines=L10-L12} are
 * resolved by the controller; this renderer only displays the supplied bodies.
 * Documents backed by a PDF also link to the original page.</p>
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
        return render(document, outlineSections, bodySections, selectedSection, maxTokens, null,
                null);
    }

    /**
     * @param selectedChunkId  nullable cited chunk id from {@code ?chunk=}; that
     *                         chunk renders with {@code is-cited}
     * @param standaloneChunk  nullable sectionless cited chunk rendered as a
     *                         standalone "Cited passage" card
     */
    public static String render(DocumentRecord document, List<SectionDetail> outlineSections,
            List<SectionDetail> bodySections, Integer selectedSection, int maxTokens,
            Long selectedChunkId, ChunkRecord standaloneChunk) {
        List<SectionDetail> outline = sorted(outlineSections);
        List<SectionDetail> bodies = sorted(bodySections);
        String title = blankTo(document.title(), "(untitled document)");
        StringBuilder html = new StringBuilder(12288);
        html.append(PageChrome.head(title + " \u00b7 kb"));
        html.append(PageChrome.header(null));
        html.append("<main id=\"main\" class=\"site-main\">\n");

        appendHeader(html, document, title);
        html.append("<div class=\"doc-layout\">\n");
        appendOutline(html, document, outline);
        html.append("<div class=\"doc-body\">\n");
        appendBodies(html, document, outline, bodies, selectedSection, maxTokens, selectedChunkId,
                standaloneChunk);
        html.append("</div>\n</div>\n");
        appendFooterNav(html);

        html.append("</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    public static String renderNotFound(String docId) {
        StringBuilder html = new StringBuilder(3072);
        html.append(PageChrome.head("kb document not found"));
        html.append(PageChrome.header(null));
        html.append("<main id=\"main\" class=\"site-main\">\n")
                .append("<section class=\"hero hero-compact\" aria-labelledby=\"not-found-title\">\n")
                .append("<div class=\"hero-copy\">\n")
                .append("<p class=\"eyebrow\">Not found</p>\n")
                .append("<h1 id=\"not-found-title\">Document not found</h1>\n")
                .append("<p class=\"lead\">The requested document is not part of the local ")
                .append("knowledge base.</p>\n")
                .append("</div>\n</section>\n")
                .append("<section class=\"card\">\n")
                .append("<p>No document with id <code>").append(PageChrome.escape(docId))
                .append("</code> exists in the local knowledge base.</p>\n")
                .append("<p class=\"meta\">Document ids are numeric and come from search ")
                .append("citations such as <code>[12:L40-L52]</code>.</p>\n")
                .append("<div class=\"empty-actions\">\n")
                .append("<a class=\"btn btn-primary\" href=\"/search\">Back to search</a>\n")
                .append("<a class=\"btn\" href=\"/\">Dashboard</a>\n")
                .append("</div>\n</section>\n")
                .append("</main>\n")
                .append(PageChrome.footer())
                .append("</body>\n</html>\n");
        return html.toString();
    }

    private static void appendHeader(StringBuilder html, DocumentRecord document, String title) {
        String product = joined(document.product(), document.productVersion());
        String permalink = "/document/" + document.id();
        html.append("<header class=\"card doc-header\">\n")
                .append("<div class=\"doc-header-main\">\n")
                .append("<p class=\"eyebrow\">Document <code>").append(document.id())
                .append("</code></p>\n")
                .append("<h1>").append(PageChrome.escape(title)).append("</h1>\n")
                .append("<p class=\"doc-byline\">")
                .append(product.isBlank()
                        ? "No product or version recorded"
                        : PageChrome.escape(product))
                .append("</p>\n")
                .append("<div class=\"doc-meta\">\n");
        metaItem(html, "Language", document.lang(), false);
        metaItem(html, "License", document.licenseTag(), true);
        html.append("<span class=\"doc-meta-item\"><span class=\"meta-label\">Status</span>")
                .append(PageChrome.badge(document.status() == null
                        ? null : document.status().name()))
                .append("</span>\n")
                .append("</div>\n")
                .append("<p class=\"doc-uri\"><span class=\"meta-label\">URI</span>")
                .append(document.uri() == null || document.uri().isBlank()
                        ? "<span class=\"text-muted\">not recorded</span>"
                        : "<code>" + PageChrome.escape(document.uri()) + "</code>")
                .append("</p>\n")
                .append("</div>\n")
                .append("<div class=\"doc-header-actions\">\n")
                .append("<button class=\"btn copy-button\" type=\"button\" data-copy=\"")
                .append(PageChrome.escape(permalink))
                .append("\" title=\"Copy the document permalink\">Copy document link</button>\n");
        if (hasOriginalPdf(document)) {
            html.append("<a class=\"btn pdf-link\" href=\"/document/").append(document.id())
                    .append("/pdf\" target=\"_blank\" rel=\"noopener\">Open original PDF</a>\n");
        } else if (hasOriginalText(document)) {
            html.append("<a class=\"btn source-link\" href=\"/document/").append(document.id())
                    .append("/source\" target=\"_blank\" rel=\"noopener\">Open original ASCII source</a>\n");
        }
        html.append("<a class=\"btn\" href=\"/search\">Back to search</a>\n")
                .append("</div>\n")
                .append("</header>\n");
    }

    /** True when a stored PDF original can be linked for this document. */
    static boolean hasOriginalPdf(DocumentRecord document) {
        if (document.rawPath() == null || document.rawPath().isBlank()) {
            return false;
        }
        String mime = document.mime() == null ? "" : document.mime().toLowerCase(Locale.ROOT);
        if (mime.contains("pdf")) {
            return true;
        }
        String uri = document.uri() == null ? "" : document.uri().toLowerCase(Locale.ROOT);
        return uri.endsWith(".pdf");
    }

    /** True when the stored original is a text source the ASCII viewer can show. */
    static boolean hasOriginalText(DocumentRecord document) {
        if (document.rawPath() == null || document.rawPath().isBlank()) {
            return false;
        }
        String mime = document.mime() == null ? "" : document.mime().toLowerCase(Locale.ROOT);
        if (mime.contains("asciidoc") || mime.contains("markdown") || mime.startsWith("text/plain")) {
            return true;
        }
        String uri = document.uri() == null ? "" : document.uri().toLowerCase(Locale.ROOT);
        return uri.endsWith(".adoc") || uri.endsWith(".asciidoc") || uri.endsWith(".ad")
                || uri.endsWith(".md") || uri.endsWith(".txt");
    }

    private static void metaItem(StringBuilder html, String label, String value, boolean code) {
        if (value == null || value.isBlank()) {
            return;
        }
        html.append("<span class=\"doc-meta-item\"><span class=\"meta-label\">")
                .append(label).append("</span>");
        if (code) {
            html.append("<code>").append(PageChrome.escape(value)).append("</code>");
        } else {
            html.append(PageChrome.escape(value));
        }
        html.append("</span>\n");
    }

    private static void appendOutline(StringBuilder html, DocumentRecord document,
            List<SectionDetail> outline) {
        html.append("<aside class=\"doc-outline\" aria-labelledby=\"outline-title\">\n")
                .append("<nav class=\"outline-card\" aria-label=\"Document outline\">\n")
                .append("<h2 id=\"outline-title\">Outline</h2>\n");
        if (outline.isEmpty()) {
            html.append("<p class=\"empty-state\">No sections were indexed for this document.</p>\n")
                    .append("</nav>\n</aside>\n");
            return;
        }
        html.append("<ol class=\"outline-list\">\n");
        for (SectionDetail detail : outline) {
            SectionRecord section = detail.section();
            String heading = blankTo(section.headingPath(), "(untitled section)");
            html.append("<li class=\"outline-item outline-level-").append(levelClass(section.level()))
                    .append("\">\n");
            Optional<ChunkRecord> firstChunk = firstChunk(detail);
            if (firstChunk.isPresent()) {
                html.append("<a href=\"#").append(anchor(firstChunk.get())).append("\">")
                        .append(PageChrome.escape(heading)).append("</a>\n");
            } else {
                html.append("<span class=\"outline-label\">")
                        .append(PageChrome.escape(heading)).append("</span>\n");
            }
            List<String> meta = new ArrayList<>();
            if (section.pageFrom() != null || section.pageTo() != null) {
                meta.add("pages " + pageRange(section));
            }
            String lines = lineRange(detail.chunks());
            if (lines != null) {
                meta.add(lines);
            }
            if (!meta.isEmpty() || section.pageFrom() != null) {
                html.append("<span class=\"outline-meta\">");
                if (!meta.isEmpty()) {
                    html.append(PageChrome.escape(String.join(" · ", meta)));
                }
                if (section.pageFrom() != null) {
                    if (!meta.isEmpty()) {
                        html.append(" &middot; ");
                    }
                    html.append(pdfPageLink(document, section.pageFrom(),
                            "PDF page " + section.pageFrom()));
                }
                html.append("</span>\n");
            }
            html.append("</li>\n");
        }
        html.append("</ol>\n</nav>\n</aside>\n");
    }

    private static void appendBodies(StringBuilder html, DocumentRecord document,
            List<SectionDetail> outline, List<SectionDetail> bodies, Integer selectedSection,
            int maxTokens, Long selectedChunkId, ChunkRecord standaloneChunk) {
        if (standaloneChunk != null) {
            appendStandaloneChunk(html, document, standaloneChunk);
        }
        if (standaloneChunk != null && bodies.isEmpty()) {
            return;
        }
        if (selectedSection != null && bodies.isEmpty()) {
            html.append("<section class=\"card\" role=\"alert\">\n")
                    .append("<h2>Section not found</h2>\n")
                    .append("<p class=\"warn\">Section ").append(selectedSection)
                    .append(" was not found in this document.</p>\n")
                    .append("<a class=\"btn\" href=\"/document/").append(document.id())
                    .append("?max_tokens=").append(maxTokens)
                    .append("\">Show the full document</a>\n")
                    .append("</section>\n");
            return;
        }
        if (bodies.isEmpty()) {
            html.append("<section class=\"card\">\n")
                    .append("<h2>No section bodies</h2>\n")
                    .append("<p class=\"empty-state\">No section bodies are available for this ")
                    .append("document.</p>\n</section>\n");
            return;
        }
        boolean renderedAny = false;
        for (SectionDetail detail : bodies) {
            // Parent headings, cover pages and tables of contents own no chunks:
            // their text belongs to descendant sections. Rendering them as empty
            // cards makes a healthy document look truncated.
            if (detail.chunks().isEmpty() && selectedSection == null) {
                continue;
            }
            appendSection(html, document, outline, detail, maxTokens, selectedChunkId);
            renderedAny = true;
        }
        if (!renderedAny && standaloneChunk == null) {
            html.append("<section class=\"card\">\n")
                    .append("<h2>No chunks indexed</h2>\n")
                    .append("<p class=\"empty-state\">No chunks are indexed for this ")
                    .append("document.</p>\n</section>\n");
        }
    }

    /** Sectionless cited chunks get their own card so the passage stays visible. */
    private static void appendStandaloneChunk(StringBuilder html, DocumentRecord document,
            ChunkRecord chunk) {
        html.append("<article class=\"card section-card standalone-chunk\" ")
                .append("aria-labelledby=\"cited-passage-title\">\n")
                .append("<header class=\"section-header\">\n<div>\n")
                .append("<p class=\"eyebrow\">Citation</p>\n")
                .append("<h2 id=\"cited-passage-title\">Cited passage</h2>\n")
                .append("</div>\n</header>\n")
                .append("<p class=\"section-meta\">lines ").append(chunk.lineStart())
                .append("-").append(chunk.lineEnd());
        if (chunk.kind() != null) {
            html.append(" &middot; ").append(escapeLower(chunk.kind().name()));
        }
        html.append("</p>\n");
        appendChunk(html, document, chunk, chunk.id());
        html.append("</article>\n");
    }

    private static void appendSection(StringBuilder html, DocumentRecord document,
            List<SectionDetail> outline, SectionDetail detail, int maxTokens,
            Long selectedChunkId) {
        SectionRecord section = detail.section();
        String heading = blankTo(section.headingPath(), "(untitled section)");
        html.append("<article class=\"card section-card\" aria-labelledby=\"section-")
                .append(section.ordinal()).append("\">\n")
                .append("<header class=\"section-header\">\n<div>\n")
                .append("<p class=\"eyebrow\">Section ").append(section.ordinal()).append("</p>\n")
                .append("<h2 id=\"section-").append(section.ordinal()).append("\">")
                .append(PageChrome.escape(heading)).append("</h2>\n")
                .append("</div>\n");
        if (section.pageFrom() != null || section.pageTo() != null) {
            html.append("<span class=\"badge badge-neutral\">pages ")
                    .append(PageChrome.escape(pageRange(section))).append("</span>\n");
            if (section.pageFrom() != null) {
                html.append(pdfPageLink(document, section.pageFrom(),
                        "PDF page " + section.pageFrom())).append("\n");
            }
        }
        html.append("</header>\n");

        List<String> meta = new ArrayList<>();
        meta.add("level " + section.level());
        String lines = lineRange(detail.chunks());
        if (lines != null) {
            meta.add(lines);
        }
        if (section.anchor() != null && !section.anchor().isBlank()) {
            meta.add("anchor " + section.anchor());
        }
        html.append("<p class=\"section-meta\">")
                .append(PageChrome.escape(String.join(" · ", meta))).append("</p>\n");

        if (detail.chunks().isEmpty()) {
            html.append("<p class=\"empty-state\">No chunks are indexed for this section. ")
                    .append("Its text may belong to subsections.</p>\n");
        } else {
            List<ChunkRecord> chunks = new ArrayList<>(detail.chunks());
            chunks.sort(Comparator.comparingInt(ChunkRecord::ordinal));
            for (ChunkRecord chunk : chunks) {
                appendChunk(html, document, chunk, selectedChunkId);
            }
        }

        appendSectionNav(html, document, outline, section, maxTokens);
        html.append("</article>\n");
    }

    private static void appendChunk(StringBuilder html, DocumentRecord document, ChunkRecord chunk,
            Long selectedChunkId) {
        String anchor = anchor(chunk);
        String citation = citation(chunk);
        boolean cited = selectedChunkId != null && selectedChunkId == chunk.id();
        html.append("<div class=\"chunk");
        if (cited) {
            html.append(" is-cited");
        }
        html.append("\" id=\"").append(anchor).append("\" data-chunk-id=\"")
                .append(chunk.id()).append("\">\n")
                .append("<span class=\"chunk-anchor\" id=\"chunk-").append(chunk.id())
                .append("\"></span>\n")
                .append("<div class=\"chunk-meta\">\n")
                .append("<span class=\"line-range\"><span class=\"meta-label\">Lines</span>")
                .append("<code>").append(anchor).append("</code></span>\n")
                .append("<span class=\"citation\"><code>").append(PageChrome.escape(citation))
                .append("</code> <button class=\"copy-button\" type=\"button\" data-copy=\"")
                .append(PageChrome.escape(citation))
                .append("\" title=\"Copy citation\">Copy citation</button></span>\n");
        if (chunk.kind() != null) {
            html.append("<span class=\"chunk-kind\">")
                    .append(escapeLower(chunk.kind().name())).append("</span>\n");
        }
        if (chunk.pageFrom() != null) {
            html.append(pdfPageLink(document, chunk.pageFrom(),
                    "PDF p. " + chunk.pageFrom())).append("\n");
        }
        if (chunk.sourceLineStart() != null) {
            int end = chunk.sourceLineEnd() == null ? chunk.sourceLineStart()
                    : chunk.sourceLineEnd();
            html.append("<a class=\"source-page-link\" href=\"/document/").append(document.id())
                    .append("/source?line=").append(chunk.sourceLineStart())
                    .append("#L").append(chunk.sourceLineStart())
                    .append("\" target=\"_blank\" rel=\"noopener\">Source L")
                    .append(chunk.sourceLineStart()).append("-L").append(end)
                    .append("</a>\n");
        }
        html.append("</div>\n");
        appendChunkBody(html, chunk);
        html.append("</div>\n");
    }

    private static void appendChunkBody(StringBuilder html, ChunkRecord chunk) {
        String text = chunk.text() == null ? "" : chunk.text();
        if (chunk.presentation() != null && !chunk.presentation().isBlank()) {
            html.append("<div class=\"chunk-presentation\">")
                    .append(chunk.presentation()).append("</div>\n");
            return;
        }
        if (chunk.kind() == ChunkKind.TABLE) {
            appendTable(html, text);
            return;
        }
        if (chunk.kind() == ChunkKind.CODE) {
            html.append("<pre class=\"code-block\"><code>").append(PageChrome.escape(text))
                    .append("</code></pre>\n");
            return;
        }
        if (chunk.kind() == ChunkKind.LIST && appendList(html, text)) {
            return;
        }
        if (chunk.kind() == ChunkKind.PROSE && appendProseWithTable(html, text)) {
            return;
        }
        html.append("<p class=\"prose\">").append(PageChrome.escape(text)).append("</p>\n");
    }

    /**
     * Renders Markdown bullet/numbered lists as real list items. Falls back to
     * prose when any non-blank line is not a list item.
     */
    private static boolean appendList(StringBuilder html, String text) {
        List<String> items = new ArrayList<>();
        for (String rawLine : text.replace("\r\n", "\n").replace('\r', '\n').split("\n")) {
            String line = rawLine.strip();
            if (line.isEmpty()) {
                continue;
            }
            java.util.regex.Matcher matcher = java.util.regex.Pattern
                    .compile("^(?:[-*+]|\\d+[.)])\\s+(.*)$")
                    .matcher(line);
            if (!matcher.matches()) {
                return false;
            }
            items.add(matcher.group(1));
        }
        if (items.isEmpty()) {
            return false;
        }
        html.append("<ul class=\"chunk-list\">\n");
        for (String item : items) {
            html.append("<li>").append(PageChrome.escape(item)).append("</li>\n");
        }
        html.append("</ul>\n");
        return true;
    }

    /**
     * Non-IBM documents keep tables in their surrounding prose for retrieval
     * context. The reader still splits that chunk into prose and a real table.
     */
    private static boolean appendProseWithTable(StringBuilder html, String text) {
        TableBlock block = tableBlock(text);
        if (block == null) {
            return false;
        }
        String[] lines = text.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1);
        String before = String.join("\n", java.util.Arrays.copyOfRange(lines, 0, block.startLine()))
                .strip();
        String after = String.join("\n", java.util.Arrays.copyOfRange(lines, block.endLine() + 1,
                lines.length)).strip();
        if (!before.isBlank()) {
            html.append("<p class=\"prose\">").append(PageChrome.escape(before))
                    .append("</p>\n");
        }
        appendTableRows(html, block.rows());
        if (!after.isBlank()) {
            html.append("<p class=\"prose\">").append(PageChrome.escape(after))
                    .append("</p>\n");
        }
        return true;
    }

    private static void appendTable(StringBuilder html, String text) {
        TableBlock block = tableBlock(text);
        List<List<String>> rows = block == null ? pdfTable(text) : block.rows();
        if (rows.isEmpty()) {
            // PDF layout tables are space-aligned, not Markdown. Keep the
            // columns visible instead of collapsing them.
            html.append("<pre class=\"table-block\">").append(PageChrome.escape(text))
                    .append("</pre>\n");
            return;
        }
        appendTableRows(html, rows);
    }

    private static void appendTableRows(StringBuilder html, List<List<String>> rows) {
        int columns = rows.stream().mapToInt(List::size).max().orElse(1);
        List<String> header = rows.get(0);
        html.append("<div class=\"table-wrap\">\n")
                .append("<table class=\"data-table\">\n")
                .append("<thead><tr>\n");
        for (int i = 0; i < columns; i++) {
            html.append("<th>").append(PageChrome.escape(i < header.size() ? header.get(i) : ""))
                    .append("</th>\n");
        }
        html.append("</tr></thead>\n");
        if (rows.size() > 1) {
            html.append("<tbody>\n");
            for (int r = 1; r < rows.size(); r++) {
                List<String> row = rows.get(r);
                html.append("<tr>");
                for (int i = 0; i < columns; i++) {
                    html.append("<td>")
                            .append(PageChrome.escape(i < row.size() ? row.get(i) : ""))
                            .append("</td>");
                }
                html.append("</tr>\n");
            }
            html.append("</tbody>\n");
        }
        html.append("</table>\n</div>\n");
    }

    /**
     * Parses the Markdown table that the parsers store for AsciiDoc/HTML
     * tables. Returns an empty list for PDF column text, which the caller
     * renders as preformatted text.
     */
    private static List<List<String>> markdownTable(String text) {
        TableBlock block = tableBlock(text);
        return block == null ? List.of() : block.rows();
    }

    private record TableBlock(List<List<String>> rows, int startLine, int endLine) {
    }

    /**
     * Finds the first contiguous Markdown table in a chunk. Used both for pure
     * TABLE chunks and for non-IBM prose chunks that keep their table for
     * retrieval context.
     */
    private static TableBlock tableBlock(String text) {
        String[] lines = (text == null ? "" : text).replace("\r\n", "\n")
                .replace('\r', '\n').split("\n", -1);
        for (int start = 0; start < lines.length; start++) {
            if (!isTableLine(lines[start])) {
                continue;
            }
            int end = start;
            List<String> tableLines = new ArrayList<>();
            while (end < lines.length && isTableLine(lines[end])) {
                tableLines.add(lines[end].strip());
                end++;
            }
            if (tableLines.size() < 2) {
                start = end;
                continue;
            }
            List<List<String>> rows = new ArrayList<>();
            boolean separatorSeen = false;
            for (String line : tableLines) {
                List<String> cells = splitTableRow(line);
                if (!cells.isEmpty() && cells.stream().allMatch(DocumentPageRenderer::isSeparator)) {
                    separatorSeen = true;
                    continue;
                }
                rows.add(cells);
            }
            if (separatorSeen && !rows.isEmpty()) {
                return new TableBlock(List.copyOf(rows), start, end - 1);
            }
            start = end - 1;
        }
        return null;
    }

    private static boolean isTableLine(String line) {
        String value = line == null ? "" : line.strip();
        return value.startsWith("|") && value.endsWith("|");
    }

    /**
     * Conservative converter for PDF column text. The extractor separates cells
     * with two or more spaces. We only build a table when one column count
     * dominates and the first row looks like a header; otherwise the caller
     * keeps the preformatted fallback.
     */
    private static List<List<String>> pdfTable(String text) {
        List<String> lines = new ArrayList<>();
        for (String raw : (text == null ? "" : text).replace("\r\n", "\n").replace('\r', '\n')
                .split("\n")) {
            String line = raw.stripTrailing();
            if (!line.isBlank()) {
                lines.add(line.strip());
            }
        }
        if (lines.size() < 3) {
            return List.of();
        }

        List<List<String>> rawRows = new ArrayList<>();
        for (String line : lines) {
            String[] parts = line.split("\\s{2,}");
            if (parts.length < 2) {
                return List.of();
            }
            rawRows.add(List.of(parts));
        }

        int mode = 0;
        int best = 0;
        for (List<String> row : rawRows) {
            int count = 0;
            for (List<String> other : rawRows) {
                if (other.size() == row.size()) {
                    count++;
                }
            }
            if (count > best) {
                best = count;
                mode = row.size();
            }
        }
        if (mode < 3 || best < Math.max(2, (int) Math.ceil(rawRows.size() * 0.6))) {
            return List.of();
        }
        if (rawRows.get(0).size() != mode || !looksLikeHeader(rawRows.get(0))) {
            return List.of();
        }

        List<List<String>> rows = new ArrayList<>();
        rows.add(rawRows.get(0));
        for (int i = 1; i < rawRows.size(); i++) {
            List<String> row = rawRows.get(i);
            if (row.size() == mode) {
                rows.add(row);
            } else if (row.size() < mode && !rows.isEmpty()) {
                // Wrapped cell: append the fragment to the previous row's last cell.
                List<String> last = new ArrayList<>(rows.get(rows.size() - 1));
                int index = last.size() - 1;
                last.set(index, (last.get(index) + " " + String.join(" ", row)).strip());
                rows.set(rows.size() - 1, last);
            } else {
                return List.of();
            }
        }
        return rows;
    }

    private static boolean looksLikeHeader(List<String> row) {
        if (row.isEmpty()) {
            return false;
        }
        String first = row.get(0).strip();
        if (first.isEmpty() || Character.isDigit(first.charAt(0))) {
            return false;
        }
        return first.chars().anyMatch(Character::isLetter);
    }

    private static List<String> splitTableRow(String line) {
        String body = line.strip();
        if (body.startsWith("|")) {
            body = body.substring(1);
        }
        if (body.endsWith("|") && !body.endsWith("\\|")) {
            body = body.substring(0, body.length() - 1);
        }
        List<String> cells = new ArrayList<>();
        StringBuilder cell = new StringBuilder();
        for (int i = 0; i < body.length(); i++) {
            char c = body.charAt(i);
            if (c == '\\' && i + 1 < body.length() && body.charAt(i + 1) == '|') {
                cell.append('|');
                i++;
            } else if (c == '|') {
                cells.add(cell.toString().strip());
                cell.setLength(0);
            } else {
                cell.append(c);
            }
        }
        cells.add(cell.toString().strip());
        return cells;
    }

    private static boolean isSeparator(String cell) {
        return cell.matches(":?-{3,}:?");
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
            html.append(sectionLink(document, outline.get(index - 1), maxTokens,
                    "&larr; Previous section"));
        } else {
            html.append("<span></span>");
        }
        if (index >= 0 && index + 1 < outline.size()) {
            html.append(sectionLink(document, outline.get(index + 1), maxTokens,
                    "Next section &rarr;"));
        } else {
            html.append("<span></span>");
        }
        html.append("</nav>\n");
    }

    private static void appendFooterNav(StringBuilder html) {
        html.append("<nav class=\"doc-footer-nav\" aria-label=\"Document navigation\">\n")
                .append("<a class=\"btn\" href=\"/search\">&larr; Back to search</a>\n")
                .append("</nav>\n");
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

    private static String lineRange(List<ChunkRecord> chunks) {
        int start = Integer.MAX_VALUE;
        int end = Integer.MIN_VALUE;
        for (ChunkRecord chunk : chunks) {
            start = Math.min(start, chunk.lineStart());
            end = Math.max(end, chunk.lineEnd());
        }
        if (start == Integer.MAX_VALUE) {
            return null;
        }
        return "lines " + start + "-" + end;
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

    /**
     * Link to the page-wise PDF viewer. The viewer owns page navigation, so the
     * document reader never emits the browser-native {@code #page} fragment.
     */
    private static String pdfPageLink(DocumentRecord document, int page, String label) {
        return "<a class=\"pdf-page-link\" href=\"/document/" + document.id()
                + "/pdf/view?page=" + page
                + "\" target=\"_blank\" rel=\"noopener\">" + PageChrome.escape(label) + "</a>";
    }

    private static int levelClass(int level) {
        return Math.max(1, Math.min(6, level));
    }

    private static String escapeLower(String value) {
        return PageChrome.escape(value.toLowerCase(Locale.ROOT));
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

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value;
    }
}
