package io.github.dkruempe.kb.index;

import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.LongFunction;

import org.apache.lucene.document.Document;

import io.github.dkruempe.kb.config.KbProperties;

/**
 * Post-fusion score adjustments: document authority, table-kind boost and source
 * penalties. Every factor multiplies the fused score, so {@code rawScore} and
 * {@code scoreBoost} stay meaningful and the candidate set never changes.
 *
 * <p>All three are opt-in and default to off; with default configuration the fused
 * order is untouched.</p>
 */
final class LuceneBoostPolicy {

    private final KbProperties properties;

    LuceneBoostPolicy(KbProperties properties) {
        this.properties = properties;
    }

    /** Applies every configured multiplier to the fused scores in place. */
    void apply(Map<Long, Double> scores, LongFunction<Document> documents, String query) {
        apply(scores, documents, query, null);
    }

    void apply(Map<Long, Double> scores, LongFunction<Document> documents, String query,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        applyDocumentAuthority(scores, documents, effective);
        applySourcePenalties(scores, documents, effective);
        applyChunkKindBoost(scores, documents, query, effective);
    }

    private void applyDocumentAuthority(Map<Long, Double> scores,
            LongFunction<Document> documents,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        Double profileBoost = effective == null ? null
                : effective.profile().getDocAuthorityBoost();
        double boost = profileBoost != null
                ? profileBoost
                : properties.getSearch().getDocAuthorityBoost();
        // Written as !(> 0) so NaN is treated like the disabled default.
        if (!(boost > 0.0)) {
            return;
        }
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Document document = documents.apply(entry.getKey());
            if (document == null) {
                continue;
            }
            double level = DocumentAuthority.level(document.get(LuceneFields.TITLE));
            entry.setValue(entry.getValue() * DocumentAuthority.multiplier(level, boost));
        }
    }

    /**
     * Opt-in multiplier for table chunks after fusion, heading rerank and the
     * source penalties, before MMR picks the final order.
     */
    private void applyChunkKindBoost(Map<Long, Double> scores,
            LongFunction<Document> documents, String query,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        Double profileBoost = effective == null ? null : effective.profile().getTableBoost();
        double boost = profileBoost != null
                ? profileBoost
                : properties.getSearch().getTableBoost();
        if (!(boost > 0.0)) {
            return;
        }
        List<String> queryTerms = effective != null && profileBoost != null
                ? effective.profile().getTableBoostQueryTerms()
                : properties.getSearch().getTableBoostQueryTerms();
        if (!queryTerms.isEmpty()) {
            String lowered = query == null ? "" : query.toLowerCase(Locale.ROOT);
            boolean matches = queryTerms.stream()
                    .filter(term -> term != null && !term.isBlank())
                    .anyMatch(term -> lowered.contains(term.toLowerCase(Locale.ROOT)));
            if (!matches) {
                return;
            }
        }
        List<String> products = profileBoost != null
                ? List.of()
                : properties.getSearch().getTableBoostProducts();
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Document document = documents.apply(entry.getKey());
            if (document == null || !"table".equals(document.get(LuceneFields.CHUNK_KIND))) {
                continue;
            }
            if (!products.isEmpty()) {
                String product = document.get(LuceneFields.PRODUCT);
                if (product == null
                        || products.stream().noneMatch(p -> p.equalsIgnoreCase(product))) {
                    continue;
                }
            }
            entry.setValue(entry.getValue() * (1.0 + boost));
        }
    }

    /**
     * Downranks structural pages after fusion and the heading/authority reranks.
     * Both penalties default to 0, so the fused order and every score stay
     * byte-identical unless a deployment opts in.
     */
    private void applySourcePenalties(Map<Long, Double> scores,
            LongFunction<Document> documents,
            io.github.dkruempe.kb.search.EffectiveProductProfile effective) {
        Double profileNavigation = effective == null ? null
                : effective.profile().getNavigationPenalty();
        Double profileAppendix = effective == null ? null
                : effective.profile().getAppendixPenalty();
        double navigation = profileNavigation != null
                ? profileNavigation
                : properties.getSearch().getNavigationPenalty();
        double appendix = profileAppendix != null
                ? profileAppendix
                : properties.getSearch().getAppendixPenalty();
        if (!(navigation > 0.0) && !(appendix > 0.0)) {
            return;
        }
        for (Map.Entry<Long, Double> entry : scores.entrySet()) {
            Document document = documents.apply(entry.getKey());
            if (document == null) {
                continue;
            }
            double factor = SourcePenalty.factor(
                    document.get(LuceneFields.URI), document.get(LuceneFields.TITLE),
                    navigation, appendix);
            if (factor != 1.0) {
                entry.setValue(entry.getValue() * factor);
            }
        }
    }
}
