package io.github.dkruempe.kb.search;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Derives targeted retrieval variants from a deterministic {@link QueryPlanner}
 * plan. The original query always runs; variants are added only when they can
 * change the candidate set:
 *
 * <ul>
 *   <li>{@code identifier} — the extracted technical identifiers only, in
 *       keyword mode. A prose question about {@code SQLCODE -803} otherwise
 *       drowns the code in function words.</li>
 *   <li>{@code product:<name>} — the same question scoped to a product the
 *       query names (or the evidence layer detected). Two products means two
 *       scoped lists that RRF can merge.</li>
 *   <li>{@code normalized} — content tokens only, keyword mode. Last in
 *       priority because BM25 already drops stopwords; it runs only when the
 *       budget allows.</li>
 * </ul>
 *
 * <p>The planner is deliberately conservative: no variant without a concrete
 * trigger, de-duplicated by (query, product, mode), and bounded by
 * {@code maxVariants}. A German query gets no pseudo-English variant because
 * the glossary expansion on the original already produces the English terms;
 * a second list from a half-translated query would only add noise.</p>
 */
public final class MultiQueryPlanner {

    public static final String ORIGINAL = "original";
    public static final String IDENTIFIER = "identifier";
    public static final String NORMALIZED = "normalized";
    public static final String MODE_KEYWORD = "keyword";

    /**
     * @param id      stable variant id exposed as {@code variant}
     * @param query   query text for this variant
     * @param product product filter, or null for the request's scope
     * @param mode    retrieval mode, null to inherit the request mode
     */
    public record Variant(String id, String query, String product, String mode) {
    }

    private MultiQueryPlanner() {
    }

    /**
     * @param maxVariants maximum extra variants excluding the original; 0
     *                    disables multi-query planning entirely
     */
    public static List<Variant> variants(String query, QueryPlanner.Plan plan,
            String requestProduct, String requestMode, int maxVariants) {
        if (query == null || query.isBlank() || maxVariants <= 0) {
            return List.of();
        }
        List<Variant> variants = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        seen.add(key(query, requestProduct, requestMode));
        QueryPlanner.Plan effectivePlan = plan == null ? QueryPlanner.plan(query) : plan;

        if (!effectivePlan.entities().isEmpty()) {
            // The extractor reports every surface form of an identifier
            // ("SQLCODE", "-803", "803"). Joining them all would repeat the
            // code and dilute BM25; keep the first form of each distinct token.
            Set<String> distinct = new LinkedHashSet<>();
            for (String entity : effectivePlan.entities()) {
                distinct.add(entity.toLowerCase(Locale.ROOT));
            }
            if (!distinct.isEmpty()) {
                add(variants, seen, new Variant(IDENTIFIER,
                        String.join(" ", distinct), requestProduct, MODE_KEYWORD), maxVariants);
            }
        }
        // Product-scoped variants: the same text with a different filter. The
        // main unscoped page stays the primary list; these make the second
        // product's evidence reachable instead of refusing a comparison.
        for (String product : effectivePlan.products()) {
            add(variants, seen, new Variant("product:" + product, query, product,
                    requestMode), maxVariants);
        }
        // No stopword-stripped variant. It was measured on the dev sets and
        // consistently diluted the fused order (IBM MRR -0.015, Spring Boot
        // -0.032, German -0.027): BM25 already drops stopwords, so the extra
        // list only re-ranks the same candidates and pushes correct hits down.
        // The id stays reserved for a future variant that changes the
        // candidate set rather than its order.
        return List.copyOf(variants);
    }

    private static void add(List<Variant> variants, Set<String> seen, Variant variant,
            int maxVariants) {
        if (variants.size() >= maxVariants) {
            return;
        }
        String key = key(variant.query(), variant.product(), variant.mode());
        if (seen.add(key)) {
            variants.add(variant);
        }
    }

    private static String key(String query, String product, String mode) {
        return (query == null ? "" : query.strip().toLowerCase(Locale.ROOT))
                + "\u0000" + ProductScope.normalize(product)
                + "\u0000" + (mode == null ? "" : mode.toLowerCase(Locale.ROOT));
    }
}
