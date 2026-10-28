package org.example.kb.index;

import java.io.IOException;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.TotalHits;
import org.apache.lucene.search.uhighlight.DefaultPassageFormatter;
import org.apache.lucene.search.uhighlight.UnifiedHighlighter;

/**
 * Produces plain-text snippets. The default formatter would add &lt;b&gt; tags,
 * which then end up in MCP tool output and confuse clients.
 */
final class SnippetExtractor {

    /** Characters of context before an exact code in a plain-text window. */
    private static final int CONTEXT_BEFORE = 300;
    private static final Pattern SQL_CODE_IDENTIFIER =
            Pattern.compile("^sqlcode\\s+(-?\\d{3,5})$");

    private final UnifiedHighlighter highlighter;
    private final int maxChars;

    SnippetExtractor(IndexSearcher searcher, Analyzer analyzer, int maxSnippetTokens) {
        this.maxChars = Math.max(200, maxSnippetTokens * 4);
        this.highlighter = UnifiedHighlighter.builder(searcher, analyzer)
                .withMaxLength(maxChars)
                .withFormatter(new DefaultPassageFormatter("", "", " ... ", false))
                .build();
    }

    String extract(Document document, ScoreDoc scoreDoc, Query query) throws IOException {
        if (query == null) {
            return fallback(document);
        }
        TopDocs single = new TopDocs(
                new TotalHits(1, TotalHits.Relation.EQUAL_TO), new ScoreDoc[] {scoreDoc});
        String[] fragments = highlighter.highlight(LuceneFields.BODY, query, single);
        if (fragments.length > 0 && fragments[0] != null && !fragments[0].isBlank()) {
            return fragments[0].strip();
        }
        return fallback(document);
    }

    /**
     * Highlighter output that must show an exact SQL code. A code such as
     * "-917" can sit late in a long Codes chunk whose earlier text contains the
     * query's prose terms; the highlighter then returns an earlier passage and
     * the user never sees the matching row. When the identifier restriction
     * matched a concrete code that the fragment does not show, fall back to a
     * plain-text window around the first occurrence of that code.
     */
    String extract(Document document, ScoreDoc scoreDoc, Query query, Set<String> identifiers)
            throws IOException {
        String snippet = extract(document, scoreDoc, query);
        String code = preferredSqlCode(identifiers);
        if (code == null || indexOfCode(snippet, code) >= 0) {
            return snippet;
        }
        String body = document.get(LuceneFields.BODY);
        if (body == null) {
            return snippet;
        }
        int hit = indexOfCode(body, code);
        return hit < 0 ? snippet : window(body, hit, code.length());
    }

    /** Plain text window for vector-only hits, where no query terms exist. */
    String fallback(Document document) {
        String body = document.get(LuceneFields.BODY);
        if (body == null) {
            return "";
        }
        return body.length() <= maxChars ? body : body.substring(0, maxChars).strip() + " ...";
    }

    /** The negative (catalog) code wins over its unsigned duplicate. */
    private static String preferredSqlCode(Set<String> identifiers) {
        if (identifiers == null || identifiers.isEmpty()) {
            return null;
        }
        String positive = null;
        for (String identifier : identifiers) {
            Matcher matcher = SQL_CODE_IDENTIFIER.matcher(identifier);
            if (!matcher.matches()) {
                continue;
            }
            String digits = matcher.group(1);
            if (digits.startsWith("-")) {
                return digits;
            }
            if (positive == null) {
                positive = digits;
            }
        }
        return positive;
    }

    private static int indexOfCode(String text, String code) {
        if (text == null || text.isEmpty()) {
            return -1;
        }
        Matcher matcher = Pattern.compile(
                "(?<![\\w-])" + Pattern.quote(code) + "(?!\\w)").matcher(text);
        return matcher.find() ? matcher.start() : -1;
    }

    private String window(String body, int hit, int codeLength) {
        int before = Math.min(CONTEXT_BEFORE, Math.max(40, maxChars / 2));
        int start = Math.max(0, hit - before);
        if (start > 0) {
            int newline = body.indexOf('\n', start);
            if (newline >= 0 && newline < hit) {
                start = newline + 1;
            }
        }
        int end = Math.min(body.length(), start + maxChars);
        if (end < body.length()) {
            int newline = body.lastIndexOf('\n', end);
            if (newline > hit + codeLength) {
                end = newline;
            }
        }
        String text = body.substring(start, end).strip();
        String prefix = start > 0 ? " ... " : "";
        String suffix = end < body.length() ? " ... " : "";
        return prefix + text + suffix;
    }
}
