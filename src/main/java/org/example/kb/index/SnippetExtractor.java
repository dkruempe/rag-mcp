package org.example.kb.index;

import java.io.IOException;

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

    /** Plain text window for vector-only hits, where no query terms exist. */
    String fallback(Document document) {
        String body = document.get(LuceneFields.BODY);
        if (body == null) {
            return "";
        }
        return body.length() <= maxChars ? body : body.substring(0, maxChars).strip() + " ...";
    }
}
