package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.domain.SearchHit;
import io.github.dkruempe.kb.index.IdentifierExtractor;
import io.github.dkruempe.kb.index.SearchIndex.TermStats;

/**
 * Explainable answerability gate for a ranked result page.
 *
 * <p>No absolute score threshold works here: BM25, RRF and the Lucene COSINE
 * score live on different scales, and the vector band is only 0.82-0.86 for the
 * whole corpus. The gate therefore ignores scores and measures a property that
 * is comparable across modes: how much of the query's content vocabulary the
 * returned passages actually contain. Off-corpus questions ("Kubernetes ingress
 * TLS") still produce plausible-looking hits, but their terms do not appear in
 * those hits, so coverage stays low.
 *
 * <p>An exact technical identifier in the top hit overrides coverage, because a
 * single {@code SQLCODE -803} match is a much stronger signal than prose
 * overlap.
 */
public final class Answerability {

    /** Default confidence needed to call a page answerable. */
    public static final double DEFAULT_THRESHOLD = 0.55;

    /** Value of {@code answerability_method} when the hand-set v1 gate answers. */
    public static final String METHOD_V1 = "term_coverage_v1";

    /** Value of {@code answerability_method} when the IDF/identifier v2 gate answers. */
    public static final String METHOD_V2 = "term_coverage_v2";

    /**
     * Value of {@code answerability_method} when the mixed gate answers: v1
     * coverage for prose, hard identifier/phrase rules for identifier-shaped
     * questions.
     */
    public static final String METHOD_MIXED = "term_coverage_mixed";

    /**
     * Value of {@code answerability_method} when the strict gate answers: the
     * mixed gate plus exact-match checks for every technical entity the query
     * names (dotted keys, assignments, command phrases, acronyms, numbered
     * records).
     */
    public static final String METHOD_STRICT = "term_coverage_strict";

    /**
     * Threshold for questions phrased in German. The corpus is English, so a
     * correct passage necessarily covers fewer question words; using the
     * English threshold would flag almost every German question. Measured
     * German off-corpus questions stay at or below 0.36, in-domain German
     * questions at 0.43-0.50.
     */
    public static final double DEFAULT_THRESHOLD_GERMAN = 0.40;

    /**
     * Products whose manuals use all-caps technical keywords such as
     * {@code WHEN} in syntax diagrams and code samples. The uppercase exception
     * is scoped to these products: without a product scope, an uppercase
     * function word is ordinary English again.
     */
    private static final Set<String> TECHNICAL_KEYWORD_PRODUCTS = Set.of(
            "cobol", "cics", "jcl", "db2", "db2-luw", "db2-zos", "zos", "hlasm");

    public static final String REASON_NO_MATCH = "no_match";
    public static final String REASON_IDENTIFIER_MATCH = "identifier_match";
    public static final String REASON_CONFIDENT = "confident";
    public static final String REASON_LOW_COVERAGE = "low_coverage";
    /**
     * The question names one product, but the best hit belongs to another one.
     * Lexical overlap cannot catch this: the wording of two IBM manuals is close
     * enough that the terms of a Db2 question occur in a CICS passage.
     */
    public static final String REASON_PRODUCT_MISMATCH = "product_mismatch";
    /**
     * The question names a specific identifier (code, property, command) that
     * does not occur in the retrieved evidence. Coverage alone cannot catch
     * this: the surrounding words are present, the entity is not.
     */
    public static final String REASON_IDENTIFIER_ABSENT = "identifier_absent";
    /**
     * The query names a technical entity (key, assignment, command, acronym or
     * numbered record) that does not occur in the retrieved evidence. Coverage
     * alone cannot catch this: the surrounding words are present, the entity is
     * not.
     */
    public static final String REASON_ENTITY_ABSENT = "entity_absent";
    /**
     * The question consists only of generic syntax words ({@code SELECT * FROM
     * table}) or function words. Such a query does not identify an answerable
     * topic even when common words occur in many passages; term coverage alone
     * would score it highly. The fix is a more specific question, not a better
     * passage.
     */
    public static final String REASON_TOO_GENERIC = "query_too_generic";
    /**
     * The query has hits, but the requested page starts past the last one. No
     * filter or relevance judgement applies; lowering the offset is the fix.
     */
    public static final String REASON_OFFSET_EXHAUSTED = "offset_exhausted";
    /**
     * The evidence states different values for the same entity within the same
     * product/version scope. Coverage alone cannot see the disagreement, so an
     * otherwise answerable verdict must not silently pick one side.
     */
    public static final String REASON_CONFLICTING_EVIDENCE = "conflicting_evidence";

    /**
     * Words that appear in a SQL statement or in SQL syntax diagrams. A question
     * made up only of these words (plus function words removed by
     * {@link #contentTokens}) names no entity, product or error to answer.
     */
    private static final Set<String> SQL_SYNTAX_WORDS = Set.of(
            "select", "from", "where", "table", "tables", "insert", "into", "values",
            "value", "update", "set", "delete", "join", "inner", "left", "right", "outer",
            "full", "cross", "on", "group", "order", "having", "limit", "offset", "union",
            "all", "distinct", "create", "alter", "drop", "truncate", "index", "view",
            "procedure", "function", "trigger", "begin", "commit", "rollback", "grant",
            "revoke", "with", "case", "then", "else", "end", "exists", "like", "between",
            "primary", "foreign", "references", "constraint", "column", "row", "rows");

    /** Weight of the top hit in {@code confidence}; the rest is window coverage. */
    private static final double TOP1_WEIGHT = 0.6;
    private static final double TOP5_WEIGHT = 0.4;

    private static final int TOP_WINDOW = 5;
    private static final int MIN_TOKEN_LENGTH = 3;
    private static final String IDENTIFIER_PUNCTUATION = "._#-";

    /**
     * Products whose manuals use one- and two-character technical tokens
     * ({@code DC X}, {@code L R1}, {@code DS H}). The shorter minimum is scoped
     * to these products: lowering it for prose would turn every "a", "of" or
     * "im" into a technical requirement.
     */
    private static final Set<String> SHORT_KEYWORD_PRODUCTS = Set.of("hlasm");
    private static final int MIN_SHORT_TOKEN_LENGTH = 1;

    /** Query/hit split: keeps dotted, hyphenated and hashed identifiers whole. */
    private static final Pattern SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}._#-]+");
    private static final Pattern TOKEN_PARTS = Pattern.compile("[._#-]+");
    private static final Pattern WORD_SEPARATORS = Pattern.compile("[^\\p{L}\\p{N}]+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    /** Code-like token: {@code -803}, {@code 42703}, {@code DFHAC2206}, {@code CODE-803}. */
    private static final Pattern CODE_PATTERN = Pattern.compile("[-+]?[A-Za-z]*\\d[A-Za-z0-9]*");

    /**
     * Small EN+DE function-word set. Only words that carry no retrieval signal
     * belong here; product names and verbs stay content tokens. Two-letter
     * English words are listed for the query-side filter even though
     * {@link #contentTokens} already drops them by length.
     */
    /** Command verbs that open a real command phrase, not a product name. */
    private static final Set<String> COMMAND_OPENERS = Set.of("exec", "cemt", "ceda", "cedc");

    /**
     * Product and platform names that start a legitimate question without
     * forming a command phrase ("COBOL PERFORM ...", "JCL DD ..."). A run that
     * contains one of these is not treated as command-shaped unless it opens
     * with an actual command verb.
     */
    private static final Set<String> PRODUCT_NAMES = Set.of("cobol", "jcl", "cics", "db2", "sql",
            "spring", "boot", "java", "zos", "vsam", "ims", "tso", "racf", "le", "hlasm");

    private static final Set<String> STOPWORDS = Set.of(
            // English
            "a", "an", "as", "at", "by", "be", "he", "i", "if", "in", "is",
            "it", "of", "on", "or", "so", "to", "up", "us", "we", "no", "my", "me",
            "the", "and", "for", "with", "how", "what", "when", "where", "which",
            "why", "who", "whom", "whose", "do", "does", "doing", "done", "did",
            "are", "was", "were",
            "been", "being", "not", "can", "could", "should", "would", "will",
            "may", "might", "must", "shall", "this", "that", "these", "those",
            "its", "from", "into", "onto", "than", "then", "there", "here",
            "about", "your", "you", "our", "their", "they", "them", "she", "him",
            "her", "his", "has", "have", "had", "but", "any", "all", "one",
            "via", "per", "out", "off", "also", "more", "most", "such", "only",
            "just", "very", "again", "against", "between", "during", "before",
            "after", "above", "below", "both", "each", "other", "some", "same",
            // German
            "der", "die", "das", "den", "dem", "des", "ein", "eine", "einen",
            "einem", "einer", "eines", "und", "oder", "aber", "ist", "sind",
            "war", "waren", "wird", "werden", "wurde", "wurden", "wie", "wann",
            "warum", "wo", "wieso", "weshalb", "welche", "welcher",
            "welches", "welchen", "welchem", "wer", "ich",
            "du", "er", "sie", "es", "man", "kann", "können", "muss", "müssen",
            "soll", "sollen", "nicht", "kein", "keine", "mit", "von", "für",
            "auf", "aus", "bei", "nach", "über", "unter", "durch", "zum", "zur",
            "denn", "auch", "noch", "nur", "schon", "sich", "dass", "ob", "als",
            "wenn", "dann", "dort", "hier", "sein", "seine", "haben", "hat",
            "hatte", "bitte", "diese", "dieser", "dieses", "diesen", "diesem",
            "tun");

    /**
     * True for a word in the shared EN/DE function-word set. Public so the
     * query-side filter in {@link QueryExpander} uses exactly the vocabulary of
     * this gate; two drifting lists would let retrieval and answerability
     * disagree about what counts as a content word.
     */
    public static boolean isStopword(String word) {
        return word != null && !word.isEmpty()
                && STOPWORDS.contains(word.toLowerCase(Locale.ROOT));
    }

    private final double threshold;

    public Answerability() {
        this(DEFAULT_THRESHOLD);
    }

    public Answerability(double threshold) {
        if (Double.isNaN(threshold) || threshold < 0.0 || threshold > 1.0) {
            throw new IllegalArgumentException("threshold must be between 0 and 1: " + threshold);
        }
        this.threshold = threshold;
    }

    public double threshold() {
        return threshold;
    }

    /**
     * One verdict for the whole page. Only the first {@value #TOP_WINDOW} hits
     * contribute to the window coverage.
     */
    public Verdict evaluate(String query, List<SearchHit> hits) {
        return evaluate(query, hits, null, null);
    }

    /**
     * @param topHitText full text of the best hit, or null to fall back to its
     *                   display snippet
     * @param windowText full text of the first five hits, or null to fall back
     *                   to their snippets
     */
    public Verdict evaluate(String query, List<SearchHit> hits, String topHitText,
            String windowText) {
        return evaluate(query, hits, topHitText, windowText, effectiveThreshold(query));
    }

    /** Same as above with a product scope for the uppercase-keyword exception. */
    public Verdict evaluate(String query, List<SearchHit> hits, String topHitText,
            String windowText, String product) {
        return evaluate(query, hits, topHitText, windowText, effectiveThreshold(query), product);
    }

    /** Same as above with an explicit threshold (used for cross-lingual checks). */
    public Verdict evaluate(String query, List<SearchHit> hits, String topHitText,
            String windowText, double thresholdOverride) {
        return evaluate(query, hits, topHitText, windowText, thresholdOverride, null);
    }

    /**
     * Same as above with an explicit threshold and a product scope. For COBOL,
     * CICS, JCL and Db2 the query's all-caps function words ({@code WHEN}) count
     * as technical tokens, but only when the evidence spells them in upper case
     * (code or syntax diagram), never for prose {@code when}.
     */
    public Verdict evaluate(String query, List<SearchHit> hits, String topHitText,
            String windowText, double thresholdOverride, String product) {
        List<SearchHit> ranked = hits == null ? List.of() : hits;
        if (ranked.isEmpty()) {
            return new Verdict(false, 0.0, 0.0, 0.0, false, REASON_NO_MATCH);
        }
        Set<String> queryTokens = contentTokens(query);
        Set<String> technicalTokens = technicalTokens(query, product);
        if (queryTokens.isEmpty() && technicalTokens.isEmpty()) {
            return new Verdict(false, 0.0, 0.0, 0.0, false, REASON_LOW_COVERAGE);
        }
        if (isGenericQuery(query)) {
            // A statement made only of syntax words has no answerable topic.
            // Reporting high term coverage here is exactly the contradiction
            // users see when a refusal says "confidence 100 %".
            return new Verdict(false, 0.0, 0.0, 0.0, false, REASON_TOO_GENERIC);
        }
        int tokenCount = queryTokens.size() + technicalTokens.size();
        double coverageTop1 = topHitText != null
                ? coverage(queryTokens, technicalTokens, topHitText)
                : matchedCount(queryTokens, technicalTokens, ranked.subList(0, 1))
                        / (double) tokenCount;
        double coverageTop5 = windowText != null
                ? coverage(queryTokens, technicalTokens, windowText)
                : matchedCount(queryTokens, technicalTokens,
                        ranked.subList(0, Math.min(TOP_WINDOW, ranked.size())))
                        / (double) tokenCount;
        boolean identifierAnchored = topHitText != null
                ? identifierAnchoredIn(query, topHitText)
                : identifierAnchored(query, ranked.get(0));
        double confidence = clamp(TOP1_WEIGHT * coverageTop1 + TOP5_WEIGHT * coverageTop5);
        boolean answerable = identifierAnchored || confidence >= thresholdOverride;
        String reason;
        if (identifierAnchored) {
            reason = REASON_IDENTIFIER_MATCH;
        } else if (answerable) {
            reason = REASON_CONFIDENT;
        } else {
            reason = REASON_LOW_COVERAGE;
        }
        return new Verdict(answerable, confidence, coverageTop1, coverageTop5,
                identifierAnchored, reason);
    }

    /**
     * v2 gate: same verdict as v1, plus corpus statistics.
     *
     * <p>Two failure modes of the unweighted coverage are addressed:
     * <ul>
     *   <li>a query that names a specific identifier which is absent from the
     *       evidence is unanswerable, however well the surrounding words match
     *       ({@code EXEC CICS COMMIT}, {@code SQLCODE -9999});</li>
     *   <li>coverage is IDF-weighted, so a passage that only repeats frequent
     *       words cannot reach the threshold, and at least one rare query token
     *       must actually occur when the query has rare tokens at all.</li>
     * </ul>
     *
     * <p>Falls back to v1 when the index cannot supply statistics.
     */
    public Verdict evaluateRanked(String query, List<SearchHit> hits, String topHitText,
            String windowText, TermStats stats) {
        return evaluateRanked(query, hits, topHitText, windowText, effectiveThreshold(query), stats);
    }

    /** Same as above with an already computed v1 verdict. */
    public Verdict evaluateRanked(String query, List<SearchHit> hits, String topHitText,
            String windowText, TermStats stats, Verdict v1) {
        return evaluateRanked(query, hits, topHitText, windowText, effectiveThreshold(query), stats,
                v1);
    }

    public Verdict evaluateRanked(String query, List<SearchHit> hits, String topHitText,
            String windowText, double thresholdOverride, TermStats stats) {
        return evaluateRanked(query, hits, topHitText, windowText, thresholdOverride, stats,
                evaluate(query, hits, topHitText, windowText, thresholdOverride));
    }

    /**
     * Same as above with an already computed v1 verdict, so callers that need
     * both gates do not tokenise and score the same evidence twice.
     */
    public Verdict evaluateRanked(String query, List<SearchHit> hits, String topHitText,
            String windowText, double thresholdOverride, TermStats stats, Verdict v1) {
        Objects.requireNonNull(v1, "v1");
        if (REASON_TOO_GENERIC.equals(v1.reason())) {
            return v1;
        }
        if (stats == null || !stats.available() || hits == null || hits.isEmpty()) {
            return v1;
        }
        Set<String> queryTokens = contentTokens(query);
        if (queryTokens.isEmpty()) {
            return v1;
        }
        String top1 = topHitText != null
                ? topHitText.toLowerCase(Locale.ROOT)
                : haystack(hits.get(0));
        String window = windowText != null
                ? windowText.toLowerCase(Locale.ROOT)
                : windowHaystack(hits);

        // 1. An identifier the corpus never spells is the strongest negative
        //    signal there is: the answer would have to invent it.
        Set<String> identifiers = IdentifierExtractor.extractQuery(query);
        if (!identifiers.isEmpty() && identifiers.stream()
                .noneMatch(identifier -> top1.contains(identifier)
                        || window.contains(identifier))) {
            return verdict(false, 0.0, 0.0, 0.0, false, REASON_IDENTIFIER_ABSENT);
        }

        // 2. Identifier-shaped phrases ("EXEC CICS COMMIT", "COMPUTE ROUNDED
        //    MODE") must appear contiguously. Bag-of-words coverage cannot tell
        //    a real command from a plausible-looking variant.
        List<String> run = uppercaseRun(query);
        if (identifiers.isEmpty() && run.size() >= 2) {
            // Command-shaped only when the run opens with a command verb. A run
            // such as "COBOL PERFORM VARYING UNTIL" is a product name plus
            // keywords, not a command; requiring a contiguous phrase there
            // rejected real questions. Otherwise a run only rejects when one of
            // its words is missing from the evidence entirely.
            boolean hasProductName = run.stream().anyMatch(PRODUCT_NAMES::contains);
            boolean commandShaped = COMMAND_OPENERS.contains(run.get(0)) || !hasProductName;
            boolean phrasePresent = containsPhrase(top1, run) || containsPhrase(window, run);
            if (commandShaped && !phrasePresent) {
                return verdict(false, 0.0, 0.0, 0.0, false, REASON_IDENTIFIER_ABSENT);
            }
        }

        int docCount = Math.max(1, stats.docCount());
        int rareThreshold = Math.max(1, (int) Math.ceil(docCount * 0.01));
        double totalWeight = 0.0;
        double top1Weight = 0.0;
        double windowWeight = 0.0;
        int rareTokens = 0;
        int rareMatched = 0;
        Set<String> top1Words = wordSet(top1);
        Set<String> windowWords = wordSet(window);
        for (String token : queryTokens) {
            int df = Math.min(docCount, Math.max(0, stats.df(token)));
            double idf = Math.log(1.0 + (docCount - df + 0.5) / (df + 0.5));
            totalWeight += idf;
            boolean inTop1 = containsToken(token, top1, top1Words);
            boolean inWindow = containsToken(token, window, windowWords);
            if (inTop1) {
                top1Weight += idf;
            }
            if (inWindow) {
                windowWeight += idf;
            }
            if (df <= rareThreshold) {
                rareTokens++;
                if (inWindow) {
                    rareMatched++;
                }
            }
        }
        if (totalWeight <= 0.0) {
            // Every query token is out of vocabulary: no corpus evidence exists,
            // but coverage cannot express that. Keep the v1 verdict.
            return v1;
        }
        double coverageTop1 = totalWeight > 0.0 ? top1Weight / totalWeight : 0.0;
        double coverageTop5 = totalWeight > 0.0 ? windowWeight / totalWeight : 0.0;
        double confidence = clamp(TOP1_WEIGHT * coverageTop1 + TOP5_WEIGHT * coverageTop5);
        boolean rareSupported = rareTokens == 0 || rareMatched > 0;
        boolean answerable = v1.identifierAnchored()
                || (rareSupported && confidence >= thresholdOverride);
        String reason;
        if (v1.identifierAnchored()) {
            reason = REASON_IDENTIFIER_MATCH;
        } else if (answerable) {
            reason = REASON_CONFIDENT;
        } else {
            reason = REASON_LOW_COVERAGE;
        }
        return new Verdict(answerable, confidence, coverageTop1, coverageTop5,
                v1.identifierAnchored(), reason);
    }

    /**
     * Mixed gate: v1 coverage for prose, v2's hard identifier/phrase rules only
     * for identifier-shaped questions.
     *
     * <p>Rationale: the false positives live where a question names an entity
     * the corpus does not have; tightening prose coverage instead only loses
     * real German and COBOL questions, which have no rare English token.
     */
    public Verdict evaluateMixed(String query, List<SearchHit> hits, String topHitText,
            String windowText) {
        return evaluateMixed(query, hits, topHitText, windowText, effectiveThreshold(query));
    }

    /** Same as above with an already computed v1 verdict. */
    public Verdict evaluateMixed(String query, List<SearchHit> hits, String topHitText,
            String windowText, Verdict v1) {
        return evaluateMixed(query, hits, topHitText, windowText, effectiveThreshold(query), v1);
    }

    public Verdict evaluateMixed(String query, List<SearchHit> hits, String topHitText,
            String windowText, double thresholdOverride) {
        return evaluateMixed(query, hits, topHitText, windowText, thresholdOverride,
                evaluate(query, hits, topHitText, windowText, thresholdOverride));
    }

    /**
     * Same as above with an already computed v1 verdict. The mixed gate only
     * adds identifier/phrase hard rules on top of v1; it does not rescore
     * coverage.
     */
    public Verdict evaluateMixed(String query, List<SearchHit> hits, String topHitText,
            String windowText, double thresholdOverride, Verdict v1) {
        Objects.requireNonNull(v1, "v1");
        if (REASON_TOO_GENERIC.equals(v1.reason()) || hits == null || hits.isEmpty()) {
            return v1;
        }
        String top1 = topHitText != null
                ? topHitText.toLowerCase(Locale.ROOT)
                : haystack(hits.get(0));
        String window = windowText != null
                ? windowText.toLowerCase(Locale.ROOT)
                : windowHaystack(hits);
        Set<String> identifiers = IdentifierExtractor.extractQuery(query);
        if (!identifiers.isEmpty() && identifiers.stream()
                .noneMatch(identifier -> top1.contains(identifier)
                        || window.contains(identifier))) {
            return verdict(false, 0.0, 0.0, 0.0, false, REASON_IDENTIFIER_ABSENT);
        }
        List<String> run = uppercaseRun(query);
        if (identifiers.isEmpty() && run.size() >= 2) {
            // Command-shaped only when the run opens with a command verb. A run
            // such as "COBOL PERFORM VARYING UNTIL" is a product name plus
            // keywords, not a command; requiring a contiguous phrase there
            // rejected real questions. Otherwise a run only rejects when one of
            // its words is missing from the evidence entirely.
            boolean hasProductName = run.stream().anyMatch(PRODUCT_NAMES::contains);
            boolean commandShaped = COMMAND_OPENERS.contains(run.get(0)) || !hasProductName;
            boolean phrasePresent = containsPhrase(top1, run) || containsPhrase(window, run);
            if (commandShaped && !phrasePresent) {
                return verdict(false, 0.0, 0.0, 0.0, false, REASON_IDENTIFIER_ABSENT);
            }
        }
        return v1;
    }

    /**
     * Strict gate: the mixed verdict plus exact-match checks for the technical
     * entities the question names.
     *
     * <p>Mixed already rejects an absent identifier or command only when the
     * identifier extractor recognizes its shape. That leaves near misses such
     * as {@code spring.jpa.ddl-auto} (a passage about
     * {@code spring.jpa.hibernate.ddl-auto} covers every word) and
     * {@code DISP=HOLD} (a DD statement about other DISP values covers every
     * word). This gate makes the named entity, not the surrounding prose, the
     * deciding evidence. It runs only after mixed says answerable, so it can
     * remove false positives but never turn a rejection into an answer.
     */
    public Verdict evaluateStrict(String query, List<SearchHit> hits, String topHitText,
            String windowText, Verdict mixed) {
        return evaluateStrict(query, hits, topHitText, windowText, mixed, null, false,
                ZeroHitDiagnosis.looksGerman(query));
    }

    /**
     * @param stats            corpus statistics for the out-of-vocabulary check,
     *                         or null to skip it
     * @param checkVocabulary  true for an English query: a content token that
     *                         occurs nowhere in the corpus cannot be part of a
     *                         stated answer. German questions are exempt because
     *                         the evidence is English and the original words are
     *                         supposed to be absent.
     * @param skipProper       true when the question was German. Neither the
     *                         original German nouns nor the expanded query's
     *                         capitalised words are exact product names, so the
     *                         proper-noun rule must not run on either variant.
     */
    public Verdict evaluateStrict(String query, List<SearchHit> hits, String topHitText,
            String windowText, Verdict mixed, TermStats stats, boolean checkVocabulary,
            boolean skipProper) {
        return evaluateStrict(query, hits, topHitText, windowText, windowText, mixed, stats,
                checkVocabulary, skipProper);
    }

    /**
     * Strict entity check with a separate window for proper nouns. Technical
     * identifiers may occur in the wider ten-hit head (a key can sit past the
     * snippet in a top-5 body or in the sixth hit), while a capitalised proper
     * noun only validates the verdict when it appears in the same top-5 evidence
     * window that produced the coverage score. Otherwise a product name in a
     * lower-ranked, unrelated hit could vouch for a generic top-5 passage.
     */
    public Verdict evaluateStrict(String query, List<SearchHit> hits, String topHitText,
            String windowText, String properWindowText, Verdict mixed, TermStats stats,
            boolean checkVocabulary, boolean skipProper) {
        Objects.requireNonNull(mixed, "mixed");
        if (hits == null || hits.isEmpty() || !mixed.answerable()) {
            return mixed;
        }
        String top1 = topHitText != null
                ? topHitText.toLowerCase(Locale.ROOT)
                : haystack(hits.get(0));
        String window = windowText != null
                ? windowText.toLowerCase(Locale.ROOT)
                : windowHaystack(hits);
        String properWindow = properWindowText != null
                ? properWindowText.toLowerCase(Locale.ROOT)
                : window;

        List<AnswerabilitySpecifics.Entity> entities = AnswerabilitySpecifics.extract(
                query, skipProper);
        List<AnswerabilitySpecifics.Entity> technical = entities.stream()
                .filter(entity -> entity.kind() != AnswerabilitySpecifics.Kind.PROPER)
                .toList();
        List<AnswerabilitySpecifics.Entity> proper = entities.stream()
                .filter(entity -> entity.kind() == AnswerabilitySpecifics.Kind.PROPER)
                .toList();
        if (!AnswerabilitySpecifics.present(technical, top1, window)
                || !AnswerabilitySpecifics.present(proper, top1, properWindow)) {
            return verdict(false, 0.0, 0.0, 0.0, mixed.identifierAnchored(),
                    REASON_ENTITY_ABSENT);
        }
        if (checkVocabulary && stats != null && stats.available()) {
            for (String token : contentTokens(query)) {
                if (stats.df(token) == 0 && isTechnicalToken(query, token)
                        && !tokenPresent(token, top1, window)) {
                    // A technical token the corpus never spells cannot be part
                    // of a stated answer. Plain words are exempt: the body-term
                    // statistic does not split hyphenated forms, so a valid
                    // answer such as "pseudo-conversational" must not be lost to
                    // a vocabulary mismatch.
                    return verdict(false, 0.0, 0.0, 0.0, mixed.identifierAnchored(),
                            REASON_ENTITY_ABSENT);
                }
            }
        }
        return mixed;
    }

    /**
     * True for a query token that is spelled the way a code identifier,
     * constant or acronym is spelled: all caps, camel case, or containing a
     * digit, underscore or dot. Hyphenated prose is deliberately excluded.
     */
    private static boolean isTechnicalToken(String query, String token) {
        for (String raw : WORD_SEPARATORS.split(query == null ? "" : query)) {
            if (raw.isBlank() || !raw.equalsIgnoreCase(token)) {
                continue;
            }
            boolean allCaps = raw.length() >= 2
                    && raw.equals(raw.toUpperCase(Locale.ROOT))
                    && raw.chars().anyMatch(Character::isLetter);
            boolean camel = hasLowerThenUpper(raw);
            boolean coded = raw.chars().anyMatch(c -> Character.isDigit(c) || c == '_' || c == '.');
            if (allCaps || camel || coded) {
                return true;
            }
        }
        return false;
    }

    /** True at the first lowercase letter directly followed by an uppercase one. */
    private static boolean hasLowerThenUpper(String value) {
        for (int i = 1; i < value.length(); i++) {
            if (Character.isLowerCase(value.charAt(i - 1))
                    && Character.isUpperCase(value.charAt(i))) {
                return true;
            }
        }
        return false;
    }

    private static boolean tokenPresent(String token, String top1, String window) {
        return containsToken(token, top1, wordSet(top1))
                || containsToken(token, window, wordSet(window));
    }

    /** Maximal run of at least two consecutive all-caps words, in query order. */
    private static List<String> uppercaseRun(String query) {
        List<String> best = new ArrayList<>();
        List<String> current = new ArrayList<>();
        for (String raw : WORD_SEPARATORS.split(query == null ? "" : query)) {
            if (raw.isBlank()) {
                continue;
            }
            boolean caps = raw.length() >= 2
                    && raw.equals(raw.toUpperCase(Locale.ROOT))
                    && raw.chars().anyMatch(Character::isLetter);
            if (caps) {
                current.add(raw.toLowerCase(Locale.ROOT));
            } else {
                if (current.size() > best.size()) {
                    best = new ArrayList<>(current);
                }
                current.clear();
            }
        }
        if (current.size() > best.size()) {
            best = current;
        }
        return best;
    }

    private static boolean containsPhrase(String lowerText, List<String> words) {
        if (words.isEmpty()) {
            return true;
        }
        return normalize(lowerText).contains(String.join(" ", words));
    }

    private static String normalize(String text) {
        StringBuilder out = new StringBuilder(text.length());
        boolean space = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (Character.isLetterOrDigit(c)) {
                out.append(Character.toLowerCase(c));
                space = false;
            } else if (!space) {
                out.append(' ');
                space = true;
            }
        }
        return out.toString().strip();
    }

    private static String windowHaystack(List<SearchHit> hits) {
        StringBuilder text = new StringBuilder();
        for (SearchHit hit : hits.subList(0, Math.min(TOP_WINDOW, hits.size()))) {
            append(text, haystack(hit));
        }
        return text.toString();
    }

    /**
     * True when at least one identifier the query names occurs in the top hit or
     * the first-five window. Shared with the calibrated feature extractor so
     * both gates agree on what "the identifier is present" means.
     */
    static boolean identifierPresentIn(String query, String top1, String window) {
        Set<String> identifiers = IdentifierExtractor.extractQuery(query);
        if (identifiers.isEmpty()) {
            return false;
        }
        String top = top1 == null ? "" : top1.toLowerCase(Locale.ROOT);
        String win = window == null ? "" : window.toLowerCase(Locale.ROOT);
        return identifiers.stream().anyMatch(identifier -> top.contains(identifier)
                || win.contains(identifier));
    }

    private static Verdict verdict(boolean answerable, double confidence, double top1,
            double top5, boolean identifierAnchored, String reason) {
        return new Verdict(answerable, confidence, top1, top5, identifierAnchored, reason);
    }

    /**
     * Verdict for a page that is empty only because {@code offset} is past the
     * last reachable hit. It is deliberately not a relevance judgement: the
     * query itself has hits, so filter-removal advice would be misleading.
     */
    public static Verdict offsetExhausted() {
        return new Verdict(false, 0.0, 0.0, 0.0, false, REASON_OFFSET_EXHAUSTED);
    }

    /**
     * Override for a page whose best hit belongs to a product the query does
     * not name. Coverage and identifier anchoring are kept for diagnosis; a
     * foreign product is never evidence for the question.
     */
    public static Verdict productMismatch(Verdict active) {
        return new Verdict(false, 0.0, active.coverageTop1(), active.coverageTop5(),
                active.identifierAnchored(), REASON_PRODUCT_MISMATCH);
    }

    /**
     * Override for evidence that contains an unresolved same-scope value
     * conflict. Coverage and identifier anchoring are kept for diagnosis; a
     * contradiction must not be presented as confidently answered.
     */
    public static Verdict conflictingEvidence(Verdict active) {
        return new Verdict(false, 0.0, active.coverageTop1(), active.coverageTop5(),
                active.identifierAnchored(), REASON_CONFLICTING_EVIDENCE);
    }

    /**
     * German questions use a lower bar unless the caller set an explicit
     * threshold, because the evidence is English.
     */
    private double effectiveThreshold(String query) {
        if (threshold != DEFAULT_THRESHOLD) {
            return threshold;
        }
        return ZeroHitDiagnosis.looksGerman(query) ? DEFAULT_THRESHOLD_GERMAN : threshold;
    }

    /**
     * True when every content token belongs to SQL syntax or generic document
     * vocabulary. The check is deliberately narrow: one real entity (product,
     * command, code, key) is enough to make the question specific.
     */
    public static boolean isGenericQuery(String query) {
        Set<String> tokens = contentTokens(query);
        if (tokens.isEmpty()) {
            return false;
        }
        for (String token : tokens) {
            if (!SQL_SYNTAX_WORDS.contains(token)) {
                return false;
            }
        }
        return true;
    }

    /** Fraction of query tokens that occur anywhere in the text. */
    static double coverage(Set<String> queryTokens, String text) {
        return coverage(queryTokens, Set.of(), text);
    }

    /**
     * Fraction of content plus technical query tokens that occur in the text.
     * Technical tokens are matched case-sensitively against the raw evidence;
     * content tokens keep the historical case-insensitive vocabulary.
     */
    static double coverage(Set<String> queryTokens, Set<String> technicalTokens, String text) {
        int tokenCount = queryTokens.size() + technicalTokens.size();
        if (tokenCount == 0) {
            return 0.0;
        }
        Set<String> textTokens = contentTokens(text);
        int matched = 0;
        for (String token : queryTokens) {
            if (textTokens.contains(token)) {
                matched++;
            }
        }
        if (!technicalTokens.isEmpty()) {
            Set<String> rawWords = rawWordSet(text);
            for (String token : technicalTokens) {
                if (rawWords.contains(token)) {
                    matched++;
                }
            }
        }
        return matched / (double) tokenCount;
    }

    /**
     * Content tokens of a query or passage: lower case, split on non-word
     * separators, identifiers kept whole plus their sub-tokens
     * ({@code server.port} yields {@code server.port}, {@code server},
     * {@code port}). Short tokens and function words are dropped.
     *
     * <p>Public so the hybrid lexical-overlap gate uses exactly the same
     * vocabulary as the answerability gate.
     */
    public static Set<String> contentTokens(String text) {
        Set<String> tokens = new LinkedHashSet<>();
        if (text == null || text.isBlank()) {
            return tokens;
        }
        for (String raw : SEPARATORS.split(text.toLowerCase(Locale.ROOT))) {
            String token = stripIdentifierPunctuation(raw);
            if (token.length() < MIN_TOKEN_LENGTH) {
                continue;
            }
            if (!STOPWORDS.contains(token)) {
                tokens.add(token);
            }
            for (String part : TOKEN_PARTS.split(token)) {
                if (part.length() >= MIN_TOKEN_LENGTH && !STOPWORDS.contains(part)) {
                    tokens.add(part);
                }
            }
        }
        return tokens;
    }

    /** Number of query tokens found in at least one of the given hits. */
    private static int matchedCount(Set<String> queryTokens, List<SearchHit> hits) {
        return matchedCount(queryTokens, Set.of(), hits);
    }

    /**
     * Number of content plus technical query tokens found in at least one of
     * the given hits. Technical tokens are matched case-sensitively against the
     * raw title, heading and snippet.
     */
    private static int matchedCount(Set<String> queryTokens, Set<String> technicalTokens,
            List<SearchHit> hits) {
        List<String> texts = new ArrayList<>(hits.size());
        List<String> rawTexts = new ArrayList<>(hits.size());
        List<Set<String>> words = new ArrayList<>(hits.size());
        List<Set<String>> rawWords = new ArrayList<>(hits.size());
        for (SearchHit hit : hits) {
            String text = haystack(hit);
            texts.add(text);
            words.add(wordSet(text));
            String raw = rawHaystack(hit);
            rawTexts.add(raw);
            rawWords.add(rawWordSet(raw));
        }
        int matched = 0;
        for (String token : queryTokens) {
            for (int i = 0; i < texts.size(); i++) {
                if (containsToken(token, texts.get(i), words.get(i))) {
                    matched++;
                    break;
                }
            }
        }
        for (String token : technicalTokens) {
            for (int i = 0; i < rawTexts.size(); i++) {
                if (rawWords.get(i).contains(token)) {
                    matched++;
                    break;
                }
            }
        }
        return matched;
    }

    /**
     * All-caps query tokens outside the normal content vocabulary, or an empty
     * set when the request names no technical-keyword product. The uppercase
     * form is kept so evidence matching can stay case-sensitive.
     */
    static Set<String> technicalTokens(String query, String product) {
        String normalized = ProductScope.normalize(product);
        if (normalized == null || !TECHNICAL_KEYWORD_PRODUCTS.contains(normalized)
                || query == null || query.isBlank()) {
            return Set.of();
        }
        boolean shortAllowed = SHORT_KEYWORD_PRODUCTS.contains(normalized);
        int minLength = shortAllowed ? MIN_SHORT_TOKEN_LENGTH : MIN_TOKEN_LENGTH;
        Set<String> content = contentTokens(query);
        Set<String> technical = new LinkedHashSet<>();
        for (String raw : WORD_SEPARATORS.split(query)) {
            if (raw.length() < minLength) {
                continue;
            }
            boolean allCaps = raw.equals(raw.toUpperCase(Locale.ROOT))
                    && raw.chars().anyMatch(Character::isLetter);
            // Short all-caps function words ("IS", "A", "OF") stay prose even
            // for an HLASM product; opcodes and operand types ("DC", "X") do not.
            // Longer uppercase function words keep their existing behaviour
            // (COBOL "WHEN" etc.).
            if (allCaps && raw.length() < MIN_TOKEN_LENGTH && isStopword(raw)) {
                continue;
            }
            if (allCaps && !content.contains(raw.toLowerCase(Locale.ROOT))) {
                technical.add(raw);
            }
        }
        return technical;
    }

    /**
     * Whole-word match for plain words ({@code state} must not match
     * {@code statement}); substring match for compound tokens such as
     * {@code server.port} or {@code exactly-once}.
     */
    static boolean containsToken(String token, String text, Set<String> words) {
        if (hasIdentifierSeparator(token)) {
            return text.contains(token);
        }
        return words.contains(token);
    }

    private static boolean hasIdentifierSeparator(String token) {
        for (int i = 0; i < token.length(); i++) {
            if (IDENTIFIER_PUNCTUATION.indexOf(token.charAt(i)) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static String stripIdentifierPunctuation(String token) {
        int start = 0;
        int end = token.length();
        while (start < end && IDENTIFIER_PUNCTUATION.indexOf(token.charAt(start)) >= 0) {
            start++;
        }
        while (end > start && IDENTIFIER_PUNCTUATION.indexOf(token.charAt(end - 1)) >= 0) {
            end--;
        }
        return token.substring(start, end);
    }

    static Set<String> wordSet(String text) {
        Set<String> words = new LinkedHashSet<>();
        for (String word : WORD_SEPARATORS.split(text)) {
            if (!word.isEmpty()) {
                words.add(word);
            }
        }
        return words;
    }

    /** Case-sensitive word set, used only for uppercase technical tokens. */
    private static Set<String> rawWordSet(String text) {
        return wordSet(text);
    }

    /** Lower-case title, heading path and snippet of one hit. */
    static String haystack(SearchHit hit) {
        return rawHaystack(hit).toLowerCase(Locale.ROOT);
    }

    /** Title, heading path and snippet of one hit, original case. */
    private static String rawHaystack(SearchHit hit) {
        StringBuilder text = new StringBuilder();
        append(text, hit.title());
        append(text, hit.headingPath());
        append(text, hit.snippet());
        return text.toString();
    }

    private static void append(StringBuilder text, String value) {
        if (value != null && !value.isBlank()) {
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(value);
        }
    }

    private static boolean identifierAnchored(String query, SearchHit top) {
        return identifierAnchoredIn(query, haystack(top));
    }

    /** {@code text} must already be lower case. */
    private static boolean identifierAnchoredIn(String query, String text) {
        Set<String> identifiers = IdentifierExtractor.extractQuery(query);
        if (identifiers.isEmpty()) {
            return false;
        }
        String haystack = normalizeWhitespace(text.toLowerCase(Locale.ROOT));
        for (String identifier : identifiers) {
            String needle = normalizeWhitespace(identifier);
            if (!needle.isEmpty() && haystack.contains(needle)) {
                return true;
            }
            // Code catalogues print the bare code ("-803") while the question
            // says "SQLCODE -803"; the generic prefix is not in the passage.
            String code = distinctiveCode(needle);
            if (code != null && haystack.contains(code)) {
                return true;
            }
        }
        return false;
    }

    /**
     * The code part of an identifier: {@code sqlcode -803 -> -803},
     * {@code sqlstate 42703 -> 42703}, {@code DFHAC2206 -> dfhac2206}. Returns
     * null for pure phrases such as {@code exec cics link}, so those still need
     * a literal match.
     */
    static String distinctiveCode(String identifier) {
        if (identifier == null || identifier.isBlank()) {
            return null;
        }
        for (String token : identifier.split("\\s+")) {
            if (token.length() >= 3 && CODE_PATTERN.matcher(token).matches()) {
                return token;
            }
        }
        return null;
    }

    private static String normalizeWhitespace(String value) {
        return WHITESPACE.matcher(value).replaceAll(" ").strip().toLowerCase(Locale.ROOT);
    }

    private static double clamp(double value) {
        if (Double.isNaN(value)) {
            return 0.0;
        }
        return Math.max(0.0, Math.min(1.0, value));
    }

    /**
     * Result of the gate. {@code reason} is one of {@link #REASON_NO_MATCH},
     * {@link #REASON_IDENTIFIER_MATCH}, {@link #REASON_CONFIDENT},
     * {@link #REASON_LOW_COVERAGE}, {@link #REASON_PRODUCT_MISMATCH},
     * {@link #REASON_ENTITY_ABSENT}, {@link #REASON_IDENTIFIER_ABSENT},
     * {@link #REASON_TOO_GENERIC}, {@link #REASON_OFFSET_EXHAUSTED} or
     * {@link #REASON_CONFLICTING_EVIDENCE}.
     */
    public record Verdict(boolean answerable, double confidence, double coverageTop1,
            double coverageTop5, boolean identifierAnchored, String reason) {
    }
}
