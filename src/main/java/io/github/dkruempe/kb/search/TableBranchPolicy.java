package io.github.dkruempe.kb.search;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchRequest;

/**
 * Single source of truth for "may the table branch run?".
 *
 * <p>The policy is query-shape and configuration only; it never inspects
 * retrieval results. {@code tableBoost > 0} deliberately disables the branch
 * so the old score multiplier and the structural branch cannot stack.</p>
 */
public record TableBranchPolicy(boolean active, boolean lookup, double weight) {

    public static TableBranchPolicy evaluate(SearchRequest request, TableIntent.Decision decision,
            boolean embeddingsAvailable, KbProperties properties) {
        return evaluate(request, decision, embeddingsAvailable, properties, null);
    }

    public static TableBranchPolicy evaluate(SearchRequest request, TableIntent.Decision decision,
            boolean embeddingsAvailable, KbProperties properties,
            EffectiveProductProfile effective) {
        KbProperties.ProductProfile profile = effective == null ? null : effective.profile();
        boolean enabled = profile != null && profile.getTableBranchEnabled() != null
                ? profile.getTableBranchEnabled()
                : properties.getSearch().isTableBranchEnabled();
        double boost = profile != null && profile.getTableBoost() != null
                ? profile.getTableBoost()
                : properties.getSearch().getTableBoost();
        boolean lookup = decision != null && decision.lookup();
        double weight = SearchWeights.tableWeight(request, properties, effective);
        boolean boostOff = !(boost > 0.0);
        boolean active = enabled
                && lookup
                && weight > 0.0
                && boostOff
                && embeddingsAvailable;
        return new TableBranchPolicy(active, lookup, weight);
    }
}
