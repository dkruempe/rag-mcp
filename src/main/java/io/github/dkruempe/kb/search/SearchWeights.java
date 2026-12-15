package io.github.dkruempe.kb.search;

import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchRequest;

/**
 * Product-scoped fusion weights shared by the ranking pipeline and the table
 * branch policy. Keeping this in one place prevents the branch weight from
 * drifting away from the BM25 weight used in RRF.
 */
public final class SearchWeights {

    private SearchWeights() {
    }

    public static double bm25Weight(SearchRequest request, KbProperties properties) {
        return bm25Weight(request, properties, null);
    }

    public static double bm25Weight(SearchRequest request, KbProperties properties,
            EffectiveProductProfile effective) {
        if (request.product() == null || request.product().isBlank()) {
            return properties.getSearch().getRrfBm25WeightUnscoped();
        }
        Double profileWeight = effective == null
                ? ProductProfiles.bm25Weight(properties, request.product())
                : ProductProfiles.bm25Weight(effective.profile());
        if (profileWeight != null) {
            return profileWeight;
        }
        Map<String, Double> weights = properties.getSearch().getRrfBm25Weights();
        for (String key : ProductScope.lookupKeys(request.product())) {
            Double perProduct = weights.get(key);
            if (perProduct != null) {
                return perProduct;
            }
        }
        return properties.getSearch().getRrfBm25Weight();
    }

    /**
     * Effective table-branch weight. {@code -1} derives from the product BM25
     * weight (0.4 unscoped); an explicit value {@code >= 0} overrides both
     * scopes; 0 disables the table mode.
     */
    public static double tableWeight(SearchRequest request, KbProperties properties) {
        return tableWeight(request, properties, null);
    }

    public static double tableWeight(SearchRequest request, KbProperties properties,
            EffectiveProductProfile effective) {
        Double profileWeight = effective == null ? null : effective.profile().getTableBranchWeight();
        double configured = profileWeight != null
                ? profileWeight
                : properties.getSearch().getTableBranchWeight();
        if (configured >= 0) {
            return configured;
        }
        if (request.product() == null || request.product().isBlank()) {
            return properties.getSearch().getTableBranchWeightUnscoped();
        }
        return bm25Weight(request, properties, effective);
    }
}
