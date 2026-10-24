package org.example.kb.ingest.parse;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Locale;

import org.commonmark.ext.gfm.tables.TablesExtension;
import org.commonmark.node.Node;
import org.commonmark.parser.Parser;
import org.commonmark.renderer.html.HtmlRenderer;
import org.example.kb.domain.norm.NormDoc;
import org.example.kb.ingest.IngestCandidate;
import org.example.kb.ingest.RawDocument;
import org.example.kb.ingest.SourceConfig;
import org.springframework.stereotype.Component;

/**
 * Markdown is converted to HTML and then handed to the existing HTML parser.
 * This keeps heading/code/table/list handling in one place.
 */
@Component
public class MarkdownParser implements DocumentParser {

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
        String markdown = new String(raw.content(), StandardCharsets.UTF_8);
        if (markdown.startsWith("\uFEFF")) {
            markdown = markdown.substring(1);
        }
        markdown = stripFrontMatter(markdown);

        Node document = parser.parse(markdown);
        String html = renderer.render(document);
        RawDocument htmlDocument = new RawDocument(
                html.getBytes(StandardCharsets.UTF_8), "text/html", raw.uri());
        return htmlParser.parse(htmlDocument, candidate, config);
    }

    private static String stripFrontMatter(String markdown) {
        String text = markdown;
        if (!text.startsWith("---")) {
            return text;
        }
        int firstLineEnd = text.indexOf('\n');
        if (firstLineEnd < 0) {
            return text;
        }
        int closing = text.indexOf("\n---", firstLineEnd);
        if (closing < 0) {
            return text;
        }
        int after = closing + "\n---".length();
        return after < text.length() ? text.substring(after).stripLeading() : text;
    }
}
