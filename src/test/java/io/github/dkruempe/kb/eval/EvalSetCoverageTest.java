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
