package io.github.dkruempe.kb.ingest.parse;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Heading;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import io.github.dkruempe.kb.domain.norm.NormBlock;
import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.domain.norm.NormSection;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.MalformedDocumentException;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import io.github.dkruempe.kb.util.UrlRedaction;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Markdown is converted to HTML and then handed to the existing HTML parser.
 * This keeps heading/code/table/list handling in one place.
 *
 * <p>YAML front matter is removed before parsing; a {@code title} entry is kept
 * and injected as an H1 when the CommonMark AST has no level-1 heading of its
 * own. Liquid/Jekyll tags are stripped by {@link MarkdownPreprocessor}.</p>
 *
 * <p>A page whose body is empty after this preprocessing is valid but not
 * indexable: without a front-matter title it raises {@link EmptyDocumentException},
 * with one it becomes a title-only document.</p>
 *
 * <p>The same holds for redirect/stub pages whose remaining body is raw HTML
 * ({@code <link>}/{@code <script>}) or a lone heading with nothing after it:
 * the HTML parser finds no populated section, so the front-matter title is
 * used as the single retrieval unit instead of failing the document.</p>
 */
@Component
public class MarkdownParser implements DocumentParser {

    private static final Logger log = LoggerFactory.getLogger(MarkdownParser.class);

    private final Parser parser;
    private final HtmlRenderer renderer;
    private final HtmlDocumentParser htmlParser = new HtmlDocumentParser();

    public MarkdownParser() {
        this.parser = Parser.builder()
                .extensions(List.of(TablesExtension.create()))
                .build();
        this.renderer = HtmlRenderer.builder()
                .extensions(List.of(TablesExtension.create()))
                .build();
    }

    @Override
    public boolean supports(String mime, String uri) {
        String normalized = mime == null ? "" : mime.toLowerCase(Locale.ROOT).split(";", 2)[0].strip();
        if ("text/markdown".equals(normalized) || "text/x-markdown".equals(normalized)) {
            return true;
        }
        String lowerUri = uri == null ? "" : uri.toLowerCase(Locale.ROOT);
        return lowerUri.endsWith(".md") || lowerUri.endsWith(".markdown");
    }

    @Override
    public NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config) {
        String markdown = normalizeLineEndings(new String(raw.content(), StandardCharsets.UTF_8));
        if (markdown.startsWith("\uFEFF")) {
            markdown = markdown.substring(1);
        }
        String title = frontMatterTitle(markdown);
        markdown = stripFrontMatter(markdown);
        markdown = MarkdownPreprocessor.preprocess(markdown);

        Node document = parser.parse(markdown);
        boolean titleOnly = markdown.isBlank() && title != null && !title.isBlank();
        if (title != null && !title.isBlank() && !hasLevelOneHeading(document)) {
            markdown = "# " + title + "\n\n" + markdown;
            document = parser.parse(markdown);
        }
        if (markdown.isBlank()) {
            throw new EmptyDocumentException(
                    "Markdown document contains no indexable content: " + documentReference(raw, candidate));
        }
        if (titleOnly) {
            return titleOnlyDocument(raw, candidate, title, config);
        }
        String html = renderer.render(document);
        RawDocument htmlDocument = new RawDocument(
                html.getBytes(StandardCharsets.UTF_8), "text/html", raw.uri());
        try {
            return htmlParser.parse(htmlDocument, candidate, config);
        } catch (MalformedDocumentException e) {
            // Redirect/stub pages render as HTML that holds no populated
            // section: only raw <link>/<script> markup, or a lone heading with
            // nothing after it. With a front-matter title the title alone is
            // the retrieval unit; without one the page is genuinely empty.
            if (title != null && !title.isBlank()) {
                log.warn("Markdown document has no populated section; using the title-only "
                        + "fallback: {}", documentReference(raw, candidate));
                return titleOnlyDocument(raw, candidate, title, config);
            }
            throw new EmptyDocumentException(
                    "Markdown document contains no indexable content: " + documentReference(raw, candidate));
        }
    }

    /**
     * Human-readable document reference for error messages. Never echoes the
     * raw URI: a source URL can carry a token in its query or userinfo.
     */
    private static String documentReference(RawDocument raw, IngestCandidate candidate) {
        return candidate != null && candidate.externalId() != null
                && !candidate.externalId().isBlank()
                        ? candidate.externalId()
                        : UrlRedaction.safe(raw.uri());
    }

    /**
     * A stub page whose only content is its front-matter title. Passing an
     * H1-only HTML body to {@link HtmlDocumentParser} would drop the empty
     * section and report the page as malformed, so the title is built as the
     * single retrieval unit here instead.
     */
    private static NormDoc titleOnlyDocument(RawDocument raw, IngestCandidate candidate,
            String title, SourceConfig config) {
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
                List.of(new NormSection(1, title, null, null, null,
                        List.of(new NormBlock.Prose(title)))));
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return preferred != null && !preferred.isBlank() ? preferred : fallback;
    }

    /**
     * Normalizes Windows ({@code \r\n}) and legacy Mac ({@code \r}) line
     * endings before any structural parsing so CRLF front matter, fences and
     * indented code are recognized exactly like their LF equivalents.
     */
    private static String normalizeLineEndings(String markdown) {
        if (markdown.indexOf('\r') < 0) {
            return markdown;
        }
        return markdown.replace("\r\n", "\n").replace('\r', '\n');
    }

    /**
     * Reads the column-0 {@code title} entry from a leading YAML front matter
     * block. Nested keys are ignored; a trailing {@code # comment} is removed
     * and matching single or double quotes are stripped from the value.
     */
    private static String frontMatterTitle(String markdown) {
        FrontMatterBlock block = frontMatterBlock(markdown);
        if (block == null) {
            return null;
        }
        for (String line : block.body().split("\n", -1)) {
            if (!line.startsWith("title:")) {
                continue;
            }
            String value = unquote(stripComment(line.substring("title:".length())).strip());
            return value.isEmpty() ? null : value;
        }
        return null;
    }

    /** Removes an unquoted YAML {@code # comment} that starts after whitespace. */
    private static String stripComment(String value) {
        boolean singleQuoted = false;
        boolean doubleQuoted = false;
        for (int i = 0; i < value.length(); i++) {
            char current = value.charAt(i);
            if (current == '\'' && !doubleQuoted) {
                singleQuoted = !singleQuoted;
            } else if (current == '"' && !singleQuoted) {
                doubleQuoted = !doubleQuoted;
            } else if (current == '#' && !singleQuoted && !doubleQuoted
                    && (i == 0 || Character.isWhitespace(value.charAt(i - 1)))) {
                return value.substring(0, i);
            }
        }
        return value;
    }

    private static String unquote(String value) {
        if (value.length() >= 2) {
            char first = value.charAt(0);
            char last = value.charAt(value.length() - 1);
            if ((first == '"' && last == '"') || (first == '\'' && last == '\'')) {
                return value.substring(1, value.length() - 1).strip();
            }
        }
        return value;
    }

    private static boolean hasLevelOneHeading(Node node) {
        for (Node child = node.getFirstChild(); child != null; child = child.getNext()) {
            if (child instanceof Heading heading && heading.getLevel() == 1) {
                return true;
            }
            if (hasLevelOneHeading(child)) {
                return true;
            }
        }
        return false;
    }

    private static String stripFrontMatter(String markdown) {
        FrontMatterBlock block = frontMatterBlock(markdown);
        if (block == null) {
            return markdown;
        }
        return block.end() < markdown.length()
                ? markdown.substring(block.end()).stripLeading()
                : "";
    }

    /**
     * The body of a leading YAML front matter block and the offset just after
     * its closing delimiter. Shared by title extraction and stripping so both
     * agree on where the block starts and ends. Only a standalone
     * {@code ---} line closes the block; {@code ----} or {@code --- text} is
     * content.
     */
    private static FrontMatterBlock frontMatterBlock(String markdown) {
        if (!markdown.startsWith("---")) {
            return null;
        }
        int firstLineEnd = markdown.indexOf('\n');
        if (firstLineEnd < 0) {
            return null;
        }
        int lineStart = firstLineEnd + 1;
        int index = lineStart;
        while (index <= markdown.length()) {
            int lineEnd = markdown.indexOf('\n', index);
            int end = lineEnd < 0 ? markdown.length() : lineEnd;
            if (isFrontMatterClose(markdown, index, end)) {
                int bodyEnd = index > lineStart ? index - 1 : lineStart;
                return new FrontMatterBlock(markdown.substring(lineStart, bodyEnd), end);
            }
            if (lineEnd < 0) {
                break;
            }
            index = lineEnd + 1;
        }
        return null;
    }

    /** A closing delimiter is {@code ---} with only spaces/tabs after it. */
    private static boolean isFrontMatterClose(String markdown, int start, int end) {
        if (end - start < 3 || !markdown.startsWith("---", start)) {
            return false;
        }
        for (int i = start + 3; i < end; i++) {
            char current = markdown.charAt(i);
            if (current != ' ' && current != '\t') {
                return false;
            }
        }
        return true;
    }

    private record FrontMatterBlock(String body, int end) {
    }
}
