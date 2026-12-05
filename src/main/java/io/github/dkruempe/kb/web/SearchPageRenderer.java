package io.github.dkruempe.kb.web;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import io.github.dkruempe.kb.domain.DocumentAsset;
import io.github.dkruempe.kb.present.DefinitionListRenderer;
import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.domain.SearchResult;
import io.github.dkruempe.kb.search.SearchFilterOptions;
import io.github.dkruempe.kb.search.SearchFilterOptions.FilterOption;

/**
 * Server-rendered HTML for the read-only search page.
 *
 * <p>The page uses the shared layout from {@link PageChrome}: the search form is a
 * plain GET request, the results are grouped by document in rank order and every
 * dynamic value is HTML-escaped. The page keeps working without JavaScript; the
 * shared script only adds the copy-citation buttons.</p>
 */
public final class SearchPageRenderer {

    /**
     * A result page must stay bounded even when a PDF table chunk is atomic.
     * Larger presentations fall back to the query-focused plain snippet; the
     * reader still shows the full structured body.
     */
    private static final int MAX_PRESENTATION_CHARS = 200_000;

    private SearchPageRenderer() {
    }

    /**
     * @param result  nullable; when null the page shows the start state (blank
     *                query) or the escaped error message
     * @param options filter dropdown values; null falls back to the defaults so
     *                the form is always usable
     * @param error   nullable; a search failure that should still keep the form usable
     */
    public static String render(String query, String requestedMode, String product, String lang,
            String licenseTag, int topK, SearchFilterOptions options, SearchResult result,
            String error) {
        return render(query, requestedMode, product, lang, licenseTag, topK, options, result,
                error, Map.of());
    }

    /**
     * @param presentations pre-rendered chunk HTML keyed by chunk id; empty for
     *                      old rows or non-text sources
     */
    public static String render(String query, String requestedMode, String product, String lang,
            String licenseTag, int topK, SearchFilterOptions options, SearchResult result,
            String error, Map<Long, String> presentations) {
        return render(query, requestedMode, product, lang, licenseTag, topK, options, result,
                error, presentations, Map.of());
    }

    /**
     * @param diagramsByDoc diagram assets keyed by document id; empty for old
     *                      rows or non-PDF sources
     */
    public static String render(String query, String requestedMode, String product, String lang,
            String licenseTag, int topK, SearchFilterOptions options, SearchResult result,
            String error, Map<Long, String> presentations,
            Map<Long, List<DocumentAsset>> diagramsByDoc) {
        String q = query == null ? "" : query;
        String mode = requestedMode == null || requestedMode.isBlank() ? "hybrid" : requestedMode;
        SearchFilterOptions filters = options == null ? SearchFilterOptions.defaults() : options;
        StringBuilder html = new StringBuilder(12288);
        html.append(PageChrome.head("kb search"));
        html.append(PageChrome.header("search"));
        html.append("<main id=\"main\" class=\"site-main\">\n");

        appendHero(html, q, mode, product, lang, licenseTag, topK, filters);

        if (error != null && !error.isBlank()) {
            appendError(html, error);
        } else if (result == null) {
            if (q.isBlank()) {
                appendStart(html);
            }
        } else {
            appendTransparency(html, result);
            if (result.hits().isEmpty()) {
                appendZeroHits(html, q);
            } else {
                appendResults(html, result, presentations == null ? Map.of() : presentations,
                        diagramsByDoc == null ? Map.of() : diagramsByDoc);
            }
        }

        html.append("</main>\n");
        html.append(PageChrome.footer());
        html.append("</body>\n</html>\n");
        return html.toString();
    }

    private static void appendHero(StringBuilder html, String query, String mode, String product,
            String lang, String licenseTag, int topK, SearchFilterOptions options) {
        html.append("<section class=\"hero hero-search\" aria-labelledby=\"search-title\">\n")
                .append("<div class=\"hero-copy\">\n")
                .append("<p class=\"eyebrow\">Search</p>\n")
                .append("<h1 id=\"search-title\">Search the knowledge base</h1>\n")
                .append("<p class=\"lead\">Find cited passages across every indexed document, ")
                .append("with the same ranking and filters as the <code>kb_search</code> tool.</p>\n")
                .append("</div>\n")
                .append("<form class=\"search-form\" method=\"get\" action=\"/search\" role=\"search\">\n")
                .append("<div class=\"search-bar\">\n")
                .append("<label class=\"visually-hidden\" for=\"search-q\">Query</label>\n")
                .append("<input id=\"search-q\" class=\"search-input\" type=\"search\" name=\"q\" value=\"")
                .append(PageChrome.escape(query))
                .append("\" placeholder=\"Search titles, headings and passage text\" required>\n")
                .append("<button class=\"btn btn-primary search-submit\" type=\"submit\">Search</button>\n")
                .append("</div>\n")
                .append("<div class=\"filter-toolbar\" role=\"group\" aria-label=\"Search filters\">\n");

        filterSelect(html, "product", "Product", "Any product", options.products(), product);
        filterSelect(html, "lang", "Language", "Any language", options.languages(), lang);
        filterSelect(html, "license_tag", "License tag", "Any license", options.licenseTags(),
                licenseTag);

        html.append("<label class=\"field field-compact\" for=\"filter-mode\">Mode\n")
                .append("<select id=\"filter-mode\" name=\"mode\">\n");
        modeOption(html, "hybrid", "Hybrid", mode);
        modeOption(html, "keyword", "Keyword", mode);
        modeOption(html, "vector", "Vector", mode);
        modeOption(html, "deep", "Deep", mode);
        html.append("</select>\n</label>\n")
                .append("<label class=\"field field-compact\" for=\"filter-top-k\">Results\n")
                .append("<input id=\"filter-top-k\" type=\"number\" name=\"top_k\" min=\"1\" max=\"20\" value=\"")
                .append(topK).append("\">\n</label>\n")
                .append("<a class=\"filter-reset\" href=\"/search\">Reset filters</a>\n")
                .append("</div>\n")
                .append("</form>\n")
                .append("</section>\n");
    }

    /**
     * Renders one filter dropdown. The empty option clears the filter; a value
     * that is no longer in the option list (old bookmark, deleted document) is
     * kept as an extra selected option so the link still round-trips.
     */
    private static void filterSelect(StringBuilder html, String name, String label, String emptyLabel,
            List<FilterOption> options, String selected) {
        String current = selected == null ? "" : selected.strip();
        html.append("<label class=\"field field-compact\" for=\"filter-").append(name).append("\">")
                .append(label).append("\n<select id=\"filter-").append(name).append("\" name=\"")
                .append(name).append("\">\n")
                .append("<option value=\"\">").append(PageChrome.escape(emptyLabel))
                .append("</option>\n");
        boolean matched = false;
        for (FilterOption option : options) {
            boolean isSelected = !matched && !current.isEmpty()
                    && current.equalsIgnoreCase(option.value());
            if (isSelected) {
                matched = true;
            }
            html.append("<option value=\"").append(PageChrome.escape(option.value())).append('"');
            if (isSelected) {
                html.append(" selected");
            }
            html.append('>').append(PageChrome.escape(option.label())).append("</option>\n");
        }
        if (!current.isEmpty() && !matched) {
            html.append("<option value=\"").append(PageChrome.escape(current))
                    .append("\" selected>").append(PageChrome.escape(current))
                    .append("</option>\n");
        }
        html.append("</select>\n</label>\n");
    }

    private static void modeOption(StringBuilder html, String value, String label, String selected) {
        html.append("<option value=\"").append(value).append("\"");
        if (value.equalsIgnoreCase(selected)) {
            html.append(" selected");
        }
        html.append('>').append(label).append("</option>\n");
    }

    private static void appendStart(StringBuilder html) {
        html.append("<section class=\"card\" aria-labelledby=\"search-start-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<p class=\"eyebrow\">Getting started</p>\n")
                .append("<h2 id=\"search-start-title\">Search the index</h2>\n")
                .append("<p class=\"card-subtitle\">One query, read-only, no index changes.</p>\n")
                .append("</div>\n</div>\n")
                .append("<p>Enter a query to search the knowledge base. Results are grouped by ")
                .append("document and cite exact line ranges, so every passage can be opened and ")
                .append("checked in the source context.</p>\n")
                .append("<ul class=\"hint-list\">\n")
                .append("<li>Narrow with <strong>product</strong>, <strong>language</strong> or ")
                .append("<strong>license tag</strong> when you know the source.</li>\n")
                .append("<li>Use <code>mode=keyword</code> for pure BM25 or <code>mode=vector</code> ")
                .append("for embedding-only retrieval.</li>\n")
                .append("<li>Copy a citation such as <code>[12:L40-L52]</code> to quote a hit ")
                .append("outside this page.</li>\n")
                .append("</ul>\n")
                .append("</section>\n");
    }

    private static void appendError(StringBuilder html, String error) {
        html.append("<section class=\"callout callout-danger\" role=\"alert\" ")
                .append("aria-labelledby=\"search-error-title\">\n")
                .append("<span class=\"callout-icon\" aria-hidden=\"true\">&times;</span>\n")
                .append("<div class=\"callout-body\">\n")
                .append("<h2 id=\"search-error-title\">Search failed</h2>\n")
                .append("<p>").append(PageChrome.escape(error)).append("</p>\n")
                .append("<p class=\"meta\">The form above is still usable. Adjust the query or ")
                .append("filters and submit again; <code>mode=keyword</code> works without the ")
                .append("vector index.</p>\n")
                .append("</div>\n</section>\n");
    }

    private static void appendTransparency(StringBuilder html, SearchResult result) {
        String retrieval = result.timings() == null ? "n/a" : result.timings().totalMs() + " ms";
        html.append("<section class=\"card query-card\" aria-labelledby=\"query-title\">\n")
                .append("<div class=\"card-header\">\n<div>\n")
                .append("<h2 id=\"query-title\">Query transparency</h2>\n")
                .append("<p class=\"card-subtitle\">What the search engine actually ran.</p>\n")
                .append("</div>\n")
                .append("<span class=\"badge badge-info\">")
                .append(PageChrome.escape(result.mode())).append(" mode</span>\n")
                .append("</div>\n")
                .append("<dl class=\"query-grid\">\n");
        queryFact(html, "Original query", result.query(), true, true);
        queryFact(html, "Expanded query", result.expandedQuery(), true, true);
        queryFact(html, "Mode used", result.mode(), false, false);
        queryFact(html, "Passage rerank",
                result.passageReranked() ? "reordered" : "not reordered", false, false);
        queryFact(html, "Total matches", Long.toString(result.totalMatches()), false, false);
        queryFact(html, "Returned", Integer.toString(result.returned()), false, false);
        queryFact(html, "Truncated", result.truncated() ? "yes" : "no", false, false);
        queryFact(html, "Retrieval time", retrieval, false, false);
        html.append("</dl>\n");
        if (result.truncated()) {
            html.append("<p class=\"empty-state empty-state-warning\">More matches exist than ")
                    .append("were returned. Raise <code>top_k</code> or narrow the query to see ")
                    .append("the rest.</p>\n");
        }
        html.append("</section>\n");
    }

    private static void queryFact(StringBuilder html, String label, String value, boolean code,
            boolean wide) {
        html.append("<div class=\"query-fact");
        if (wide) {
            html.append(" query-fact-wide");
        }
        html.append("\">\n<dt>").append(PageChrome.escape(label)).append("</dt>\n<dd>");
        String shown = value == null || value.isBlank() ? "unknown" : value;
        if (code) {
            html.append("<code>").append(PageChrome.escape(shown)).append("</code>");
        } else {
            html.append(PageChrome.escape(shown));
        }
        html.append("</dd>\n</div>\n");
    }

    private static void appendZeroHits(StringBuilder html, String query) {
        html.append("<section class=\"card no-results\" aria-labelledby=\"no-hits-title\">\n")
                .append("<p class=\"eyebrow\">No hits</p>\n")
                .append("<h2 id=\"no-hits-title\">No matches for <span class=\"query-echo\">&ldquo;")
                .append(PageChrome.escape(query)).append("&rdquo;</span></h2>\n")
                .append("<p><code>total_matches=0</code>. The query reached the index, but no ")
                .append("passage matched with the current filters.</p>\n")
                .append("<ul class=\"hint-list\">\n")
                .append("<li>Change the <strong>product</strong> or clear the ")
                .append("<strong>language</strong> and <strong>license tag</strong> filters.</li>\n")
                .append("<li>Try <code>mode=keyword</code> to run BM25 without the vector branch.</li>\n")
                .append("<li>Broaden the query with fewer or more general terms.</li>\n")
                .append("</ul>\n")
                .append("<div class=\"empty-actions\">\n")
                .append("<a class=\"btn\" href=\"/search\">Start a new search</a>\n")
                .append("</div>\n")
                .append("</section>\n");
    }

    private static void appendResults(StringBuilder html, SearchResult result,
            Map<Long, String> presentations, Map<Long, List<DocumentAsset>> diagramsByDoc) {
        Map<String, Long> diagramOwners = diagramOwners(result.hits(), presentations,
                diagramsByDoc);
        Map<Long, List<RankedHit>> byDocument = new LinkedHashMap<>();
        int rank = 0;
        for (SearchHit hit : result.hits()) {
            rank++;
            byDocument.computeIfAbsent(hit.docId(), ignored -> new ArrayList<>())
                    .add(new RankedHit(hit, rank));
        }

        html.append("<section class=\"results\" aria-labelledby=\"results-title\">\n")
                .append("<div class=\"results-heading\">\n<div>\n")
                .append("<p class=\"eyebrow\">Results</p>\n")
                .append("<h2 id=\"results-title\">Grouped by document</h2>\n")
                .append("<p class=\"card-subtitle\">Best rank first; each hit links to its exact ")
                .append("lines in the read-only document view.</p>\n")
                .append("</div>\n")
                .append("<span class=\"badge badge-neutral\">")
                .append(hitCount(result.returned())).append(" &middot; ")
                .append(documentCount(byDocument.size())).append("</span>\n")
                .append("</div>\n");

        for (Map.Entry<Long, List<RankedHit>> group : byDocument.entrySet()) {
            appendDocumentGroup(html, group.getKey(), group.getValue(), presentations,
                    diagramsByDoc, diagramOwners);
        }
        html.append("</section>\n");
    }

    private static void appendDocumentGroup(StringBuilder html, long docId,
            List<RankedHit> rankedHits, Map<Long, String> presentations,
            Map<Long, List<DocumentAsset>> diagramsByDoc, Map<String, Long> diagramOwners) {
        SearchHit first = rankedHits.get(0).hit();
        String title = blankTo(first.title(), "(untitled document)");
        String product = joined(first.product(), first.productVersion());
        String documentPath = "/document/" + docId;

        html.append("<article class=\"result-doc card\" aria-labelledby=\"doc-").append(docId)
                .append("-title\">\n")
                .append("<header class=\"result-doc-header\">\n")
                .append("<div class=\"result-doc-heading\">\n")
                .append("<h3 id=\"doc-").append(docId).append("-title\"><a href=\"")
                .append(documentPath).append("\">").append(PageChrome.escape(title))
                .append("</a></h3>\n")
                .append("<p class=\"result-doc-sub\"><span class=\"doc-id\">Document <code>")
                .append(docId).append("</code></span>");
        List<String> details = new ArrayList<>();
        if (!product.isBlank()) {
            details.add(product);
        }
        addDetail(details, first.lang());
        addDetail(details, first.licenseTag());
        addDetail(details, first.sourceKind());
        if (!details.isEmpty()) {
            html.append(" &middot; ");
            for (int i = 0; i < details.size(); i++) {
                if (i > 0) {
                    html.append(" &middot; ");
                }
                html.append(PageChrome.escape(details.get(i)));
            }
        }
        html.append("</p>\n")
                .append("<div class=\"result-doc-actions\">\n")
                .append("<a class=\"result-doc-action\" href=\"").append(documentPath)
                .append("\">Open document</a>\n");
        if (first.pageFrom() != null) {
            appendPdfPageLink(html, docId, first.pageFrom(), "result-doc-action result-doc-pdf");
        }
        html.append("</div>\n")
                .append("</div>\n")
                .append("<span class=\"badge badge-neutral result-count\">")
                .append(hitCount(rankedHits.size())).append("</span>\n")
                .append("</header>\n")
                .append("<ol class=\"hit-list\">\n");
        for (RankedHit ranked : rankedHits) {
            appendHit(html, ranked, presentations.get(ranked.hit().chunkId()),
                    diagramsByDoc.getOrDefault(docId, List.of()), diagramOwners);
        }
        html.append("</ol>\n</article>\n");
    }

    /** Assigns each diagram to the best matching hit across the result page. */
    private static Map<String, Long> diagramOwners(List<SearchHit> hits,
            Map<Long, String> presentations, Map<Long, List<DocumentAsset>> diagramsByDoc) {
        Map<String, Long> owners = new LinkedHashMap<>();
        Map<String, Double> scores = new LinkedHashMap<>();
        for (SearchHit hit : hits) {
            for (DocumentAsset diagram : diagramsByDoc.getOrDefault(hit.docId(), List.of())) {
                int page = DiagramPresentation.page(diagram.logicalPath());
                if (!DiagramPresentation.covers(hit.pageFrom(), hit.pageTo(), page)) {
                    continue;
                }
                String key = hit.docId() + "|" + diagram.logicalPath();
                String text = hitText(hit, presentations.get(hit.chunkId()));
                double score = DiagramPresentation.score(diagram.description(), text);
                if (!scores.containsKey(key) || score > scores.get(key)) {
                    scores.put(key, score);
                    owners.put(key, hit.chunkId());
                }
            }
        }
        for (Map.Entry<String, Long> entry : new LinkedHashMap<>(owners).entrySet()) {
            DocumentAsset asset = findAsset(entry.getKey(), diagramsByDoc);
            double score = scores.getOrDefault(entry.getKey(), 0.0);
            if (asset != null && asset.description() != null && !asset.description().isBlank()
                    && score < DiagramPresentation.MIN_TEXT_SCORE) {
                owners.remove(entry.getKey());
            }
        }
        return owners;
    }

    private static DocumentAsset findAsset(String key,
            Map<Long, List<DocumentAsset>> diagramsByDoc) {
        int separator = key.indexOf('|');
        if (separator <= 0) {
            return null;
        }
        long docId;
        try {
            docId = Long.parseLong(key.substring(0, separator));
        } catch (NumberFormatException e) {
            return null;
        }
        String path = key.substring(separator + 1);
        for (DocumentAsset asset : diagramsByDoc.getOrDefault(docId, List.of())) {
            if (path.equals(asset.logicalPath())) {
                return asset;
            }
        }
        return null;
    }

    private static String hitText(SearchHit hit, String presentation) {
        String value = presentation != null && !presentation.isBlank()
                ? presentation : hit.snippet();
        return value == null ? "" : value.replaceAll("<[^>]+>", " ");
    }

    private static void appendHit(StringBuilder html, RankedHit ranked, String presentation,
            List<DocumentAsset> docDiagrams, Map<String, Long> diagramOwners) {
        SearchHit hit = ranked.hit();
        String citation = hit.citation();
        String deepLink = "/document/" + hit.docId() + "?chunk=" + hit.chunkId()
                + "&amp;lines=L" + hit.lineStart() + "-L" + hit.lineEnd()
                + "#chunk-" + hit.chunkId();
        String heading = blankTo(hit.headingPath(), "Document excerpt");
        String snippet = blankTo(hit.snippet(), "(no snippet available)");

        html.append("<li class=\"result-hit\">\n")
                .append("<div class=\"hit-head\">\n")
                .append("<span class=\"rank-chip\" title=\"Rank ").append(ranked.rank()).append("\">#")
                .append(ranked.rank()).append("</span>\n")
                .append("<div class=\"hit-heading\">\n")
                .append("<p class=\"heading\">").append(PageChrome.escape(heading)).append("</p>\n")
                .append("<p class=\"meta\">score ")
                .append(String.format(Locale.ROOT, "%.2f", hit.score()))
                .append(" &middot; lines ").append(hit.lineStart()).append("-")
                .append(hit.lineEnd());
        if (hit.hasPages()) {
            html.append(" &middot; S. ").append(PageChrome.escape(hit.pageRange()));
        }
        html.append("</p>\n")
                .append("</div>\n</div>\n");
        List<DocumentAsset> ownedDiagrams = new ArrayList<>();
        for (DocumentAsset diagram : docDiagrams) {
            Long owner = diagramOwners.get(ranked.hit().docId() + "|" + diagram.logicalPath());
            if (owner != null && owner == ranked.hit().chunkId()) {
                ownedDiagrams.add(diagram);
            }
        }
        String diagrams = DiagramPresentation.blockHtml(ranked.hit().docId(), ownedDiagrams);
        if (presentation != null && !presentation.isBlank()
                && presentation.length() <= MAX_PRESENTATION_CHARS) {
            StringBuilder body = new StringBuilder(
                    DefinitionListRenderer.enhance(presentation));
            if (!diagrams.isEmpty()) {
                DiagramPresentation.insertAfterSyntaxBlock(body, diagrams);
            }
            html.append("<div class=\"hit-presentation chunk-presentation\">")
                    .append(body).append("</div>\n");
        } else {
            html.append("<p class=\"snippet\">").append(PageChrome.escape(snippet))
                    .append("</p>\n");
            html.append(diagrams);
        }
        html.append("<div class=\"hit-footer\">\n")
                .append("<span class=\"citation\"><code>").append(PageChrome.escape(citation))
                .append("</code> <button class=\"copy-button\" type=\"button\" data-copy=\"")
                .append(PageChrome.escape(citation))
                .append("\" title=\"Copy citation\">Copy citation</button></span>\n")
                .append("<a class=\"hit-doc\" href=\"/document/").append(hit.docId())
                .append("\">Open document</a>\n")
                .append("<a class=\"hit-open\" href=\"").append(deepLink)
                .append("\">Open exact lines <span aria-hidden=\"true\">&rarr;</span></a>\n");
        if (hit.sourceLineStart() != null) {
            appendSourceLink(html, hit.docId(), hit.sourceLineStart(), "hit-source");
        }
        if (hit.pageFrom() != null) {
            appendPdfPageLink(html, hit.docId(), hit.pageFrom(), "hit-pdf");
        }
        html.append("</div>\n</li>\n");
    }

    /**
     * Links to the page-wise PDF viewer, never the full original PDF. The page
     * is rendered in a new tab so the search results stay in place.
     */
    private static void appendSourceLink(StringBuilder html, long docId, int line, String cssClass) {
        html.append("<a class=\"").append(cssClass).append("\" href=\"/document/").append(docId)
                .append("/source?line=").append(line).append("#L").append(line)
                .append("\" target=\"_blank\" rel=\"noopener\">Open ASCII source at line ")
                .append(line).append("</a>\n");
    }

    private static void appendPdfPageLink(StringBuilder html, long docId, int page, String cssClass) {
        html.append("<a class=\"").append(cssClass).append("\" href=\"/document/").append(docId)
                .append("/pdf/view?page=").append(page)
                .append("\" target=\"_blank\" rel=\"noopener\">Open PDF page ")
                .append(page).append("</a>\n");
    }

    private static String hitCount(int count) {
        return count == 1 ? "1 hit" : count + " hits";
    }

    private static String documentCount(int count) {
        return count == 1 ? "1 document" : count + " documents";
    }

    private static void addDetail(List<String> details, String value) {
        if (value != null && !value.isBlank()) {
            details.add(value.strip());
        }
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

    private record RankedHit(SearchHit hit, int rank) {
    }
}
