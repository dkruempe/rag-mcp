package io.github.dkruempe.kb.ingest.parse;

import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.util.UrlRedaction;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.nodes.Node;
import org.jsoup.nodes.TextNode;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Parser for HTML documentation pages.
 *
 * <p>The parser removes obvious boilerplate, picks the main content element
 * (configurable through {@link SourceConfig#mainSelector()}) and walks the DOM
 * in document order. Headings start sections, everything else becomes one of
 * the {@link NormBlock} variants. The walk never descends into an element after
 * emitting a block, which avoids duplicated paragraphs from nested markup.</p>
 *
 * <p>Stateless and therefore safe to share between threads.</p>
 */
@Component
public class HtmlDocumentParser implements DocumentParser {

    /** Elements that never carry documentation content. */
    private static final String BOILERPLATE_SELECTOR = String.join(", ",
            "script", "style", "nav", "header", "footer", "aside", "form",
            "noscript", "iframe", ".breadcrumb", "[role=navigation]",
            "[aria-hidden=true]");

    private static final String HEADING_OR_PARAGRAPH = "h1, h2, h3, h4, h5, h6, p";

    @Override
    public boolean supports(String mime, String uri) {
        String normalizedMime = baseMime(mime);
        if ("text/html".equals(normalizedMime) || "application/xhtml+xml".equals(normalizedMime)) {
            return true;
        }
        return endsWithIgnoringQuery(uri, ".html", ".htm");
    }

    @Override
    public NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config) {
        String baseUri = candidate != null && candidate.uri() != null
                ? candidate.uri()
                : raw.uri() == null ? "" : raw.uri();
        String html = new String(raw.content(), StandardCharsets.UTF_8);
        Document document = Jsoup.parse(html, baseUri);

        removeBoilerplate(document);
        Element main = selectMain(document, config);
        String title = resolveTitle(main, document, candidate);

        SectionCollector collector = new SectionCollector(title);
        walk(main, collector);
        List<NormSection> sections = collector.finish();

        if (sections.isEmpty()) {
            throw new MalformedDocumentException(
                    "HTML document contains no extractable content: " + UrlRedaction.safe(baseUri));
        }

        String uri = candidate != null && candidate.uri() != null ? candidate.uri() : raw.uri();
        return new NormDoc(
                candidate == null ? null : candidate.externalId(),
                uri,
                title,
                firstNonBlank(config == null ? null : config.product(),
                        candidate == null ? null : candidate.product()),
                firstNonBlank(config == null ? null : config.version(),
                        candidate == null ? null : candidate.productVersion()),
                firstNonBlank(config == null ? null : config.lang(),
                        candidate == null ? null : candidate.lang()),
                null,
                "text/html",
                sections);
    }

    // ------------------------------------------------------------------
    // Boilerplate and main content selection
    // ------------------------------------------------------------------

    private void removeBoilerplate(Document document) {
        document.select(BOILERPLATE_SELECTOR).remove();

        // Table-of-contents and feedback widgets are announced through class
        // or id fragments rather than stable element names.
        for (Element element : new ArrayList<>(document.getAllElements())) {
            if (element == document) {
                continue;
            }
            String marker = (element.id() + " " + element.className()).toLowerCase(Locale.ROOT);
            if (marker.contains("toc") || marker.contains("feedback")) {
                element.remove();
            }
        }
    }

    /**
     * Returns the first element matching one of the configured CSS selectors
     * that actually contains a heading or a paragraph. Order of the selectors
     * is significant; {@code body} is the final fallback.
     */
    private Element selectMain(Document document, SourceConfig config) {
        String selector = config == null || config.mainSelector() == null || config.mainSelector().isBlank()
                ? "main, article, [role=main], body"
                : config.mainSelector();

        for (String part : selector.split(",")) {
            String css = part.strip();
            if (css.isEmpty()) {
                continue;
            }
            List<Element> matches;
            try {
                matches = document.select(css);
            } catch (RuntimeException ex) {
                // Invalid configured selector: ignore it instead of failing the document.
                continue;
            }
            for (Element element : matches) {
                if (element.selectFirst(HEADING_OR_PARAGRAPH) != null) {
                    return element;
                }
            }
        }

        Element body = document.body();
        return body != null ? body : document;
    }

    private String resolveTitle(Element main, Document document, IngestCandidate candidate) {
        Element h1 = main.selectFirst("h1");
        if (h1 != null) {
            String text = TextNormalizer.normalizeProse(h1.text());
            if (!text.isEmpty()) {
                return text;
            }
        }
        String documentTitle = TextNormalizer.normalizeProse(document.title());
        if (!documentTitle.isEmpty()) {
            return documentTitle;
        }
        return candidate == null ? null : candidate.title();
    }

    // ------------------------------------------------------------------
    // DOM walk
    // ------------------------------------------------------------------

    private void walk(Element container, SectionCollector out) {
        for (Node node : container.childNodes()) {
            if (node instanceof Element element) {
                handleElement(element, out);
            } else if (node instanceof TextNode textNode && !textNode.isBlank()) {
                String text = TextNormalizer.normalizeProse(textNode.text());
                if (!text.isEmpty()) {
                    out.add(new NormBlock.Prose(text));
                }
            }
        }
    }

    private void handleElement(Element element, SectionCollector out) {
        String tag = element.normalName();

        if (tag.length() == 2 && tag.charAt(0) == 'h' && tag.charAt(1) >= '1' && tag.charAt(1) <= '6') {
            int level = tag.charAt(1) - '0';
            String heading = TextNormalizer.normalizeProse(element.text());
            String id = element.id();
            out.beginSection(level, heading, id.isBlank() ? null : id);
            return;
        }

        switch (tag) {
            case "pre" -> {
                String code = TextNormalizer.normalizeBlock(element.wholeText());
                if (!code.isBlank()) {
                    out.add(new NormBlock.Code(code, codeLanguage(element)));
                }
            }
            case "table" -> {
                String markdown = markdownTable(element);
                if (!markdown.isEmpty()) {
                    out.add(new NormBlock.Table(markdown));
                }
            }
            case "ul", "ol" -> {
                List<String> items = listItems(element);
                if (!items.isEmpty()) {
                    out.add(new NormBlock.ListItems(items));
                }
            }
            case "blockquote", "p" -> addProse(element.text(), out);
            default -> walk(element, out);
        }
    }

    private void addProse(String rawText, SectionCollector out) {
        String text = TextNormalizer.normalizeProse(rawText);
        if (!text.isEmpty()) {
            out.add(new NormBlock.Prose(text));
        }
    }

    /**
     * Flattens a list into plain strings. Nested lists are folded into the text
     * of their parent item because {@link Element#text()} already includes the
     * descendants.
     */
    private List<String> listItems(Element list) {
        List<String> items = new ArrayList<>();
        for (Element item : list.children()) {
            if (!"li".equals(item.normalName())) {
                continue;
            }
            String text = TextNormalizer.normalizeProse(item.text());
            if (!text.isEmpty()) {
                items.add(text);
            }
        }
        if (items.isEmpty()) {
            for (Element item : list.select("li")) {
                String text = TextNormalizer.normalizeProse(item.text());
                if (!text.isEmpty()) {
                    items.add(text);
                    break;
                }
            }
        }
        return items;
    }

    private String codeLanguage(Element pre) {
        for (String className : pre.classNames()) {
            String language = languageFromClass(className);
            if (language != null) {
                return language;
            }
        }
        Element code = pre.selectFirst("code");
        if (code != null) {
            for (String className : code.classNames()) {
                String language = languageFromClass(className);
                if (language != null) {
                    return language;
                }
            }
        }
        return "";
    }

    private String languageFromClass(String className) {
        String lower = className.toLowerCase(Locale.ROOT);
        if (lower.startsWith("language-") && lower.length() > "language-".length()) {
            return className.substring("language-".length());
        }
        if (lower.startsWith("lang-") && lower.length() > "lang-".length()) {
            return className.substring("lang-".length());
        }
        return null;
    }

    // ------------------------------------------------------------------
    // Tables
    // ------------------------------------------------------------------

    /**
     * Renders a table as GitHub-flavoured Markdown. The first non-empty row is
     * the header row; short rows are padded and pipes/newlines are escaped.
     */
    String markdownTable(Element table) {
        List<Element> rowElements = new ArrayList<>();
        collectRows(table, rowElements);
        if (rowElements.isEmpty()) {
            return "";
        }

        List<List<String>> rows = new ArrayList<>();
        for (Element row : rowElements) {
            List<String> cells = new ArrayList<>();
            for (Element cell : row.children()) {
                String tag = cell.normalName();
                if ("td".equals(tag) || "th".equals(tag)) {
                    cells.add(escapeCell(TextNormalizer.normalizeProse(cell.text())));
                }
            }
            if (!cells.isEmpty() && cells.stream().anyMatch(cell -> !cell.isEmpty())) {
                rows.add(cells);
            }
        }
        if (rows.isEmpty()) {
            return "";
        }

        int columns = rows.stream().mapToInt(List::size).max().orElse(0);
        if (columns == 0) {
            return "";
        }

        StringBuilder markdown = new StringBuilder();
        appendRow(markdown, rows.get(0), columns);
        markdown.append('|');
        for (int i = 0; i < columns; i++) {
            markdown.append(" --- |");
        }
        markdown.append('\n');
        for (int i = 1; i < rows.size(); i++) {
            appendRow(markdown, rows.get(i), columns);
        }
        return markdown.toString().stripTrailing();
    }

    private void collectRows(Element parent, List<Element> rows) {
        for (Element child : parent.children()) {
            switch (child.normalName()) {
                case "tr" -> rows.add(child);
                case "thead", "tbody", "tfoot" -> collectRows(child, rows);
                default -> {
                    // Nested tables are rendered on their own; ignore other wrappers.
                }
            }
        }
    }

    private void appendRow(StringBuilder out, List<String> cells, int columns) {
        out.append('|');
        for (int i = 0; i < columns; i++) {
            out.append(' ').append(i < cells.size() ? cells.get(i) : "").append(" |");
        }
        out.append('\n');
    }

    private String escapeCell(String cell) {
        return cell.replace("\\", "\\\\")
                .replace("|", "\\|")
                .replace("\n", " ")
                .replace("\r", " ");
    }

    // ------------------------------------------------------------------
    // Helpers
    // ------------------------------------------------------------------

    private static String baseMime(String mime) {
        if (mime == null) {
            return null;
        }
        String value = mime.strip().toLowerCase(Locale.ROOT);
        int parameter = value.indexOf(';');
        return parameter >= 0 ? value.substring(0, parameter).strip() : value;
    }

    private static boolean endsWithIgnoringQuery(String uri, String... suffixes) {
        if (uri == null) {
            return false;
        }
        String path = uri.toLowerCase(Locale.ROOT);
        int query = path.indexOf('?');
        if (query >= 0) {
            path = path.substring(0, query);
        }
        int fragment = path.indexOf('#');
        if (fragment >= 0) {
            path = path.substring(0, fragment);
        }
        for (String suffix : suffixes) {
            if (path.endsWith(suffix)) {
                return true;
            }
        }
        return false;
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }

    /**
     * Per-invocation mutable section builder; keeps the parser itself
     * stateless.
     */
    private static final class SectionCollector {

        private final List<NormSection> sections = new ArrayList<>();
        private final List<NormBlock> blocks = new ArrayList<>();
        private int level = 1;
        private String heading;
        private String anchor;

        private SectionCollector(String preambleHeading) {
            this.heading = preambleHeading;
        }

        private void beginSection(int level, String heading, String anchor) {
            flush();
            this.level = level;
            this.heading = heading;
            this.anchor = anchor;
        }

        private void add(NormBlock block) {
            blocks.add(block);
        }

        private List<NormSection> finish() {
            flush();
            return List.copyOf(sections);
        }

        /**
         * Emits the current section when it carries content. Headings without
         * any following content are dropped; otherwise empty sections would
         * pollute the chunk stream.
         */
        private void flush() {
            if (!blocks.isEmpty()) {
                sections.add(new NormSection(level, heading, anchor, null, null, List.copyOf(blocks)));
                blocks.clear();
            }
        }
    }
}
