package org.example.kb.search;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

import org.example.kb.config.KbProperties;
import org.example.kb.domain.TermAlias;
import org.example.kb.store.TermAliasRepository;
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
            new CanonicalRule("zos", "hard links",
                    List.of(Pattern.compile("\\bhard\\s+links?\\b")),
                    null),
            new CanonicalRule("zos", "mounting zfs file systems",
                    List.of(Pattern.compile("\\bzfs\\b"),
                            Pattern.compile("\\bmount\\w*\\b"),
                            Pattern.compile("\\bfile\\s*systems?\\b")),
                    null));

    private final TermAliasRepository repository;
    private final KbProperties properties;
    private volatile List<AliasPattern> cache;

    public QueryExpander(TermAliasRepository repository, KbProperties properties) {
        this.repository = repository;
        this.properties = properties;
    }

    public String expand(String query, String product) {
        if (query == null || query.isBlank() || !properties.getSearch().isGlossaryEnabled()) {
            return query;
        }
        List<AliasPattern> aliases = aliases();
        String normalized = Normalizer.normalize(query, Normalizer.Form.NFKC)
                .toLowerCase(Locale.ROOT);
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
            if (!entry.germanPattern().matcher(normalized).find()) {
                continue;
            }
            if (entry.englishPattern().matcher(normalized).find()) {
                continue;
            }
            if (!added.add(alias.termEn().toLowerCase(Locale.ROOT))) {
                continue;
            }
            additions.append(' ').append(alias.termEn());
        }

        // Rules see the original question plus glossary additions, so a German
        // concept can trigger through either its German wording or the English
        // alias the glossary just appended.
        String conceptText = normalized + additions.toString().toLowerCase(Locale.ROOT);
        for (CanonicalRule rule : CANONICAL_RULES) {
            if (added.size() >= maxTerms) {
                break;
            }
            if (!rule.appliesTo(product, conceptText)) {
                continue;
            }
            String canonical = rule.canonicalTerm();
            if (!added.add(canonical.toLowerCase(Locale.ROOT))) {
                continue;
            }
            additions.append(' ').append(canonical);
        }

        if (additions.isEmpty()) {
            return query;
        }
        String expanded = query + additions;
        log.debug("Expanded query '{}' to '{}'", query, expanded);
        return expanded;
    }

    private List<AliasPattern> aliases() {
        List<AliasPattern> cached = cache;
        if (cached != null) {
            return cached;
        }
        synchronized (this) {
            if (cache == null) {
                List<AliasPattern> loaded = new ArrayList<>();
                for (TermAlias alias : repository.findAll()) {
                    if (alias.termDe() == null || alias.termDe().isBlank()
                            || alias.termEn() == null || alias.termEn().isBlank()) {
                        continue;
                    }
                    loaded.add(new AliasPattern(alias, pattern(alias.termDe()), pattern(alias.termEn())));
                }
                loaded.sort(Comparator.comparingInt(
                        (AliasPattern entry) -> entry.alias().termDe().length()).reversed());
                cache = List.copyOf(loaded);
                log.info("Query glossary loaded with {} terms", cache.size());
            }
            return cache;
        }
    }

    private static Pattern pattern(String term) {
        return Pattern.compile("(?iu)(?<![\\p{L}\\p{N}])" + Pattern.quote(term.strip())
                + "(?![\\p{L}\\p{N}])");
    }

    private record AliasPattern(TermAlias alias, Pattern germanPattern, Pattern englishPattern) {
    }

    private record CanonicalRule(String product, String canonicalTerm, List<Pattern> required,
            Pattern forbidden) {

        boolean appliesTo(String queryProduct, String text) {
            if (queryProduct == null || queryProduct.isBlank()
                    || !ProductScope.appliesToScope(product, queryProduct)) {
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
