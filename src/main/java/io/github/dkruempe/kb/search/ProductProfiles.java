package io.github.dkruempe.kb.search;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;

import io.github.dkruempe.kb.config.KbProperties;
import org.apache.lucene.queryparser.classic.QueryParser;

/**
 * Resolves the optional {@code kb.products.<name>} profile for a request
 * product. A missing profile means "use the global defaults", so custom
 * products work without any configuration.
 */
public final class ProductProfiles {

    /** Default title boost for an anchor that names no field explicitly. */
    public static final float DEFAULT_TITLE_BOOST = 20.0f;

    private ProductProfiles() {
    }

    public static KbProperties.ProductProfile find(KbProperties properties, String product) {
        if (properties == null || product == null || product.isBlank()) {
            return null;
        }
        Map<String, KbProperties.ProductProfile> profiles = properties.getProducts();
        if (profiles == null || profiles.isEmpty()) {
            return null;
        }
        for (Map.Entry<String, KbProperties.ProductProfile> entry : profiles.entrySet()) {
            if (ProductScope.appliesToScope(entry.getKey(), product)) {
                return entry.getValue();
            }
        }
        return null;
    }

    /**
     * Configured BM25 operator, or empty when the profile does not override
     * the built-in one.
     */
    public static Optional<QueryParser.Operator> operator(KbProperties properties, String product) {
        KbProperties.ProductProfile profile = find(properties, product);
        if (profile == null || profile.getBm25Operator() == null) {
            return Optional.empty();
        }
        return Optional.of(QueryParser.Operator.valueOf(profile.getBm25Operator()));
    }

    /** Configured fusion weight, or null when the profile leaves it global. */
    public static Double bm25Weight(KbProperties properties, String product) {
        KbProperties.ProductProfile profile = find(properties, product);
        return profile == null ? null : profile.getRrfBm25Weight();
    }

    /** Configured per-document chunk cap, or null when the profile leaves it global. */
    public static Integer maxChunksPerDoc(KbProperties properties, String product) {
        KbProperties.ProductProfile profile = find(properties, product);
        if (profile == null || profile.getMaxChunksPerDoc() == null
                || profile.getMaxChunksPerDoc() <= 0) {
            return null;
        }
        return profile.getMaxChunksPerDoc();
    }

    public static List<KbProperties.ProductCanonicalRule> canonicalRules(
            KbProperties properties, String product) {
        KbProperties.ProductProfile profile = find(properties, product);
        return profile == null ? List.of() : profile.getCanonicalRules();
    }

    /**
     * True when every {@code when} term, at least one {@code whenAny} term and
     * no {@code unless} term occurs in the query. Bare conditions (no
     * when/whenAny) never match, so a half-configured rule stays inert.
     */
    public static boolean matches(List<String> when, List<String> whenAny,
            List<String> unless, String query) {
        if (query == null || query.isBlank()
                || ((when == null || when.isEmpty())
                        && (whenAny == null || whenAny.isEmpty()))) {
            return false;
        }
        String normalizedQuery = normalize(query);
        if (when != null) {
            for (String term : when) {
                if (!contains(normalizedQuery, term)) {
                    return false;
                }
            }
        }
        if (whenAny != null && !whenAny.isEmpty()) {
            boolean any = false;
            for (String term : whenAny) {
                if (contains(normalizedQuery, term)) {
                    any = true;
                    break;
                }
            }
            if (!any) {
                return false;
            }
        }
        if (unless != null) {
            for (String term : unless) {
                if (contains(normalizedQuery, term)) {
                    return false;
                }
            }
        }
        return true;
    }

    /** Title boost for a rule: an explicit field boost wins, a bare rule means title. */
    public static float titleBoost(KbProperties.AnchorRule rule) {
        if (rule.getTitleBoost() > 0.0f) {
            return rule.getTitleBoost();
        }
        return rule.getHeadingBoost() > 0.0f ? 0.0f : DEFAULT_TITLE_BOOST;
    }

    private static boolean contains(String normalizedQuery, String term) {
        if (term == null || term.isBlank()) {
            return false;
        }
        return normalizedQuery.contains(normalize(term));
    }

    private static String normalize(String value) {
        return value.toLowerCase(Locale.ROOT).strip().replaceAll("\\s+", " ");
    }
}
