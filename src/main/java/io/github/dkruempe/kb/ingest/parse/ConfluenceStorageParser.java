package io.github.dkruempe.kb.ingest.parse;

import java.nio.charset.StandardCharsets;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.norm.NormDoc;
import io.github.dkruempe.kb.ingest.IngestCandidate;
import io.github.dkruempe.kb.ingest.RawDocument;
import io.github.dkruempe.kb.ingest.SourceConfig;
import org.springframework.stereotype.Component;

/**
 * Confluence storage format is XHTML with Atlassian macros. This parser
 * rewrites the common macros into plain HTML (code blocks, rich-text bodies,
 * page links) and delegates the rest to {@link HtmlDocumentParser}.
 */
@Component
public class ConfluenceStorageParser implements DocumentParser {

    public static final String STORAGE_MIME = "application/vnd.confluence.storage+xml";

    private static final Pattern CODE_MACRO = Pattern.compile(
            "(?is)<ac:structured-macro[^>]*ac:name\\s*=\\s*\"code\"[^>]*>(.*?)</ac:structured-macro>");
    private static final Pattern NOFORMAT_MACRO = Pattern.compile(
            "(?is)<ac:structured-macro[^>]*ac:name\\s*=\\s*\"noformat\"[^>]*>(.*?)</ac:structured-macro>");
    private static final Pattern PLAIN_TEXT_BODY = Pattern.compile(
            "(?is)<ac:plain-text-body[^>]*>(.*?)</ac:plain-text-body>");
    private static final Pattern LANGUAGE_PARAM = Pattern.compile(
            "(?is)<ac:parameter[^>]*ac:name\\s*=\\s*\"language\"[^>]*>(.*?)</ac:parameter>");
    private static final Pattern PAGE_LINK = Pattern.compile(
            "(?is)<ri:page\\b[^>]*?ri:content-title\\s*=\\s*\"([^\"]*)\"[^>]*?/?>");
    private static final Pattern ATTACHMENT_LINK = Pattern.compile(
            "(?is)<ri:attachment\\b[^>]*?ri:filename\\s*=\\s*\"([^\"]*)\"[^>]*?/?>");
    private static final Pattern IMAGE_BLOCK = Pattern.compile(
            "(?is)<ac:image\\b.*?</ac:image>|<ac:image\\b[^>]*/?>");

    private final HtmlDocumentParser htmlParser;

    public ConfluenceStorageParser(HtmlDocumentParser htmlParser) {
        this.htmlParser = htmlParser;
    }

    @Override
    public boolean supports(String mime, String uri) {
        return STORAGE_MIME.equals(mime);
    }

    @Override
    public NormDoc parse(RawDocument raw, IngestCandidate candidate, SourceConfig config) {
        String storage = new String(raw.content(), StandardCharsets.UTF_8);
        String html = toHtml(storage);
        RawDocument transformed = new RawDocument(
                html.getBytes(StandardCharsets.UTF_8), "text/html", raw.uri());
        return htmlParser.parse(transformed, candidate, config);
    }

    static String toHtml(String storage) {
        if (storage == null || storage.isBlank()) {
            return "";
        }
        String html = replaceCode(CODE_MACRO, storage, true);
        html = replaceCode(NOFORMAT_MACRO, html, false);

        html = html.replaceAll("(?is)<ac:parameter\\b[^>]*>.*?</ac:parameter>", "");
        html = html.replaceAll("(?is)<ac:placeholder\\b[^>]*>.*?</ac:placeholder>", "");
        html = IMAGE_BLOCK.matcher(html).replaceAll("");
        html = html.replaceAll("(?is)</?ac:rich-text-body[^>]*>", "");
        html = html.replaceAll("(?is)</?ac:plain-text-body[^>]*>", "");
        html = html.replaceAll("(?is)</?ac:plain-text-link-body[^>]*>", "");
        html = html.replaceAll("(?is)</?ac:link[^>]*>", "");
        html = replaceFirstGroup(PAGE_LINK, html);
        html = replaceFirstGroup(ATTACHMENT_LINK, html);
        html = html.replaceAll("(?is)<ri:[a-z-]+\\b[^>]*/?>", "");
        html = html.replaceAll("(?is)</?ac:structured-macro[^>]*>", "");
        html = html.replaceAll("(?is)</?ac:[a-z-]+\\b[^>]*>", "");
        html = html.replace("<![CDATA[", "").replace("]]>", "");
        return html;
    }

    private static String replaceCode(Pattern macro, String html, boolean withLanguage) {
        Matcher matcher = macro.matcher(html);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            String body = matcher.group(1);
            String code = firstGroup(PLAIN_TEXT_BODY, body, body)
                    .replace("<![CDATA[", "")
                    .replace("]]>", "");
            String language = withLanguage ? firstGroup(LANGUAGE_PARAM, body, "").strip() : "";
            language = language.replaceAll("[^A-Za-z0-9+#-]", "");
            String css = language.isBlank() ? "" : " class=\"language-" + language + "\"";
            matcher.appendReplacement(out, Matcher.quoteReplacement(
                    "<pre" + css + ">" + escape(code) + "</pre>"));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String firstGroup(Pattern pattern, String input, String fallback) {
        Matcher matcher = pattern.matcher(input);
        return matcher.find() ? matcher.group(1) : fallback;
    }

    private static String replaceFirstGroup(Pattern pattern, String input) {
        Matcher matcher = pattern.matcher(input);
        StringBuilder out = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(out, Matcher.quoteReplacement(matcher.group(1)));
        }
        matcher.appendTail(out);
        return out.toString();
    }

    private static String escape(String value) {
        return value.replace("&", "&amp;")
                .replace("<", "&lt;")
                .replace(">", "&gt;");
    }
}
