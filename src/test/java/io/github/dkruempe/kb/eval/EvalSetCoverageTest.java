package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import io.github.dkruempe.kb.admin.OptimizerEligibility;
import io.github.dkruempe.kb.config.RankingOptimizationPolicy;
import io.github.dkruempe.kb.search.ProductScope;
import org.junit.jupiter.api.Test;

/**
 * Every product that the MCP eval surface advertises needs at least one bundled
 * question set that the ranking optimizer accepts: ten tune and ten validate
 * questions under the default policy. The check deliberately reuses
 * {@link OptimizerEligibility} instead of re-implementing the split arithmetic,
 * so a policy or split change cannot silently drift from this gate.
 */
class EvalSetCoverageTest {

    private static final Path EVAL_DIR = Path.of("src/test/resources/eval");
    private static final Pattern TOP_LEVEL_QUESTIONS = Pattern.compile("^questions:\\s*$");

    private static final List<String> PRODUCTS = List.of(
            "cics", "clean-code", "cobol", "db2", "db2-luw", "db2-zos", "docker",
            "gradle", "hlasm", "home-assistant", "junit", "kubernetes", "maven",
            "postgresql", "spring-batch", "spring-boot", "typescript", "zos");

    private static final List<String> COVERAGE_SETS = List.of(
            "questions-clean-code-coverage.yaml",
            "questions-db2-zos-coverage.yaml",
            "questions-docker-coverage.yaml",
            "questions-gradle-coverage.yaml",
            "questions-hlasm-coverage.yaml",
            "questions-home-assistant-coverage.yaml",
            "questions-junit-coverage.yaml",
            "questions-kubernetes-coverage.yaml",
            "questions-maven-coverage.yaml",
            "questions-postgresql-coverage.yaml",
            "questions-spring-batch-coverage.yaml",
            "questions-typescript-coverage.yaml");

    /**
     * Canonical per-product sets that were extended to a 10/10 split on
     * 2026-12-13. The coverage sets already keep every product eligible; this
     * map additionally guards the names the optimizer UI lists under the product
     * name, so a future edit cannot silently drop one back below the floor.
     */
    private static final Map<String, String> CANONICAL_SETS = Map.ofEntries(
            Map.entry("questions-clean-code.yaml", "clean-code"),
            Map.entry("questions-docker.yaml", "docker"),
            Map.entry("questions-gradle.yaml", "gradle"),
            Map.entry("questions-home-assistant.yaml", "home-assistant"),
            Map.entry("questions-junit.yaml", "junit"),
            Map.entry("questions-kubernetes.yaml", "kubernetes"),
            Map.entry("questions-maven.yaml", "maven"),
            Map.entry("questions-postgresql.yaml", "postgresql"),
            Map.entry("questions-spring-batch.yaml", "spring-batch"),
            Map.entry("questions-typescript.yaml", "typescript"));

    @Test
    void everyProductHasAnEligibleQuestionSet() throws IOException {
        Map<String, EvalQuestionSet> sets = loadBundledQuestionSets();
        RankingOptimizationPolicy policy = RankingOptimizationPolicy.defaults();

        List<String> missing = new ArrayList<>();
        Map<String, List<String>> coverage = new LinkedHashMap<>();
        for (String product : PRODUCTS) {
            List<String> eligibleSets = new ArrayList<>();
            for (Map.Entry<String, EvalQuestionSet> set : sets.entrySet()) {
                OptimizerEligibility.Coverage result = OptimizerEligibility.evaluate(
                        set.getValue().questions(), product, policy);
                if (result.eligible()) {
                    eligibleSets.add(set.getKey() + " (tune=" + result.tune()
                            + ", validate=" + result.validate() + ")");
                }
            }
            if (eligibleSets.isEmpty()) {
                missing.add(product);
            } else {
                coverage.put(product, eligibleSets);
            }
        }

        assertThat(missing)
                .as("products without an eligible set (tune>=10, validate>=10). "
                        + "Loaded sets: %s. Eligible sets: %s", sets.keySet(), coverage)
                .isEmpty();
    }

    @Test
    void canonicalProductSetsAreOptimizerEligible() throws IOException {
        Map<String, EvalQuestionSet> sets = loadBundledQuestionSets();
        RankingOptimizationPolicy policy = RankingOptimizationPolicy.defaults();

        for (Map.Entry<String, String> entry : CANONICAL_SETS.entrySet()) {
            EvalQuestionSet set = sets.get(entry.getKey());
            assertThat(set).as(entry.getKey()).isNotNull();
            OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                    set.questions(), entry.getValue(), policy);
            assertThat(coverage.eligible())
                    .as("%s must stay optimizer-eligible for %s: %s",
                            entry.getKey(), entry.getValue(), coverage.reason())
                    .isTrue();
        }
    }

    @Test
    void everyCoverageSetHasTwentyQuestionsAndATenTenSplit() throws IOException {
        Map<String, EvalQuestionSet> sets = loadBundledQuestionSets();
        RankingOptimizationPolicy policy = RankingOptimizationPolicy.defaults();
        assertThat(sets.keySet()).containsAll(COVERAGE_SETS);

        for (Map.Entry<String, EvalQuestionSet> entry : sets.entrySet()) {
            if (!entry.getKey().endsWith("-coverage.yaml")) {
                continue;
            }
            EvalQuestionSet set = entry.getValue();
            assertThat(set.questions()).as(entry.getKey()).hasSize(20);
            Set<String> products = set.questions().stream()
                    .map(question -> ProductScope.normalize(question.product()))
                    .filter(Objects::nonNull)
                    .collect(java.util.stream.Collectors.toCollection(LinkedHashSet::new));
            assertThat(products).as(entry.getKey()).hasSize(1);
            OptimizerEligibility.Coverage coverage = OptimizerEligibility.evaluate(
                    set.questions(), products.iterator().next(), policy);
            assertThat(coverage.tune()).as(entry.getKey()).isEqualTo(10);
            assertThat(coverage.validate()).as(entry.getKey()).isEqualTo(10);
        }
    }

    private static Map<String, EvalQuestionSet> loadBundledQuestionSets() throws IOException {
        EvalSetLoader loader = new EvalSetLoader();
        Map<String, EvalQuestionSet> sets = new LinkedHashMap<>();
        try (Stream<Path> files = Files.list(EVAL_DIR)) {
            List<Path> candidates = files
                    .filter(Files::isRegularFile)
                    .filter(path -> path.getFileName().toString().endsWith(".yaml"))
                    .sorted()
                    .toList();
            for (Path path : candidates) {
                String name = path.getFileName().toString();
                if ("answerability-negatives.yaml".equals(name)
                        || !hasTopLevelQuestions(path)) {
                    continue;
                }
                sets.put(name, loader.load(path));
            }
        }
        return sets;
    }

    private static boolean hasTopLevelQuestions(Path path) throws IOException {
        String content = Files.readString(path, StandardCharsets.UTF_8);
        return content.lines().anyMatch(TOP_LEVEL_QUESTIONS.asMatchPredicate());
    }
}
