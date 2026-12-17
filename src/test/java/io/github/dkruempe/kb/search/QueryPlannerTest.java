package io.github.dkruempe.kb.search;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class QueryPlannerTest {

    @Test
    void plansANaturalLanguageDb2Question() {
        QueryPlanner.Plan plan = QueryPlanner.plan("How do I lock a table in Db2?");

        assertThat(plan.language()).isEqualTo("en");
        assertThat(plan.products()).containsExactly("db2");
        assertThat(plan.db2Platform()).isEqualTo("db2-luw");
        assertThat(plan.intents()).contains("howto");
        assertThat(plan.ambiguities()).anySatisfy(ambiguity ->
                assertThat(ambiguity).contains("db2-luw"));
    }

    @Test
    void detectsGermanAndKeepsTheIntent() {
        QueryPlanner.Plan plan = QueryPlanner.plan("Wie sperre ich eine Tabelle?");
        assertThat(plan.language()).isEqualTo("de");
        assertThat(plan.intents()).contains("howto");
        assertThat(plan.ambiguities()).isNotEmpty();
    }

    @Test
    void splitsAMultiProductQuestionIntoSubQuestions() {
        QueryPlanner.Plan plan = QueryPlanner.plan(
                "How does Spring Batch write to a Db2 table?");

        assertThat(plan.products()).containsExactly("spring-batch", "db2");
        assertThat(plan.subQuestions()).extracting(QueryPlanner.SubQuestion::product)
                .containsExactly("spring-batch", "db2");
        assertThat(plan.comparison()).isFalse();
    }

    @Test
    void marksAComparisonAndTheZosPlatform() {
        QueryPlanner.Plan plan = QueryPlanner.plan("Db2 z/OS vs Db2 LUW locking");

        assertThat(plan.comparison()).isTrue();
        assertThat(plan.intents()).contains("compare");
        assertThat(plan.db2Platform()).isEqualTo("db2-zos");
    }

    @Test
    void extractsIdentifiersAsEntities() {
        QueryPlanner.Plan plan = QueryPlanner.plan("What does SQLCODE -803 mean?");

        assertThat(plan.intents()).contains("identifier");
        assertThat(plan.entities()).anySatisfy(entity ->
                assertThat(entity.toLowerCase(java.util.Locale.ROOT)).contains("-803"));
    }

    @Test
    void planningIsDeterministic() {
        String query = "How do I configure Db2 HADR with a standby?";
        assertThat(QueryPlanner.plan(query)).isEqualTo(QueryPlanner.plan(query));
    }

    @Test
    void exposesPlatformVersionDocumentTypeAndTroubleshootHints() {
        QueryPlanner.Plan plan = QueryPlanner.plan(
                "Why does the SQLCODE -803 error occur in Db2 12 for z/OS?");

        assertThat(plan.language()).isEqualTo("en");
        assertThat(plan.products()).contains("db2-zos");
        assertThat(plan.db2Platform()).isEqualTo("db2-zos");
        assertThat(plan.platforms()).contains("z/os");
        assertThat(plan.versions()).contains("12");
        assertThat(plan.documentTypes()).contains("error_codes");
        assertThat(plan.intents()).contains("troubleshoot", "identifier");
        assertThat(plan.scopeStrategy()).isEqualTo("named_product");
    }

    @Test
    void resolvesTheDb2PlatformComparisonToTwoConcretePlatforms() {
        QueryPlanner.Plan plan = QueryPlanner.plan("Db2 z/OS vs Db2 LUW locking");

        assertThat(plan.products()).containsExactly("db2-luw", "db2-zos");
        assertThat(plan.scopeStrategy()).isEqualTo("multi_product");
        assertThat(plan.platforms()).contains("z/os", "luw");
        assertThat(plan.subQuestions()).hasSize(2);
    }

    @Test
    void germanDetectionMatchesTheRetrievalHeuristic() {
        assertThat(QueryPlanner.plan("Welche Parameter steuern den Pufferpool?").language())
                .isEqualTo("de");
        assertThat(QueryPlanner.plan("database lock timeout").language()).isEqualTo("en");
    }
}
