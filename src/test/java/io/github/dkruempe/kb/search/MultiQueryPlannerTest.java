package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class MultiQueryPlannerTest {

    @Test
    void anIdentifierQueryGetsAnIdentifierOnlyKeywordVariant() {
        List<MultiQueryPlanner.Variant> variants = MultiQueryPlanner.variants(
                "What does SQLCODE -803 mean?", QueryPlanner.plan("What does SQLCODE -803 mean?"),
                null, "hybrid", 3);

        assertThat(variants).anySatisfy(variant -> {
            assertThat(variant.id()).isEqualTo(MultiQueryPlanner.IDENTIFIER);
            assertThat(variant.query()).contains("-803");
            assertThat(variant.mode()).isEqualTo(MultiQueryPlanner.MODE_KEYWORD);
        });
        assertThat(variants).noneMatch(variant -> variant.id().equals("english"));
    }

    @Test
    void aMultiProductQuestionGetsOneScopedVariantPerProduct() {
        String query = "How do I use CICS COMMAREA from a Db2 stored procedure?";
        List<MultiQueryPlanner.Variant> variants = MultiQueryPlanner.variants(
                query, QueryPlanner.plan(query), null, "hybrid", 4);

        assertThat(variants.stream().map(MultiQueryPlanner.Variant::id))
                .contains("product:cics", "product:db2");
        assertThat(variants).filteredOn(variant -> variant.id().equals("product:cics"))
                .allSatisfy(variant -> {
                    assertThat(variant.product()).isEqualTo("cics");
                    assertThat(variant.query()).isEqualTo(query);
                });
    }

    @Test
    void theVariantBudgetIsRespected() {
        List<MultiQueryPlanner.Variant> variants = MultiQueryPlanner.variants(
                "How do I use CICS COMMAREA from a Db2 stored procedure?",
                QueryPlanner.plan("How do I use CICS COMMAREA from a Db2 stored procedure?"),
                null, "hybrid", 2);

        assertThat(variants).hasSize(2);
    }

    @Test
    void aVariantThatRepeatsTheRequestIsDeduplicated() {
        List<MultiQueryPlanner.Variant> variants = MultiQueryPlanner.variants(
                "CICS COMMAREA", QueryPlanner.plan("CICS COMMAREA"), "cics", "keyword", 4);

        assertThat(variants).noneMatch(variant ->
                variant.product() != null && variant.product().equals("cics")
                        && variant.mode().equals("keyword"));
        assertThat(variants).noneMatch(variant ->
                variant.id().equals(MultiQueryPlanner.NORMALIZED));
    }

    @Test
    void plainQueriesWithoutIdentifiersOrProductsProduceNoVariant() {
        // A stopword-stripped list was measured and diluted the fused order;
        // the planner must not spend a retrieval pass on it.
        List<MultiQueryPlanner.Variant> variants = MultiQueryPlanner.variants(
                "How do I lock a table explicitly?", QueryPlanner.plan(
                        "How do I lock a table explicitly?"), null, "hybrid", 3);

        assertThat(variants).isEmpty();
    }

    @Test
    void planningIsDeterministic() {
        String query = "What does SQLCODE -803 mean in Db2 for z/OS?";
        assertThat(MultiQueryPlanner.variants(query, QueryPlanner.plan(query), null, "auto", 3))
                .isEqualTo(MultiQueryPlanner.variants(query, QueryPlanner.plan(query), null,
                        "auto", 3));
    }

    @Test
    void zeroBudgetDisablesVariants() {
        assertThat(MultiQueryPlanner.variants("What does SQLCODE -803 mean?",
                QueryPlanner.plan("What does SQLCODE -803 mean?"), null, "hybrid", 0)).isEmpty();
    }
}
