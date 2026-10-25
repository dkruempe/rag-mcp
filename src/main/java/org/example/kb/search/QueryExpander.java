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
 */
@Service
public class QueryExpander {

    private static final Logger log = LoggerFactory.getLogger(QueryExpander.class);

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
        if (aliases.isEmpty()) {
            return query;
        }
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
                    && (product == null || !alias.product().equalsIgnoreCase(product))) {
                // Product-scoped aliases only apply when that product is known:
                // otherwise "kopiere" would expand to both CICS "copy" and
                // COBOL "move" and turn a mixed AND query into a contradiction.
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
}
