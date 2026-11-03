package org.example.kb.web;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.example.kb.domain.ChunkRecord;
import org.example.kb.domain.DocumentAsset;
import org.example.kb.domain.DocumentRecord;
import org.example.kb.domain.SectionRecord;
import org.example.kb.present.ChunkBodyRenderer;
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

    /** Logical paths written by {@code PdfImageExtractor}: pdf/page-N/image-I.ext. */
    private static final Pattern PDF_IMAGE_PATH =
            Pattern.compile("^pdf/page-(\\d+)/image-\\d+\\.(?:png|jpg|jpeg)$");

    /** Logical paths written by {@code PdfDiagramExtractor}. */
    private static final Pattern PDF_DIAGRAM_PATH =
            Pattern.compile("^pdf/diagram/page-(\\d+)/\\d+\\.png$");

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
                null, null);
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
        return render(document, outlineSections, bodySections, selectedSection, maxTokens,
                selectedChunkId, standaloneChunk, null);
    }

    /**
     * @param assets nullable images captured at ingest; a chunk only shows the
     *               figures whose PDF page is inside its own page range
     */
    public static String render(DocumentRecord document, List<SectionDetail> outlineSections,
            List<SectionDetail> bodySections, Integer selectedSection, int maxTokens,
            Long selectedChunkId, ChunkRecord standaloneChunk, List<DocumentAsset> assets) {
        List<SectionDetail> outline = sorted(outlineSections);
        List<SectionDetail> bodies = sorted(bodySections);
        List<DocumentAsset> figures = assets == null ? List.of() : assets;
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
                standaloneChunk, figures);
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
            int maxTokens, Long selectedChunkId, ChunkRecord standaloneChunk,
            List<DocumentAsset> assets) {
        Map<String, Long> diagramOwners = diagramOwners(bodies, standaloneChunk, assets);
        if (standaloneChunk != null) {
            appendStandaloneChunk(html, document, standaloneChunk, assets, diagramOwners);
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
            appendSection(html, document, outline, detail, maxTokens, selectedChunkId, assets,
                    diagramOwners);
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
            ChunkRecord chunk, List<DocumentAsset> assets, Map<String, Long> diagramOwners) {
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
        appendChunk(html, document, chunk, chunk.id(), assets, diagramOwners);
        html.append("</article>\n");
    }

    private static void appendSection(StringBuilder html, DocumentRecord document,
            List<SectionDetail> outline, SectionDetail detail, int maxTokens,
            Long selectedChunkId, List<DocumentAsset> assets,
            Map<String, Long> diagramOwners) {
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
                appendChunk(html, document, chunk, selectedChunkId, assets, diagramOwners);
            }
        }

        appendSectionNav(html, document, outline, section, maxTokens);
        html.append("</article>\n");
    }

    private static void appendChunk(StringBuilder html, DocumentRecord document, ChunkRecord chunk,
            Long selectedChunkId, List<DocumentAsset> assets, Map<String, Long> diagramOwners) {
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
        StringBuilder body = new StringBuilder();
        appendChunkBody(body, chunk);
        String diagrams = chunkDiagramsHtml(document, chunk, assets, diagramOwners);
        if (!diagrams.isEmpty()) {
            insertAfterSyntaxBlock(body, diagrams);
        }
        html.append(body);
        appendChunkFigures(html, document, chunk, assets);
        html.append("</div>\n");
    }

    /**
     * Inline, lazy diagrams that belong to this chunk. Diagram text stored at
     * ingest picks the owning chunk; a diagram is placed directly after the
     * syntax block it illustrates and only rendered once per document.
     */
    private static String chunkDiagramsHtml(DocumentRecord document, ChunkRecord chunk,
            List<DocumentAsset> assets, Map<String, Long> diagramOwners) {
        List<DocumentAsset> diagrams = diagrams(chunk, assets);
        if (diagrams.isEmpty()) {
            return "";
        }
        StringBuilder result = new StringBuilder();
        result.append("<div class=\"chunk-diagrams\">\n");
        boolean any = false;
        for (DocumentAsset diagram : diagrams) {
            Long owner = diagramOwners.get(diagram.logicalPath());
            if (owner == null || owner != chunk.id()) {
                continue;
            }
            any = true;
            int page = page(diagram.logicalPath());
            String src = "/document/" + document.id() + "/asset?path="
                    + URLEncoder.encode(diagram.logicalPath(), StandardCharsets.UTF_8);
            result.append("<figure class=\"diagram-figure\"><img src=\"")
                    .append(PageChrome.escape(src))
                    .append("\" alt=\"Diagram from page ").append(page)
                    .append("\" loading=\"lazy\" decoding=\"async\">")
                    .append("<figcaption>p. ").append(page)
                    .append("</figcaption></figure>\n");
        }
        if (!any) {
            return "";
        }
        result.append("</div>\n");
        return result.toString();
    }

    /** Keeps the diagram next to the format text, not at the chunk tail. */
    private static void insertAfterSyntaxBlock(StringBuilder body, String diagrams) {
        String marker = "<pre class=\"code-block syntax-block\">";
        int start = body.indexOf(marker);
        if (start < 0) {
            body.append(diagrams);
            return;
        }
        // The image replaces the flattened token block visually. The block
        // stays in the DOM for screen readers and as a fallback.
        body.replace(start, start + marker.length(),
                "<pre class=\"code-block syntax-block visually-hidden\">");
        int end = body.indexOf("</pre>", start);
        if (end < 0) {
            body.append(diagrams);
            return;
        }
        body.insert(end + "</pre>".length(), "\n" + diagrams);
    }

    /** Minimum share of diagram text lines that must match a chunk. */
    static final double MIN_DIAGRAM_TEXT_SCORE = 0.5;

    /**
     * Assigns each stored diagram to the chunk whose text contains its token
     * lines. Page ranges alone are too coarse: a page can hold the end of one
     * statement and the start of the next. A diagram whose text does not match
     * any rendered chunk is skipped instead of being shown under the wrong
     * passage; diagrams without text metadata (old rows) fall back to the first
     * chunk that covers their page.
     */
    private static Map<String, Long> diagramOwners(List<SectionDetail> bodies,
            ChunkRecord standaloneChunk, List<DocumentAsset> assets) {
        if (assets == null || assets.isEmpty()) {
            return Map.of();
        }
        List<ChunkRecord> chunks = new ArrayList<>();
        if (standaloneChunk != null) {
            chunks.add(standaloneChunk);
        }
        for (SectionDetail detail : bodies) {
            List<ChunkRecord> sectionChunks = new ArrayList<>(detail.chunks());
            sectionChunks.sort(Comparator.comparingInt(ChunkRecord::ordinal));
            chunks.addAll(sectionChunks);
        }
        if (chunks.isEmpty()) {
            return Map.of();
        }
        Map<String, Long> owners = new LinkedHashMap<>();
        for (DocumentAsset asset : assets) {
            if (asset.logicalPath() == null
                    || !PDF_DIAGRAM_PATH.matcher(asset.logicalPath()).matches()) {
                continue;
            }
            int page = page(asset.logicalPath());
            ChunkRecord best = null;
            double bestScore = -1;
            for (ChunkRecord chunk : chunks) {
                if (!coversPage(chunk, page)) {
                    continue;
                }
                double score = diagramScore(asset.description(), chunk.text());
                if (score > bestScore) {
                    best = chunk;
                    bestScore = score;
                }
            }
            if (best != null && (asset.description() == null
                    || asset.description().isBlank()
                    || bestScore >= MIN_DIAGRAM_TEXT_SCORE)) {
                owners.put(asset.logicalPath(), best.id());
            }
        }
        return owners;
    }

    private static boolean coversPage(ChunkRecord chunk, int page) {
        if (page < 1 || chunk.pageFrom() == null) {
            return false;
        }
        int from = Math.max(1, chunk.pageFrom());
        int to = chunk.pageTo() == null ? from : Math.max(from, chunk.pageTo());
        return page >= from && page <= to;
    }

    /** Share of significant diagram lines found in the chunk text. */
    private static double diagramScore(String description, String chunkText) {
        if (description == null || description.isBlank()
                || chunkText == null || chunkText.isBlank()) {
            return 0;
        }
        String text = normalizeText(chunkText);
        int significant = 0;
        int matched = 0;
        for (String line : description.split("\n")) {
            String normalized = normalizeText(line);
            if (normalized.length() < 3 || "format".equals(normalized)) {
                continue;
            }
            significant++;
            if (text.contains(normalized)) {
                matched++;
            }
        }
        return significant == 0 ? 0 : (double) matched / significant;
    }

    private static String normalizeText(String value) {
        return value.toLowerCase(Locale.ROOT)
                .replaceAll("[^a-z0-9]+", " ")
                .strip()
                .replaceAll("\\s+", " ");
    }

    private static List<DocumentAsset> diagrams(ChunkRecord chunk, List<DocumentAsset> assets) {
        if (assets == null || assets.isEmpty() || chunk.pageFrom() == null) {
            return List.of();
        }
        int from = Math.max(1, chunk.pageFrom());
        int to = chunk.pageTo() == null ? from : Math.max(from, chunk.pageTo());
        Map<String, DocumentAsset> unique = new LinkedHashMap<>();
        for (DocumentAsset asset : assets) {
            if (!PDF_DIAGRAM_PATH.matcher(asset.logicalPath() == null ? ""
                    : asset.logicalPath()).matches()) {
                continue;
            }
            int page = page(asset.logicalPath());
            if (page >= from && page <= to) {
                unique.putIfAbsent(asset.blobPath(), asset);
            }
        }
        List<DocumentAsset> diagrams = new ArrayList<>(unique.values());
        diagrams.sort(Comparator.comparingInt((DocumentAsset asset) -> page(asset.logicalPath()))
                .thenComparing(DocumentAsset::logicalPath));
        return diagrams;
    }

    /**
     * Compact, lazy-loaded gallery of the extracted figures on the chunk's
     * pages. The page viewer remains the original fallback, so this shows
     * only images that really belong to the cited page range.
     */
    private static void appendChunkFigures(StringBuilder html, DocumentRecord document,
            ChunkRecord chunk, List<DocumentAsset> assets) {
        List<DocumentAsset> figures = figures(chunk, assets);
        if (figures.isEmpty()) {
            return;
        }
        html.append("<div class=\"chunk-figures\">\n");
        for (DocumentAsset figure : figures) {
            int page = page(figure.logicalPath());
            String src = "/document/" + document.id() + "/asset?path="
                    + URLEncoder.encode(figure.logicalPath(), StandardCharsets.UTF_8);
            html.append("<figure class=\"chunk-figure\"><img src=\"")
                    .append(PageChrome.escape(src))
                    .append("\" alt=\"Figure from page ").append(page)
                    .append("\" loading=\"lazy\" decoding=\"async\">")
                    .append("<figcaption>p. ").append(page).append("</figcaption></figure>\n");
        }
        html.append("</div>\n");
    }

    private static List<DocumentAsset> figures(ChunkRecord chunk, List<DocumentAsset> assets) {
        if (assets == null || assets.isEmpty() || chunk.pageFrom() == null) {
            return List.of();
        }
        int from = Math.max(1, chunk.pageFrom());
        int to = chunk.pageTo() == null ? from : Math.max(from, chunk.pageTo());
        Map<String, DocumentAsset> unique = new LinkedHashMap<>();
        for (DocumentAsset asset : assets) {
            if (!PDF_IMAGE_PATH.matcher(asset.logicalPath() == null ? ""
                    : asset.logicalPath()).matches()) {
                continue;
            }
            int page = page(asset.logicalPath());
            if (page >= from && page <= to) {
                unique.putIfAbsent(asset.blobPath(), asset);
            }
        }
        List<DocumentAsset> figures = new ArrayList<>(unique.values());
        figures.sort(Comparator.comparingInt((DocumentAsset asset) -> page(asset.logicalPath()))
                .thenComparing(DocumentAsset::logicalPath));
        return figures;
    }

    /** Page encoded in an extracted PDF figure or diagram path, or {@code -1}. */
    private static int page(String logicalPath) {
        if (logicalPath == null) {
            return -1;
        }
        Matcher matcher = PDF_IMAGE_PATH.matcher(logicalPath);
        if (!matcher.matches()) {
            matcher = PDF_DIAGRAM_PATH.matcher(logicalPath);
        }
        if (!matcher.matches()) {
            return -1;
        }
        try {
            return Integer.parseInt(matcher.group(1));
        } catch (NumberFormatException e) {
            return -1;
        }
    }

    private static void appendChunkBody(StringBuilder html, ChunkRecord chunk) {
        if (chunk.presentation() != null && !chunk.presentation().isBlank()) {
            html.append("<div class=\"chunk-presentation\">")
                    .append(chunk.presentation()).append("</div>\n");
            return;
        }
        html.append(ChunkBodyRenderer.render(chunk.text(), chunk.kind()));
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
