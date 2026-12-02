package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.SearchRequest;
import org.junit.jupiter.api.Test;

class TableBranchPolicyTest {

    private final KbProperties properties = new KbProperties();

    private SearchRequest request(String product) {
        return new SearchRequest("Which value is documented for INTERCOM?", 10, "hybrid",
                product, null, null, 1000);
    }

    private static TableIntent.Decision decision(boolean lookup) {
        return new TableIntent.Decision(lookup, lookup, false, true);
    }

    @Test
    void derivesTheScopedWeightFromBm25() {
        properties.getSearch().setTableBranchEnabled(true);
        properties.getSearch().setRrfBm25Weights(java.util.Map.of("db2", 5.0));
        TableBranchPolicy policy = TableBranchPolicy.evaluate(request("db2"), decision(true),
                true, properties);
        assertThat(policy.active()).isTrue();
        assertThat(policy.weight()).isEqualTo(5.0);
    }

    @Test
    void unscopedUsesItsOwnDamper() {
        properties.getSearch().setTableBranchEnabled(true);
        TableBranchPolicy policy = TableBranchPolicy.evaluate(request(null), decision(true),
                true, properties);
        assertThat(policy.active()).isTrue();
        assertThat(policy.weight()).isEqualTo(1.0);
    }

    @Test
    void explicitWeightOverridesBothScopes() {
        properties.getSearch().setTableBranchEnabled(true);
        properties.getSearch().setTableBranchWeight(3.0);
        properties.getSearch().setTableBranchWeightUnscoped(0.1);
        assertThat(TableBranchPolicy.evaluate(request("db2"), decision(true), true, properties)
                .weight()).isEqualTo(3.0);
        assertThat(TableBranchPolicy.evaluate(request(null), decision(true), true, properties)
                .weight()).isEqualTo(3.0);
    }

    @Test
    void zeroWeightDisablesTheMode() {
        properties.getSearch().setTableBranchEnabled(true);
        properties.getSearch().setTableBranchWeight(0.0);
        assertThat(TableBranchPolicy.evaluate(request("db2"), decision(true), true, properties)
                .active()).isFalse();
    }

    @Test
    void boostConflictDisablesTheBranch() {
        properties.getSearch().setTableBranchEnabled(true);
        properties.getSearch().setTableBoost(8.0);
        assertThat(TableBranchPolicy.evaluate(request("db2"), decision(true), true, properties)
                .active()).isFalse();
    }

    @Test
    void missingEmbeddingDisablesTheBranch() {
        properties.getSearch().setTableBranchEnabled(true);
        assertThat(TableBranchPolicy.evaluate(request("db2"), decision(true), false, properties)
                .active()).isFalse();
    }

    @Test
    void lookupFalseDisablesTheBranch() {
        properties.getSearch().setTableBranchEnabled(true);
        assertThat(TableBranchPolicy.evaluate(request("db2"), decision(false), true, properties)
                .active()).isFalse();
    }

    @Test
    void unscopedZeroOnlyDisablesUnscopedWhenDeriving() {
        properties.getSearch().setTableBranchEnabled(true);
        properties.getSearch().setTableBranchWeightUnscoped(0.0);
        properties.getSearch().setRrfBm25Weights(java.util.Map.of("db2", 5.0));
        assertThat(TableBranchPolicy.evaluate(request("db2"), decision(true), true, properties)
                .active()).isTrue();
        assertThat(TableBranchPolicy.evaluate(request(null), decision(true), true, properties)
                .active()).isFalse();
    }
}
