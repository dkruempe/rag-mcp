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
 * The frozen holdout is a data contract: its SHA-256 manifest, validated
 * question schema and unique ids must not change without an explicit review.
 * It is a validation subset sampled from development sets, not an independent
 * holdout; a distinct holdout is tracked as backlog. This test runs in every
 * build and needs no corpus.
 */
class HoldoutFreezeTest {

    private static final Path DIR = Path.of("src/main/resources/eval/holdout");
    private static final Path YAML = DIR.resolve("questions-holdout.yaml");
    private static final Path MANIFEST = DIR.resolve("holdout.sha256");
    private static final Path TEST_DIR = Path.of("src/test/resources/eval/holdout");
    private static final Path TEST_YAML = TEST_DIR.resolve("questions-holdout.yaml");
    private static final Path TEST_MANIFEST = TEST_DIR.resolve("holdout.sha256");

    @Test
    void holdoutMatchesItsFrozenManifest() throws IOException, NoSuchAlgorithmException {
        assertThat(YAML).exists();
        assertThat(MANIFEST).exists();
        String line = Files.readString(MANIFEST).strip();
        String expected = line.split("\\s+")[0];
        String actual = HexFormat.of().formatHex(
                MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(YAML)));
        assertThat(actual).as("holdout SHA-256").isEqualTo(expected);
    }

    @Test
    void testResourceCopyIsByteIdentical() throws IOException {
        assertThat(TEST_YAML).exists();
        assertThat(TEST_MANIFEST).exists();
        assertThat(Files.readAllBytes(TEST_YAML)).isEqualTo(Files.readAllBytes(YAML));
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
