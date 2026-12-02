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

    /** All-caps word with at least five letters: INTERCOM, READCFG, VARBINARY. */
    private static final Pattern ALL_CAPS = Pattern.compile("\\b[A-Z]{5,}\\b");

    /** Underscore or letter+digit code shapes: SQLF_KTN_CPUSPEED, SC31. */
    private static final Pattern CODE_SHAPE = Pattern.compile(
            "\\b[A-Za-z0-9]*[A-Za-z][A-Za-z0-9]*_[A-Za-z0-9_]+\\b"
                    + "|\\b[A-Z]{2,}[0-9][A-Za-z0-9-]*\\b");

    private static final Pattern QUOTED = Pattern.compile("\"[^\"]{2,}\"|'[^']{2,}'");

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
        boolean identifier = !IdentifierExtractor.extractQuery(query == null ? "" : query).isEmpty();
        List<String> tokens = new ArrayList<>();
        Matcher caps = ALL_CAPS.matcher(query == null ? "" : query);
        while (caps.find()) {
            tokens.add(caps.group());
        }
        Matcher codes = CODE_SHAPE.matcher(query == null ? "" : query);
        while (codes.find()) {
            tokens.add(codes.group());
        }
        Matcher quoted = QUOTED.matcher(query == null ? "" : query);
        while (quoted.find()) {
            tokens.add(quoted.group());
        }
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

    private static List<String> words(String value) {
        List<String> words = new ArrayList<>();
        Matcher matcher = WORD.matcher(value);
        while (matcher.find()) {
            words.add(matcher.group());
        }
        return words;
    }
}
