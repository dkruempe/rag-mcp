package io.github.dkruempe.kb.index;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.lucene.analysis.Analyzer;
import org.apache.lucene.document.Document;
import org.apache.lucene.index.Term;
import org.apache.lucene.search.IndexSearcher;
import org.apache.lucene.search.Query;
import org.apache.lucene.search.QueryVisitor;
import org.apache.lucene.search.ScoreDoc;
import org.apache.lucene.search.TopDocs;
import org.apache.lucene.search.TotalHits;
import org.apache.lucene.search.uhighlight.DefaultPassageFormatter;
import org.apache.lucene.search.uhighlight.UnifiedHighlighter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Produces plain-text snippets. The default formatter would add &lt;b&gt; tags,
 * which then end up in MCP tool output and confuse clients.
 */
final class SnippetExtractor {

    private static final Logger log = LoggerFactory.getLogger(SnippetExtractor.class);

    /** Characters of context before an exact code in a plain-text window. */
    private static final int CONTEXT_BEFORE = 300;
    private static final Pattern SQL_CODE_IDENTIFIER =
            Pattern.compile("^sqlcode\\s+(-?\\d{3,5})$");
    private static final Pattern WORD_SEPARATOR = Pattern.compile("[^\\p{L}\\p{N}_]+");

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
        Set<String> queryTerms = contentTerms(queryTerms(query));
        String body = document.get(LuceneFields.BODY);
        if (fragments.length > 0 && fragments[0] != null && !fragments[0].isBlank()) {
            String fragment = fragments[0].strip();
            // The highlighter stays the primary path. Only a fragment that
            // carries none of the query's content tokens is replaced, because
            // such a window does not help answer the question.
            if (queryTerms.isEmpty() || containsAnyTerm(fragment, queryTerms)) {
                return fragment;
            }
            String passage = selectPassage(body, queryTerms, maxChars);
            if (!passage.isBlank()) {
                logFallback("no-query-term", document, queryTerms, passage);
                return passage;
            }
            return fragment;
        }
        if (!queryTerms.isEmpty()) {
            String passage = selectPassage(body, queryTerms, maxChars);
            if (!passage.isBlank()) {
                logFallback("empty-fragment", document, queryTerms, passage);
                return passage;
            }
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

    /**
     * Debug-only visibility for the W5 passage fallback: how often the
     * highlighter window is replaced, and why. No behavioral effect.
     */
    private static void logFallback(String reason, Document document,
            Set<String> queryTerms, String passage) {
        if (!log.isDebugEnabled()) {
            return;
        }
        log.debug("snippet-passage-fallback reason={} chunk={} terms={} chars={} preview={}",
                reason, document.get(LuceneFields.ID), queryTerms, passage.length(),
                preview(passage));
    }

    private static String preview(String passage) {
        String flat = passage.replaceAll("\\s+", " ").strip();
        return flat.length() <= 160 ? flat : flat.substring(0, 160) + "...";
    }

    /** Plain text window for vector-only hits, where no query terms exist. */
    String fallback(Document document) {
        String body = document.get(LuceneFields.BODY);
        if (body == null) {
            return "";
        }
        return body.length() <= maxChars ? body : body.substring(0, maxChars).strip() + " ...";
    }

    /**
     * Pure sentence/block selection used when the highlighter has no usable
     * fragment. The body is split at sentence boundaries and line breaks (table
     * rows stay rows); each block is scored by the number of distinct query
     * content tokens it contains. The best contiguous window that fits
     * {@code maxChars} wins; ties go to the earlier window. Cuts never fall
     * inside a word, and the {@code " ... "} markers only appear where text was
     * actually omitted.
     */
    static String selectPassage(String body, Set<String> queryTerms, int maxChars) {
        if (body == null || body.isBlank()) {
            return "";
        }
        int limit = Math.max(1, maxChars);
        if (body.length() <= limit) {
            return body.strip();
        }
        List<Block> blocks = blocks(body, limit);
        if (blocks.isEmpty()) {
            return body.substring(0, limit).strip();
        }
        Set<String> terms = contentTerms(queryTerms);
        int bestStart = 0;
        int bestEnd = 0;
        int bestScore = -1;
        int bestLength = -1;
        for (int start = 0; start < blocks.size(); start++) {
            Set<String> matched = new HashSet<>();
            for (int end = start; end < blocks.size(); end++) {
                Block block = blocks.get(end);
                int length = block.end() - blocks.get(start).start();
                if (length > limit) {
                    break;
                }
                for (String token : block.tokens()) {
                    if (terms.contains(token)) {
                        matched.add(token);
                    }
                }
                int score = matched.size();
                // Prefer more query tokens, then more context; on a full tie
                // the earlier window wins because starts are visited ascending.
                if (score > bestScore || (score == bestScore && length > bestLength)) {
                    bestStart = start;
                    bestEnd = end;
                    bestScore = score;
                    bestLength = length;
                }
            }
        }
        if (bestScore <= 0) {
            // No block carries a query term. Stay with the start of the chunk,
            // exactly like the old plain fallback, instead of jumping to an
            // arbitrary later window.
            bestStart = 0;
            bestEnd = 0;
            for (int end = 0; end < blocks.size(); end++) {
                if (blocks.get(end).end() - blocks.get(0).start() > limit) {
                    break;
                }
                bestEnd = end;
            }
        }
        int start = blocks.get(bestStart).start();
        int end = blocks.get(bestEnd).end();
        String text = body.substring(start, end).strip();
        String prefix = body.substring(0, start).isBlank() ? "" : " ... ";
        String suffix = body.substring(end).isBlank() ? "" : " ... ";
        return prefix + text + suffix;
    }

    private static List<Block> blocks(String body, int maxChars) {
        List<Block> blocks = new ArrayList<>();
        int start = 0;
        for (int index = 0; index < body.length(); index++) {
            char current = body.charAt(index);
            boolean newline = current == '\n';
            boolean sentenceEnd = (current == '.' || current == '!' || current == '?')
                    && (index + 1 >= body.length()
                            || Character.isWhitespace(body.charAt(index + 1)));
            if (newline || sentenceEnd) {
                int end = newline ? index : index + 1;
                addBlock(blocks, body, start, end, maxChars);
                start = index + 1;
            }
        }
        addBlock(blocks, body, start, body.length(), maxChars);
        return blocks;
    }

    private static void addBlock(List<Block> blocks, String body, int from, int to, int maxChars) {
        int start = from;
        int end = to;
        while (start < end && Character.isWhitespace(body.charAt(start))) {
            start++;
        }
        while (end > start && Character.isWhitespace(body.charAt(end - 1))) {
            end--;
        }
        if (start >= end) {
            return;
        }
        while (end - start > maxChars) {
            int cut = wordBoundary(body, start, start + maxChars);
            if (cut <= start) {
                cut = start + maxChars;
            }
            addUnit(blocks, body, start, cut);
            start = cut;
            while (start < end && Character.isWhitespace(body.charAt(start))) {
                start++;
            }
        }
        addUnit(blocks, body, start, end);
    }

    private static void addUnit(List<Block> blocks, String body, int start, int end) {
        if (end > start) {
            blocks.add(new Block(start, end, tokens(body.substring(start, end))));
        }
    }

    /** Last whitespace at or before {@code limit}, so a split never cuts a word. */
    private static int wordBoundary(String body, int start, int limit) {
        int cut = Math.min(limit, body.length());
        while (cut > start && !Character.isWhitespace(body.charAt(cut - 1))) {
            cut--;
        }
        return cut;
    }

    private static Set<String> queryTerms(Query query) {
        Set<Term> terms = new LinkedHashSet<>();
        query.visit(QueryVisitor.termCollector(terms));
        Set<String> bodyTerms = new LinkedHashSet<>();
        for (Term term : terms) {
            if (LuceneFields.BODY.equals(term.field())) {
                bodyTerms.add(term.text());
            }
        }
        return bodyTerms;
    }

    /** Lower-case whole-word terms; identifier punctuation becomes sub-tokens. */
    private static Set<String> contentTerms(Set<String> queryTerms) {
        Set<String> terms = new LinkedHashSet<>();
        if (queryTerms == null) {
            return terms;
        }
        for (String queryTerm : queryTerms) {
            if (queryTerm == null || queryTerm.isBlank()) {
                continue;
            }
            String lower = queryTerm.toLowerCase(Locale.ROOT);
            terms.add(lower);
            for (String part : WORD_SEPARATOR.split(lower)) {
                if (!part.isEmpty()) {
                    terms.add(part);
                }
            }
        }
        return terms;
    }

    private static Set<String> tokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return tokens;
        }
        for (String part : WORD_SEPARATOR.split(text.toLowerCase(Locale.ROOT))) {
            if (!part.isEmpty()) {
                tokens.add(part);
            }
        }
        return tokens;
    }

    private static boolean containsAnyTerm(String text, Set<String> terms) {
        Set<String> textTokens = tokens(text);
        for (String term : terms) {
            if (textTokens.contains(term)) {
                return true;
            }
        }
        return false;
    }

    private record Block(int start, int end, Set<String> tokens) {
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
