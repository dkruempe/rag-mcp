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
import java.util.Set;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * The frozen holdout is a data contract: its SHA-256 manifest and its question
 * ids must not change without an explicit review. This test runs in every build
 * and needs no corpus.
 */
class HoldoutFreezeTest {

    private static final Path DIR = Path.of("src/main/resources/eval/holdout");
    private static final Path YAML = DIR.resolve("questions-holdout.yaml");
    private static final Path MANIFEST = DIR.resolve("holdout.sha256");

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
    void holdoutCarriesUniqueQuestionsAcrossProducts() throws IOException {
        JsonNode root = YAMLMapper.builder().build().readTree(Files.readString(YAML));
        JsonNode questions = root.path("questions");
        assertThat(questions.isArray()).isTrue();
        assertThat(questions.size()).isEqualTo(240);

        Set<String> ids = new HashSet<>();
        Set<String> products = new HashSet<>();
        for (JsonNode question : questions) {
            assertThat(question.path("id").asString()).isNotBlank();
            assertThat(question.path("question").asString()).isNotBlank();
            assertThat(ids.add(question.path("id").asString())).isTrue();
            products.add(question.path("product").asString("unscoped"));
        }
        assertThat(products).contains("cics", "cobol", "db2-luw", "zos", "postgresql",
                "docker", "kubernetes", "gradle", "junit", "maven", "typescript",
                "home-assistant", "spring-batch", "clean-code");
        // Products with fewer curated questions than the 15 target are recorded
        // in the report; the holdout must not invent questions to hide that.
        assertThat(products).contains("db2-zos");
    }

    @Test
    void everyProductKeepsAtLeastThreeQuestions() throws IOException {
        JsonNode questions = YAMLMapper.builder().build()
                .readTree(Files.readString(YAML)).path("questions");
        java.util.Map<String, Integer> counts = new java.util.TreeMap<>();
        for (JsonNode question : questions) {
            counts.merge(question.path("product").asString("unscoped"), 1, Integer::sum);
        }
        assertThat(counts.values()).allSatisfy(count ->
                assertThat(count).as("holdout questions per product").isGreaterThanOrEqualTo(3));
        List<String> belowFifteen = counts.entrySet().stream()
                .filter(entry -> entry.getValue() < 15)
                .map(java.util.Map.Entry::getKey)
                .sorted()
                .toList();
        assertThat(belowFifteen).containsExactly("db2", "db2-zos", "spring-boot");
    }
}
