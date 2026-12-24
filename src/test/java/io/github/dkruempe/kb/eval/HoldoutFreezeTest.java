package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.jupiter.api.Test;

/**
 * Both frozen holdout files are a data contract: their SHA-256 manifest,
 * validated question schema and unique ids must not change without an explicit
 * review. {@code questions-holdout.yaml} is the historical 240-question
 * validation subset sampled from development sets. {@code questions-holdout-new.yaml}
 * is the frozen 160-question independent holdout with zero id/text overlap
 * against development sets. This test runs in every build and needs no corpus.
 */
class HoldoutFreezeTest {

    private static final Path DIR = Path.of("src/main/resources/eval/holdout");
    private static final Path YAML = DIR.resolve("questions-holdout.yaml");
    private static final Path NEW_YAML = DIR.resolve("questions-holdout-new.yaml");
    private static final Path MANIFEST = DIR.resolve("holdout.sha256");
    private static final Path TEST_DIR = Path.of("src/test/resources/eval/holdout");
    private static final Path TEST_YAML = TEST_DIR.resolve("questions-holdout.yaml");
    private static final Path TEST_NEW_YAML = TEST_DIR.resolve("questions-holdout-new.yaml");
    private static final Path TEST_MANIFEST = TEST_DIR.resolve("holdout.sha256");
    private static final List<String> FROZEN_FILES = List.of(
            "questions-holdout.yaml", "questions-holdout-new.yaml");

    @Test
    void bothHoldoutsMatchTheirFrozenManifest() throws IOException, NoSuchAlgorithmException {
        assertThat(YAML).exists();
        assertThat(NEW_YAML).exists();
        assertThat(MANIFEST).exists();
        Map<String, String> expected = new TreeMap<>();
        for (String line : Files.readAllLines(MANIFEST)) {
            if (line.isBlank() || line.strip().startsWith("#")) {
                continue;
            }
            String[] parts = line.strip().split("\\s+");
            assertThat(parts).as("manifest line %s", line).hasSize(2);
            expected.put(parts[1], parts[0]);
        }
        assertThat(expected.keySet()).containsExactlyInAnyOrderElementsOf(FROZEN_FILES);
        for (String name : FROZEN_FILES) {
            String actual = HexFormat.of().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(
                            Files.readAllBytes(DIR.resolve(name))));
            assertThat(actual).as("holdout SHA-256 for %s", name).isEqualTo(expected.get(name));
        }
    }

    @Test
    void testResourceCopyIsByteIdentical() throws IOException {
        assertThat(TEST_YAML).exists();
        assertThat(TEST_NEW_YAML).exists();
        assertThat(TEST_MANIFEST).exists();
        for (String name : FROZEN_FILES) {
            assertThat(Files.readAllBytes(TEST_DIR.resolve(name)))
                    .as("test-resource mirror %s", name)
                    .isEqualTo(Files.readAllBytes(DIR.resolve(name)));
        }
        assertThat(Files.readAllBytes(TEST_MANIFEST))
                .isEqualTo(Files.readAllBytes(MANIFEST));
    }

    @Test
    void holdoutCarriesUniqueQuestionsAcrossProductsThroughValidatingLoader() {
        EvalQuestionSet set = new EvalSetLoader().load(YAML);

        assertThat(set.questions()).hasSize(240);
        assertThat(set.questions()).extracting(EvalQuestion::id).doesNotHaveDuplicates();
        Set<String> ids = new HashSet<>();
        Set<String> products = new HashSet<>();
        for (EvalQuestion question : set.questions()) {
            assertThat(question.id()).isNotBlank();
            assertThat(question.question()).isNotBlank();
            assertThat(ids.add(question.id())).isTrue();
            products.add(question.product() == null ? "unscoped" : question.product());
        }
        assertThat(products).containsExactlyInAnyOrder(
                "cics", "clean-code", "cobol", "db2", "db2-luw", "db2-zos", "docker",
                "gradle", "home-assistant", "junit", "kubernetes", "maven", "postgresql",
                "spring-batch", "spring-boot", "typescript", "zos", "unscoped");
        // Explicit known exception: the bundled coverage sets include hlasm, but
        // the frozen holdout contains zero hlasm questions. Record it instead of
        // silently pretending hlasm is covered by the holdout.
        assertThat(products).doesNotContain("hlasm");
    }

    @Test
    void independentHoldoutHasTheFrozenShapeAndNoDevOverlap() throws IOException {
        EvalQuestionSet set = new EvalSetLoader().load(NEW_YAML);
        assertThat(set.questions()).hasSize(160);
        assertThat(set.questions()).extracting(EvalQuestion::id).doesNotHaveDuplicates();
        assertThat(set.questions()).extracting(EvalQuestion::question)
                .extracting(HoldoutFreezeTest::normalize).doesNotHaveDuplicates();

        Map<String, Long> products = set.questions().stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        EvalQuestion::product, TreeMap::new, java.util.stream.Collectors.counting()));
        assertThat(products).containsExactlyInAnyOrderEntriesOf(Map.ofEntries(
                Map.entry("spring-boot", 15L), Map.entry("spring-batch", 10L),
                Map.entry("postgresql", 13L), Map.entry("docker", 10L),
                Map.entry("kubernetes", 10L), Map.entry("maven", 8L),
                Map.entry("gradle", 8L), Map.entry("junit", 8L),
                Map.entry("typescript", 8L), Map.entry("home-assistant", 13L),
                Map.entry("clean-code", 5L), Map.entry("db2-luw", 13L),
                Map.entry("zos", 8L), Map.entry("db2-zos", 4L),
                Map.entry("cics", 11L), Map.entry("cobol", 10L),
                Map.entry("hlasm", 6L)));
        Map<EvalQuestion.Category, Long> categories = set.questions().stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        EvalQuestion::category, TreeMap::new,
                        java.util.stream.Collectors.counting()));
        assertThat(categories.get(EvalQuestion.Category.PARAPHRASE_DE)).isEqualTo(10L);
        assertThat(categories.get(EvalQuestion.Category.IDENTIFIER)).isEqualTo(110L);
        assertThat(categories.get(EvalQuestion.Category.NATURAL_EN)).isEqualTo(40L);

        Set<String> devIds = new HashSet<>();
        Set<String> devTexts = new HashSet<>();
        Set<String> newIds = new HashSet<>();
        Set<String> newTexts = new HashSet<>();
        set.questions().forEach(q -> {
            newIds.add(q.id());
            newTexts.add(normalize(q.question()));
        });
        for (Path root : List.of(Path.of("src/main/resources/eval"),
                Path.of("src/test/resources/eval"))) {
            try (var files = Files.walk(root)) {
                for (Path file : files.filter(p -> p.toString().endsWith(".yaml"))
                        .filter(p -> !p.toString().contains("/holdout/"))
                        .sorted().toList()) {
                    if (file.getFileName().toString().equals("answerability-negatives.yaml")) {
                        continue;
                    }
                    EvalQuestionSet dev = new EvalSetLoader().load(file);
                    for (EvalQuestion q : dev.questions()) {
                        devIds.add(q.id());
                        devTexts.add(normalize(q.question()));
                    }
                }
            }
        }
        assertThat(java.util.Collections.disjoint(newIds, devIds))
                .as("independent holdout ids must not occur in development sets").isTrue();
        assertThat(java.util.Collections.disjoint(newTexts, devTexts))
                .as("independent holdout question texts must not occur in development sets")
                .isTrue();
    }

    private static String normalize(String value) {
        return java.text.Normalizer.normalize(value == null ? "" : value,
                java.text.Normalizer.Form.NFKC)
                .replaceAll("\\s+", " ").strip().toLowerCase(java.util.Locale.ROOT);
    }

    @Test
    void everyProductKeepsAtLeastThreeQuestions() {
        EvalQuestionSet set = new EvalSetLoader().load(YAML);
        Map<String, Integer> counts = new TreeMap<>();
        for (EvalQuestion question : set.questions()) {
            String product = question.product() == null ? "unscoped" : question.product();
            counts.merge(product, 1, Integer::sum);
        }
        assertThat(counts.values()).allSatisfy(count ->
                assertThat(count).as("holdout questions per product").isGreaterThanOrEqualTo(3));
        List<String> belowFifteen = counts.entrySet().stream()
                .filter(entry -> entry.getValue() < 15)
                .map(Map.Entry::getKey)
                .sorted()
                .toList();
        assertThat(belowFifteen).containsExactly("db2", "db2-zos", "spring-boot");
    }
}
