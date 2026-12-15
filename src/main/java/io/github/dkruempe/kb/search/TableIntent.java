package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.index.IdentifierExtractor;

/**
 * Cheap, deterministic table-lookup prefilter.
 *
 * <p>This is the W1 half of the table-intent detector: it only inspects the
 * query shape (words, identifiers, cell-shaped tokens) and never touches the
 * index. W2 adds the rarity check on top with {@code SearchIndex.TermStats}.
 * Keeping the cheap half separate means the diagnostic field
 * {@code tableIntentPrefilter} is available even when the table branch is
 * disabled, so baseline and branch runs stay comparable.</p>
 */
public final class TableIntent {

    /**
     * Lookup words are matched on the English stem, so the set lists stems,
     * not every inflection. Multi-word entries are matched on the raw lowered
     * query before analysis.
     */
    private static final Set<String> LOOKUP_STEMS = Set.of(
            "entry", "entries", "value", "values", "row", "rows", "column", "columns",
            "cell", "cells", "field", "fields",
            "attribute", "attributes", "definition", "definitions", "option", "options",
            "property", "properties", "list", "lists", "listed",
            "define", "defines", "defined", "defining", "mean", "means", "meaning",
            "support", "supports", "supported");

    private static final List<String> TABLE_PHRASES = List.of(
            "table entry", "table value", "table row", "table column");

    private static final List<String> LOOKUP_PHRASES = List.of(
            "table entry", "table value", "table row", "table column",
            "stand for", "stands for");

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}_'./-]+");

    /**
     * Lookup-shaped interrogatives. The table branch is a lookup retriever, not
     * a general semantic reranker; "How do I ..." and "What does ... mean?"
     * questions keep the normal hybrid ranking.
     */
    private static final Pattern LOOKUP_SHAPE = Pattern.compile(
            "^(?:what is|what are|which|where is|where are|list|show|give me)\\b",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NOT_LOOKUP_SHAPE = Pattern.compile(
            "^(?:how (?:do|does|can|is)|why|what does|what is the difference)\\b",
            Pattern.CASE_INSENSITIVE);

    private TableIntent() {
    }

    /**
     * Query-shape signal. {@code candidateTokens} are the raw cell-shaped
     * tokens whose index rarity W2 may check; they are empty when no shape
     * matched.
     */
    public record Signal(boolean lookupWord, boolean identifier, boolean cellCandidate,
            boolean explicitTable, boolean lookupShape, List<String> candidateTokens) {

        public Signal(boolean lookupWord, boolean identifier, boolean cellCandidate,
                List<String> candidateTokens) {
            this(lookupWord, identifier, cellCandidate, false, true, candidateTokens);
        }

        public Signal {
            candidateTokens = candidateTokens == null ? List.of() : List.copyOf(candidateTokens);
        }

        public boolean lookup() {
            return lookupShape && (lookupWord || identifier || cellCandidate);
        }
    }

    public static Signal prefilter(String query) {
        String lowered = query == null ? "" : query.toLowerCase(Locale.ROOT);
        boolean explicitTable = TABLE_PHRASES.stream().anyMatch(lowered::contains);
        boolean lookupWord = explicitTable
                || LOOKUP_PHRASES.stream().anyMatch(lowered::contains);
        if (!lookupWord) {
            for (String word : words(lowered)) {
                if (LOOKUP_STEMS.contains(word)) {
                    lookupWord = true;
                    break;
                }
            }
        }
        String raw = query == null ? "" : query;
        boolean identifier = !IdentifierExtractor.extractQuery(raw).isEmpty();
        List<String> tokens = new ArrayList<>();
        collectAllCaps(raw, tokens);
        collectCodeShapes(raw, tokens);
        collectQuoted(raw, tokens);
        String stripped = query == null ? "" : query.strip();
        boolean lookupShape = LOOKUP_SHAPE.matcher(stripped).find()
                && !NOT_LOOKUP_SHAPE.matcher(stripped).find();
        return new Signal(lookupWord, identifier, !tokens.isEmpty(), explicitTable,
                lookupShape, tokens);
    }

    /**
     * Full verdict: cheap rules plus the index-rarity check for cell-shaped
     * tokens. A missing statistics result falls back to the cheap rules.
     */
    public static boolean lookup(Signal signal,
            io.github.dkruempe.kb.index.SearchIndex.TermStats stats, double maxDocFreqRatio) {
        if (signal == null || !signal.lookupShape()) {
            return false;
        }
        if (signal.lookupWord() || signal.identifier()) {
            return true;
        }
        if (signal.candidateTokens().isEmpty() || stats == null || !stats.available()) {
            return false;
        }
        int threshold = Math.max(10, (int) Math.round(maxDocFreqRatio * stats.docCount()));
        for (String token : signal.candidateTokens()) {
            int df = stats.df(token);
            if (df > 0 && df <= threshold) {
                return true;
            }
        }
        return false;
    }

    /** W1 fallback for callers that do not have index statistics. */
    public static boolean lookup(Signal signal) {
        return signal.lookup();
    }

    /** Prefilter and final (rarity-aware) verdict for one request. */
    public record Decision(boolean prefilter, boolean lookup, boolean rarityEvaluated,
            boolean explicitTable) {

        public Decision(boolean prefilter, boolean lookup) {
            this(prefilter, lookup, false, false);
        }
    }

    public static Decision decide(String query,
            io.github.dkruempe.kb.index.SearchIndex.TermStats stats, double maxDocFreqRatio) {
        Signal signal = prefilter(query);
        return new Decision(signal.lookup(),
                lookup(signal, stats, maxDocFreqRatio),
                stats != null && stats.available() && !signal.candidateTokens().isEmpty(),
                signal.explicitTable());
    }

    /** All-caps word with at least five letters: INTERCOM, READCFG, VARBINARY. */
    private static void collectAllCaps(String query, List<String> tokens) {
        int start = -1;
        for (int i = 0; i <= query.length(); i++) {
            boolean caps = i < query.length()
                    && query.charAt(i) >= 'A' && query.charAt(i) <= 'Z';
            if (caps) {
                if (start < 0) {
                    start = i;
                }
            } else {
                if (start >= 0 && i - start >= 5
                        && (start == 0 || !isWordChar(query.charAt(start - 1)))
                        && (i == query.length() || !isWordChar(query.charAt(i)))) {
                    tokens.add(query.substring(start, i));
                }
                start = -1;
            }
        }
    }

    /** Underscore or letter+digit code shapes: SQLF_KTN_CPUSPEED, SC31. */
    private static void collectCodeShapes(String query, List<String> tokens) {
        int i = 0;
        while (i < query.length()) {
            if (!isWordChar(query.charAt(i))) {
                i++;
                continue;
            }
            int start = i;
            while (i < query.length() && isWordChar(query.charAt(i))) {
                i++;
            }
            String word = query.substring(start, i);
            if (isUnderscoreCode(word)) {
                tokens.add(word);
            }
        }
        i = 0;
        while (i < query.length()) {
            if (!isCodeTailChar(query.charAt(i))) {
                i++;
                continue;
            }
            int start = i;
            while (i < query.length() && isCodeTailChar(query.charAt(i))) {
                i++;
            }
            int end = i;
            while (end > start && query.charAt(end - 1) == '-') {
                end--;
            }
            String candidate = query.substring(start, end);
            if (!candidate.isEmpty() && isUpperCode(candidate)
                    && (start == 0 || !isWordChar(query.charAt(start - 1)))) {
                tokens.add(candidate);
            }
        }
    }

    private static boolean isUnderscoreCode(String word) {
        int first = word.indexOf('_');
        if (first <= 0 || first >= word.length() - 1) {
            return false;
        }
        boolean letter = false;
        for (int i = 0; i < word.length(); i++) {
            char c = word.charAt(i);
            if (c != '_' && !(c >= 'A' && c <= 'Z') && !(c >= 'a' && c <= 'z')
                    && !(c >= '0' && c <= '9')) {
                return false;
            }
            if ((c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')) {
                letter = true;
            }
        }
        return letter;
    }

    private static boolean isUpperCode(String value) {
        int i = 0;
        while (i < value.length() && value.charAt(i) >= 'A' && value.charAt(i) <= 'Z') {
            i++;
        }
        if (i < 2 || i >= value.length() || value.charAt(i) < '0' || value.charAt(i) > '9') {
            return false;
        }
        for (int j = i + 1; j < value.length(); j++) {
            char c = value.charAt(j);
            if (!(c >= 'A' && c <= 'Z') && !(c >= 'a' && c <= 'z')
                    && !(c >= '0' && c <= '9') && c != '-') {
                return false;
            }
        }
        return true;
    }

    private static void collectQuoted(String query, List<String> tokens) {
        for (int i = 0; i < query.length(); i++) {
            char quote = query.charAt(i);
            if (quote != '"' && quote != '\'') {
                continue;
            }
            int end = query.indexOf(quote, i + 1);
            if (end >= i + 3) {
                tokens.add(query.substring(i, end + 1));
                i = end;
            }
        }
    }

    private static boolean isWordChar(char c) {
        return c == '_' || (c >= 'A' && c <= 'Z') || (c >= 'a' && c <= 'z')
                || (c >= '0' && c <= '9');
    }

    private static boolean isCodeTailChar(char c) {
        return isWordChar(c) || c == '-';
    }

    private static List<String> words(String value) {
        List<String> words = new ArrayList<>();
        Matcher matcher = WORD.matcher(value);
        while (matcher.find()) {
            words.add(matcher.group());
        }
        return words;
    }
}
