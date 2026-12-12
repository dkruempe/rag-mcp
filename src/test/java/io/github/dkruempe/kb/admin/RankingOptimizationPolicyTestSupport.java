package io.github.dkruempe.kb.admin;

import java.util.List;

final class RankingOptimizationPolicyTestSupport {

    private RankingOptimizationPolicyTestSupport() {
    }

    static List<String> knobs() {
        return List.of("bm25Operator", "rrfBm25Weight", "rrfVectorWeight");
    }
}
