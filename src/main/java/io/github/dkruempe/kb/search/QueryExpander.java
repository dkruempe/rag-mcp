package io.github.dkruempe.kb.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.TermAlias;
import io.github.dkruempe.kb.store.TermAliasRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

/**
 * Appends English equivalents for German query terms using the {@code term_alias}
 * glossary. Product-scoped acronym/concept aliases (for example CICS
 * {@code concurrent tasks -> MXT}) use the same table. Expansion happens before
 * both BM25 and embedding, so the two branches see the same query. Whole-word
 * matching avoids "Tabelle" matching inside "Tabellenspalte"; product-specific
 * aliases are honoured.
 *
 * <p>Natural-language questions often describe a task without naming the manual
 * term the IBM documentation uses as its section title. A small, explicit set of
 * product-scoped concept rules bridges that gap (for example "delete every row"
 * to {@code truncate table}). Rules require all trigger concepts, never fire
 * without a known product, and only append a term that is not already present.
 *
 * <p>After expansion, German and English function words are removed from the
 * query ({@link #filterFunctionWords(String)}). The corpus is English, so German
 * question words ("ist", "was", "den") only add BM25 noise and useless highlight
 * spans. Identifiers ({@code SQLCODE}, {@code DFHAC2206}, {@code -803},
 * {@code server.port}), Lucene syntax and anything inside double quotes are
 * never touched, and a query that consists only of function words is returned
 * unchanged.
 */
@Service
public class QueryExpander {

    private static final Logger log = LoggerFactory.getLogger(QueryExpander.class);

    /**
     * Concept -> canonical manual term. Each rule is product-scoped because the
     * same everyday word means different things in different manuals: Db2
     * "concatenate rows" is LISTAGG, while a COBOL "share working-storage"
     * question is about the EXTERNAL clause. Triggers are deliberately
     * conjunctions (all must match) so a generic "delete", "share", or
     * "concatenate" alone never expands.
     */
    private static final List<CanonicalRule> CANONICAL_RULES = List.of(
            new CanonicalRule("db2", "truncate table",
                    List.of(Pattern.compile("\\b(?:delete|remove|clear)\\b"),
                            Pattern.compile("\\b(?:all|every|each)\\b"),
                            Pattern.compile("\\b(?:rows?|records?)\\b"),
                            Pattern.compile("\\btables?\\b")),
                    Pattern.compile("\\bwhere\\b|\\b(?:delete|remove)\\s+(?:statement|command)\\b")),
            new CanonicalRule("db2", "savepoint",
                    List.of(Pattern.compile("\\b(?:transaction|unit\\s+of\\s+work)\\b"),
                            Pattern.compile("\\b(?:mark|set|define|establish|create)\\b"),
                            Pattern.compile("\\bpoint\\b")),
                    null),
            new CanonicalRule("db2", "listagg",
                    List.of(Pattern.compile("\\b(?:concatenat\\w*|verkett\\w*)\\b"),
                            Pattern.compile("\\b(?:multiple|several|many|mehrere\\w*)\\b"),
                            Pattern.compile("\\b(?:rows?|zeilen?)\\b")),
                    null),
            new CanonicalRule("db2", "MERGE",
                    List.of(Pattern.compile("\\bmerge\\b"),
                            Pattern.compile("\\b(?:rows|data|records|into|table)\\b")),
                    Pattern.compile("\\b(?:upsert|insert.*on.*conflict|on.*duplicate.*key)\\b")),
            new CanonicalRule("db2", "LOCK TABLE",
                    List.of(Pattern.compile("\\block\\b"),
                            Pattern.compile("\\btable\\b")),
                    Pattern.compile("\\b(?:row|page)\\s+lock\\b")),
            new CanonicalRule("db2", "SAVEPOINT",
                    List.of(Pattern.compile("\\bsavepoint\\b|mark\\s+point"),
                            Pattern.compile("\\b(?:transaction|rollback|commit|point)\\b")),
                    null),
            new CanonicalRule("db2", "CREATE INDEX",
                    List.of(Pattern.compile("\\bcreate\\s+index\\b|index\\b.*\\bcreate\\b"),
                            Pattern.compile("\\b(?:on|columns?|table)\\b")),
                    null),
            new CanonicalRule("db2", "TRUNCATE TABLE",
                    List.of(Pattern.compile("\\btruncate\\b|delete\\s+every\\s+row|delete\\s+all\\s+rows"),
                            Pattern.compile("\\btable\\b")),
                    Pattern.compile("\\b(?:drop\\s+table|delete\\s+table)\\b")),
            new CanonicalRule("cobol", "external clause",
                    List.of(Pattern.compile("\\b(?:share|shared|sharing)\\b"),
                            Pattern.compile("\\bworking[-\\s]?storage\\b")),
                    null),
            new CanonicalRule("cobol", "nested cobol programs",
                    List.of(Pattern.compile("\\bprogram\\w*\\b"),
                            Pattern.compile("\\b(?:call|calls|called|calling|rufe|aufruf\\w*)\\b"),
                            Pattern.compile("\\b(?:load\\s+module|nested|verschachtelt\\w*)\\b")),
                    null),
            new CanonicalRule("cobol", "comment lines",
                    List.of(Pattern.compile("\\bcomments?\\b"),
                            Pattern.compile("\\b(?:source|quelltext|cobol)\\b")),
                    null),
            new CanonicalRule("cobol", "SEARCH ALL",
                    List.of(Pattern.compile("\\bbinary\\s+search\\b|\\bsearch\\s+all\\b"),
                            Pattern.compile("\\b(?:table|array|element)\\b")),
                    null),
            new CanonicalRule("cobol", "UPPER-CASE LOWER-CASE",
                    List.of(Pattern.compile("\\b(?:upper|lower)\\s*case\\b|change\\s+case|convert\\s+case"),
                            Pattern.compile("\\b(?:text|string|data)\\b")),
                    null),
            new CanonicalRule("cobol", "DECLARATIVES",
                    List.of(Pattern.compile("\\bdeclaratives\\b|error\\s+handling\\s+routine"),
                            Pattern.compile("\\b(?:file|operation|fails?)\\b")),
                    null),
            new CanonicalRule("cobol", "PERFORM",
                    List.of(Pattern.compile("\\binline\\s+perform\\b|perform\\s+inside\\s+loop|separate\\s+paragraph"),
                            Pattern.compile("\\b(?:routine|code|loop)\\b")),
                    null),
            new CanonicalRule("cobol", "WRITE",
                    List.of(Pattern.compile("\\b(?:vsam|indexed)\\b|\\brecords?\\b"),
                            Pattern.compile("\\b(?:add\\w*|writ\\w*|insert\\w*|append\\w*)\\b")),
                    null),
            new CanonicalRule("cobol", "REDEFINES",
                    List.of(Pattern.compile("\\bredefines\\b|overlay\\s+storage|same\\s+storage"),
                            Pattern.compile("\\b(?:data\\s+definition|datenelement|different)\\b")),
                    null),
            new CanonicalRule("zos", "hard links",
                    List.of(Pattern.compile("\\bhard\\s+links?\\b")),
                    null),
            new CanonicalRule("zos", "mounting zfs file systems",
                    List.of(Pattern.compile("\\bzfs\\b"),
                            Pattern.compile("\\bmount\\w*\\b"),
                            Pattern.compile("\\bfile\\s*systems?\\b")),
                    null),
            // PostgreSQL: everyday wording for reference pages whose title is the
            // command name. Product-scoped, so other corpora are unaffected.
            new CanonicalRule("postgresql", "EXPLAIN",
                    List.of(Pattern.compile("\\b(?:execution|query)\\s+plan\\b"
                            + "|\\bausf\\u00fchrungsplan\\b")),
                    null),
            new CanonicalRule("postgresql", "pg_stat_activity",
                    List.of(Pattern.compile("\\b(?:queries|sessions|statements|activity)\\b"),
                            Pattern.compile("\\b(?:running|active|currently)\\b")),
                    null),
            new CanonicalRule("postgresql", "pg_dump",
                    List.of(Pattern.compile("\\b(?:back\\s*up|backup|dump)\\w*\\b"),
                            Pattern.compile("\\b(?:databases?|db)\\b")),
                    Pattern.compile("\\b(?:wal|pitr|point[\\s-]+in[\\s-]+time|"
                            + "base\\s+backup)\\b")),
            new CanonicalRule("postgresql", "VACUUM",
                    List.of(Pattern.compile("\\b(?:dead|bloat\\w*|freed?)\\b"),
                            Pattern.compile("\\brows?\\b")),
                    null),
            new CanonicalRule("postgresql", "SQLSTATE",
                    List.of(Pattern.compile("\\b(?:error\\s*code|sqlstate)\\b")),
                    null),
            new CanonicalRule("postgresql", "deadlock_detected",
                    List.of(Pattern.compile("\\bdeadlocks?\\b")),
                    Pattern.compile("\\bdeadlock_detected\\b")),
            new CanonicalRule("postgresql", "autovacuum_vacuum_threshold",
                    List.of(Pattern.compile("\\bautovacuum\\b"),
                            Pattern.compile("\\bthresholds?\\b")),
                    null),
            new CanonicalRule("postgresql", "pg_total_relation_size",
                    List.of(Pattern.compile("\\b(?:disk|storage)\\s+size\\b|"
                            + "\\bsize\\b"),
                            Pattern.compile("\\btables?\\b"),
                            Pattern.compile("\\bindex(?:es)?\\b")),
                    null),
            new CanonicalRule("postgresql", "log_statement",
                    List.of(Pattern.compile("\\blog(?:ging|ged)?\\b"),
                            Pattern.compile("\\bstatements?\\b")),
                    null),
            new CanonicalRule("postgresql", "SET",
                    List.of(Pattern.compile("\\bconfiguration\\s+parameters?\\b"),
                            Pattern.compile("\\bsession\\b")),
                    null),
            new CanonicalRule("postgresql", "ALTER TABLE",
                    List.of(Pattern.compile("\\badd(?:ing|s)?\\b"),
                            Pattern.compile("\\bcolumns?\\b"),
                            Pattern.compile("\\bdefault\\b")),
                    null),
            new CanonicalRule("postgresql", "CONCURRENTLY",
                    List.of(Pattern.compile("\\bindex(?:es)?\\b"),
                            Pattern.compile("\\b(?:block\\w*|lock\\w*|downtime)\\b")),
                    null),
            // Docker: the same mapping for the engine/compose/build sections.
            new CanonicalRule("docker", "port publishing",
                    List.of(Pattern.compile("\\b(?:publish|expose|map)\\w*\\b"),
                            Pattern.compile("\\bports?\\b")),
                    null),
            new CanonicalRule("docker", "multi-stage",
                    List.of(Pattern.compile("\\bmulti[\\s-]*stage\\b")),
                    null),
            new CanonicalRule("docker", "rootless",
                    List.of(Pattern.compile("\\bnon[\\s-]*root\\b|\\brootless\\b")),
                    null));

    /**
     * Lucene query syntax. A token that contains any of these characters is
     * never treated as a function word: dropping half a boolean group or a
     * wildcard would turn a valid query into a parse error.
     */
    private static final String QUERY_SYNTAX = "()[]{}^~\\/*:+";

    /** Identifier punctuation; only protects a token when it is internal. */
    private static final String IDENTIFIER_SEPARATORS = "._#-";

    /**
     * Upper-case boolean/range operators of the Lucene query parser. Lower-case
     * "and"/"or" are ordinary words and are filtered; the upper-case forms are
     * syntax and stay.
     */
    private static final Set<String> LUCENE_OPERATORS = Set.of("AND", "OR", "NOT", "TO");

    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    private final TermAliasRepository repository;
    private final KbProperties properties;
    private volatile RankingProfileResolver rankingProfiles;
    private volatile List<AliasPattern> cache;
    /** Monotonic load timestamp; volatile so a refresh is visible to readers. */
    private volatile long loadedAtNanos;

    public QueryExpander(TermAliasRepository repository, KbProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    public void setRankingProfiles(RankingProfileResolver resolver) {
        this.rankingProfiles = resolver;
    }

    public String expand(String query, String product) {
        return expand(query, product, null);
    }

    public String expand(String query, String product,
            io.github.dkruempe.kb.search.EffectiveProductProfile override) {
        if (query == null || query.isBlank() || !properties.getSearch().isGlossaryEnabled()) {
            return query;
        }
        List<AliasPattern> aliases = aliases();
        String normalized = Normalizer.normalize(query, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        boolean allowMorphology = ZeroHitDiagnosis.looksGerman(normalized);
        List<String> tokens = allowMorphology ? queryTokens(normalized) : List.of();
        StringBuilder additions = new StringBuilder();
        Set<String> added = new HashSet<>();
        int maxTerms = Math.max(0, properties.getSearch().getGlossaryMaxTerms());

        for (AliasPattern entry : aliases) {
            if (added.size() >= maxTerms) {
                break;
            }
            TermAlias alias = entry.alias();
            if (alias.product() != null && !alias.product().isBlank()
                    && !ProductScope.appliesToScope(alias.product(), product)) {
                // Product-scoped aliases only apply when that product is known:
                // otherwise "kopiere" would expand to both CICS "copy" and
                // COBOL "move" and turn a mixed AND query into a contradiction.
                // A Db2 alias stored as "db2" covers both platforms, so the
                // glossary keeps working after the LUW/z/OS split.
                continue;
            }
            if (!matchesGerman(entry, normalized, tokens, allowMorphology)) {
                continue;
            }
            if (entry.englishPattern().matcher(normalized).find()) {
                continue;
            }
            String englishKey = alias.termEn().toLowerCase(Locale.ROOT);
            if (subsumedByAdded(englishKey, added) || !added.add(englishKey)) {
                continue;
            }
            additions.append(' ').append(alias.termEn());
        }

        // Rules see the original question plus glossary additions, so a German
        // concept can trigger through either its German wording or the English
        // alias the glossary just appended.
        String conceptText = normalized + additions.toString().toLowerCase(Locale.ROOT);
        boolean allowUnscopedRules = (product == null || product.isBlank())
                && properties.getSearch().isUnscopedCanonicalRulesEnabled();
        for (CanonicalRule rule : CANONICAL_RULES) {
            if (added.size() >= maxTerms) {
                break;
            }
            if (!rule.appliesTo(product, conceptText, allowUnscopedRules)) {
                continue;
            }
            String canonical = rule.canonicalTerm();
            if (!added.add(canonical.toLowerCase(Locale.ROOT))) {
                continue;
            }
            additions.append(' ').append(canonical);
        }

        // Configured rules are the data-driven counterpart of CANONICAL_RULES:
        // same trigger/forbidden semantics, but per product in YAML.
        List<KbProperties.ProductCanonicalRule> configuredRules;
        if (override != null) {
            configuredRules = ProductProfiles.canonicalRules(override.profile());
        } else if (rankingProfiles == null) {
            configuredRules = ProductProfiles.canonicalRules(properties, product);
        } else {
            configuredRules = ProductProfiles.canonicalRules(
                    rankingProfiles.resolve(product).profile());
        }
        for (KbProperties.ProductCanonicalRule rule : configuredRules) {
            if (added.size() >= maxTerms) {
                break;
            }
            String append = rule.getAppend();
            if (append == null || append.isBlank()) {
                continue;
            }
            if (!ProductProfiles.matches(rule.getWhen(), rule.getWhenAny(), rule.getUnless(),
                    conceptText)) {
                continue;
            }
            if (pattern(append).matcher(conceptText).find()) {
                continue;
            }
            if (!added.add(append.toLowerCase(Locale.ROOT))) {
                continue;
            }
            additions.append(' ').append(append);
        }

        if (additions.isEmpty()) {
            String filtered = filterFunctionWords(query);
            if (!filtered.equals(query)) {
                log.debug("Filtered query '{}' to '{}'", query, filtered);
            }
            return filtered;
        }
        String filtered = filterFunctionWords(query + additions);
        if (!filtered.equals(query)) {
            log.debug("Expanded query '{}' to '{}'", query, filtered);
        }
        return filtered;
    }

    /**
     * Matches an alias either literally (all languages) or, for German queries,
     * with deterministic inflection and compound handling. German compounds
     * and inflected forms are common in real questions ("Datenbankverbindung",
     * "eingebetteten Servers", "kopierte"), while the glossary stores citation
     * forms ("Datenbank", "eingebetteter Server", "kopiere"). The morphology
     * step uses the existing glossary data and never invents new synonyms.
     */
    /** Avoids appending "buffer" after the longer phrase "buffer pool" was added. */
    private static boolean subsumedByAdded(String english, Set<String> added) {
        for (String existing : added) {
            if (existing.equals(english)) {
                return true;
            }
            if (existing.contains(english)) {
                return true;
            }
        }
        return false;
    }

    private static boolean matchesGerman(AliasPattern entry, String normalized,
            List<String> queryTokens, boolean allowMorphology) {
        if (entry.germanPattern().matcher(normalized).find()) {
            return true;
        }
        if (!allowMorphology || entry.germanStems().isEmpty()) {
            return false;
        }
        List<String> aliasStems = entry.germanStems();
        if (aliasStems.size() == 1) {
            String aliasStem = aliasStems.get(0);
            if (aliasStem.length() < 3) {
                return false;
            }
            for (String token : queryTokens) {
                String tokenStem = germanStem(token);
                if (tokenStem.equals(aliasStem)) {
                    return true;
                }
                if (aliasStem.length() >= 4 && token.length() >= aliasStem.length() + 4
                        && (token.startsWith(aliasStem) || token.endsWith(aliasStem))) {
                    return true;
                }
            }
            return false;
        }
        for (int start = 0; start + aliasStems.size() <= queryTokens.size(); start++) {
            boolean allMatch = true;
            for (int offset = 0; offset < aliasStems.size(); offset++) {
                String token = queryTokens.get(start + offset);
                String aliasStem = aliasStems.get(offset);
                if (!token.startsWith(aliasStem) && !token.endsWith(aliasStem)
                        && !germanStem(token).equals(aliasStem)) {
                    allMatch = false;
                    break;
                }
            }
            if (allMatch) {
                return true;
            }
        }
        return false;
    }

    private static List<String> germanStems(String term) {
        List<String> stems = new ArrayList<>();
        for (String word : term.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
            if (!word.isBlank()) {
                stems.add(germanStem(word));
            }
        }
        return List.copyOf(stems);
    }

    private static List<String> queryTokens(String normalized) {
        List<String> tokens = new ArrayList<>();
        for (String word : normalized.split("[^\\p{L}\\p{N}]+")) {
            if (!word.isBlank() && !Answerability.isStopword(word)) {
                tokens.add(word);
            }
        }
        return tokens;
    }

    /**
     * Light German suffix normalization shared by both alias and query side.
     * It is deliberately symmetric, not a linguistic stemmer: equal stems are
     * all that matters for matching an existing alias row.
     */
    static String germanStem(String word) {
        if (word == null || word.isBlank()) {
            return "";
        }
        String stem = word.toLowerCase(Locale.ROOT);
        boolean changed = true;
        while (changed && stem.length() >= 4) {
            changed = false;
            for (String suffix : List.of("ern", "ten", "en", "er", "es", "em",
                    "te", "e", "n", "s")) {
                if (stem.endsWith(suffix) && stem.length() - suffix.length() >= 3) {
                    stem = stem.substring(0, stem.length() - suffix.length());
                    changed = true;
                    break;
                }
            }
        }
        return stem;
    }

    /**
     * Product-agnostic expansion for the product-evidence layer.
     *
     * <p>The normal query expansion deliberately skips product-scoped aliases
     * when the request names no product. That is right for retrieval (an alias
     * such as {@code kopiere -> copy/move} would otherwise add both CICS and
     * COBOL vocabulary to an unscoped query), but it hides the strongest
     * evidence signal from product inference: the German term itself has no
     * English postings. This method appends the English translation of every
     * matching alias, including product-scoped ones, so ProductEvidence can test
     * whether those translations are concentrated in one product. The returned
     * text is used only for the statistical decision, never as the retrieval
     * query; a non-CLEAR decision leaves the search unscoped.</p>
     */
    public String expandForEvidence(String query) {
        if (query == null || query.isBlank() || !properties.getSearch().isGlossaryEnabled()) {
            return query;
        }
        String normalized = Normalizer.normalize(query, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
        boolean allowMorphology = ZeroHitDiagnosis.looksGerman(normalized);
        List<String> tokens = allowMorphology ? queryTokens(normalized) : List.of();
        StringBuilder additions = new StringBuilder();
        Set<String> added = new HashSet<>();
        int maxTerms = Math.max(0, properties.getSearch().getGlossaryMaxTerms());
        for (AliasPattern entry : aliases()) {
            if (added.size() >= maxTerms) {
                break;
            }
            TermAlias alias = entry.alias();
            if (!matchesGerman(entry, normalized, tokens, allowMorphology)) {
                continue;
            }
            if (entry.englishPattern().matcher(normalized).find()) {
                continue;
            }
            String english = alias.termEn().toLowerCase(Locale.ROOT);
            if (subsumedByAdded(english, added) || !added.add(english)) {
                continue;
            }
            additions.append(' ').append(alias.termEn());
        }
        if (additions.isEmpty()) {
            return query;
        }
        return filterFunctionWords(query + additions);
    }

    /**
     * Removes German and English function words from an already expanded query.
     *
     * <p>The filter runs before BM25 and embedding, so both branches see the
     * same tokens. It is deliberately conservative:
     * <ul>
     *   <li>tokens with a digit ({@code -803}, {@code DFHAC2206}, {@code v12}) and
     *       tokens with an internal identifier separator ({@code server.port},
     *       {@code LOGIN#1}, {@code exactly-once}) are kept;</li>
     *   <li>tokens carrying Lucene syntax ({@code AND}, {@code (}, {@code *},
     *       {@code :}) are kept, so filtering cannot unbalance a query;</li>
     *   <li>everything inside double quotes is preserved verbatim, including
     *       the whitespace of a multi-word phrase;</li>
     *   <li>when every token would be dropped, the original query wins.</li>
     * </ul>
     *
     * <p>Package-private for unit tests.
     *
     * @return the query without function words, or the input when nothing can
     *         be removed
     */
    String filterFunctionWords(String query) {
        if (query == null || query.isBlank()) {
            return query;
        }
        // English questions keep their function words: Spring queries use AND
        // semantics, where "how/does/in" act as a precision constraint. Only
        // German questions are filtered; their function words match no English
        // passage and would otherwise force the OR fallback.
        if (!ZeroHitDiagnosis.looksGerman(query)) {
            return query;
        }
        StringBuilder out = new StringBuilder(query.length());
        StringBuilder spacing = new StringBuilder();
        boolean inQuote = false;
        boolean dropped = false;
        int kept = 0;
        int i = 0;
        while (i < query.length()) {
            char c = query.charAt(i);
            if (c == '"') {
                inQuote = !inQuote;
                if (!out.isEmpty()) {
                    out.append(spacing);
                }
                out.append(c);
                spacing.setLength(0);
                kept++;
                i++;
                continue;
            }
            if (Character.isWhitespace(c)) {
                spacing.append(c);
                i++;
                continue;
            }
            int start = i;
            boolean quotedAtStart = inQuote;
            while (i < query.length() && !Character.isWhitespace(query.charAt(i))) {
                if (query.charAt(i) == '"') {
                    inQuote = !inQuote;
                }
                i++;
            }
            String token = query.substring(start, i);
            if (quotedAtStart || token.indexOf('"') >= 0 || !isFunctionWord(token)) {
                if (!out.isEmpty()) {
                    out.append(spacing);
                }
                out.append(token);
                spacing.setLength(0);
                kept++;
            } else {
                // Drop the separating whitespace with the token; the run after
                // it becomes the separator to the next kept token.
                spacing.setLength(0);
                dropped = true;
            }
        }
        if (kept == 0) {
            return query;
        }
        return dropped ? out.toString() : query;
    }

    /**
     * True for a plain function word. Code-like and syntax-bearing tokens are
     * never function words, whatever their letters say.
     */
    private static boolean isFunctionWord(String token) {
        if (isProtectedToken(token)) {
            return false;
        }
        int start = 0;
        int end = token.length();
        while (start < end && isEdgePunctuation(token.charAt(start))) {
            start++;
        }
        while (end > start && isEdgePunctuation(token.charAt(end - 1))) {
            end--;
        }
        return Answerability.isStopword(token.substring(start, end));
    }

    private static boolean isProtectedToken(String token) {
        if (LUCENE_OPERATORS.contains(token)) {
            return true;
        }
        for (int i = 0; i < token.length(); i++) {
            char c = token.charAt(i);
            if (Character.isDigit(c) || QUERY_SYNTAX.indexOf(c) >= 0) {
                return true;
            }
            if (i > 0 && i < token.length() - 1 && IDENTIFIER_SEPARATORS.indexOf(c) >= 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean isEdgePunctuation(char c) {
        return !Character.isLetterOrDigit(c) && IDENTIFIER_SEPARATORS.indexOf(c) < 0;
    }

    /**
     * Drops the alias cache so the next query reloads {@code term_alias}.
     * Package-private for tests and future admin tooling.
     */
    void invalidate() {
        synchronized (this) {
            cache = null;
            loadedAtNanos = 0L;
        }
    }

    private List<AliasPattern> aliases() {
        long refreshSeconds = refreshSeconds();
        List<AliasPattern> cached = cache;
        if (cached != null && !isStale(refreshSeconds)) {
            return cached;
        }
        synchronized (this) {
            cached = cache;
            if (cached != null && !isStale(refreshSeconds)) {
                return cached;
            }
            List<AliasPattern> loaded = new ArrayList<>();
            try {
                for (TermAlias alias : repository.findAll()) {
                    if (alias.termDe() == null || alias.termDe().isBlank()
                            || alias.termEn() == null || alias.termEn().isBlank()) {
                        continue;
                    }
                    loaded.add(new AliasPattern(alias, pattern(alias.termDe()),
                            pattern(alias.termEn()), germanStems(alias.termDe())));
                }
            } catch (RuntimeException e) {
                if (cached != null) {
                    log.warn("Query glossary reload failed ({}); keeping {} cached terms",
                            e.getMessage(), cached.size());
                    // Defer the next retry by one TTL so a DB outage does not
                    // trigger a reload attempt on every single search.
                    loadedAtNanos = System.nanoTime();
                    return cached;
                }
                log.warn("Query glossary initial load failed ({}); continuing without aliases",
                        e.getMessage());
                return List.of();
            }
            // Longest German term first, so "buffer pool" wins over "pool"
            // when glossary-max-terms cuts the list short.
            loaded.sort(Comparator.comparingInt(
                    (AliasPattern entry) -> entry.alias().termDe().length()).reversed());
            cache = List.copyOf(loaded);
            loadedAtNanos = System.nanoTime();
            log.info("Query glossary loaded with {} terms", cache.size());
            return cache;
        }
    }

    /** {@code 0} disables refresh and keeps the first load for the process lifetime. */
    private long refreshSeconds() {
        return Math.max(0L, properties.getSearch().getGlossaryRefreshSeconds());
    }

    /**
     * True when the cache is empty or older than the TTL. {@code cache} and
     * {@code loadedAtNanos} are both volatile and the list is published fully
     * built, so a stale read only causes a redundant reload.
     */
    private boolean isStale(long refreshSeconds) {
        if (cache == null) {
            return true;
        }
        if (refreshSeconds == 0L) {
            return false;
        }
        return System.nanoTime() - loadedAtNanos >= refreshSeconds * NANOS_PER_SECOND;
    }

    private static Pattern pattern(String term) {
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(term.strip())
                + "(?![\\p{L}\\p{N}])");
    }

    private record AliasPattern(TermAlias alias, Pattern germanPattern, Pattern englishPattern,
            List<String> germanStems) {
    }

    private record CanonicalRule(String product, String canonicalTerm, List<Pattern> required,
            Pattern forbidden) {

        boolean appliesTo(String queryProduct, String text) {
            return appliesTo(queryProduct, text, false);
        }

        boolean appliesTo(String queryProduct, String text, boolean allowUnscoped) {
            if (queryProduct == null || queryProduct.isBlank()) {
                if (!allowUnscoped) {
                    return false;
                }
            } else if (!ProductScope.appliesToScope(product, queryProduct)) {
                return false;
            }
            if (pattern(canonicalTerm).matcher(text).find()) {
                return false;
            }
            if (forbidden != null && forbidden.matcher(text).find()) {
                return false;
            }
            for (Pattern trigger : required) {
                if (!trigger.matcher(text).find()) {
                    return false;
                }
            }
            return true;
        }
    }
}
