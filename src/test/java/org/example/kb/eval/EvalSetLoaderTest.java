package org.example.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URISyntaxException;
import java.nio.file.Files;
import java.nio.file.Path;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class EvalSetLoaderTest {

    private final EvalSetLoader loader = new EvalSetLoader();

    @Test
    void loadsSeedSetWithEveryCategory() throws URISyntaxException {
        Path file = Path.of(getClass().getResource("/eval/questions.yaml").toURI());

        EvalQuestionSet set = loader.load(file);

        assertThat(set.version()).isEqualTo(1);
        assertThat(set.questions()).hasSize(33);
        assertThat(set.questions()).extracting(EvalQuestion::id).doesNotHaveDuplicates();
        assertThat(set.questions()).extracting(EvalQuestion::category)
                .containsOnly(EvalQuestion.Category.IDENTIFIER,
                        EvalQuestion.Category.NATURAL_EN,
                        EvalQuestion.Category.PARAPHRASE_DE);
        assertThat(set.questions()).allSatisfy(question -> {
            assertThat(question.source()).isEqualTo("spring-boot-docs");
            assertThat(question.externalId()).isNotBlank();
            assertThat(question.titleRegex()).isNull();
        });
        assertThat(set.questions().stream()
                .collect(java.util.stream.Collectors.groupingBy(
                        EvalQuestion::category, java.util.stream.Collectors.counting())))
                .containsEntry(EvalQuestion.Category.IDENTIFIER, 10L)
                .containsEntry(EvalQuestion.Category.NATURAL_EN, 13L)
                .containsEntry(EvalQuestion.Category.PARAPHRASE_DE, 10L);
    }

    @Test
    void loadsUnscopedSetWithoutProduct() throws URISyntaxException {
        Path file = Path.of(getClass().getResource("/eval/questions-unscoped.yaml").toURI());

        EvalQuestionSet set = loader.load(file);

        assertThat(set.version()).isEqualTo(1);
        assertThat(set.questions()).hasSize(20);
        assertThat(set.questions()).extracting(EvalQuestion::id)
                .doesNotHaveDuplicates()
                .allMatch(id -> id.startsWith("unscoped-"));
        assertThat(set.questions()).extracting(EvalQuestion::product).containsOnlyNulls();
        assertThat(set.questions()).extracting(EvalQuestion::source)
                .containsOnly("ibm-db2", "ibm-zos", "ibm-cics", "ibm-cobol",
                        "spring-boot-docs", "spring-batch-docs");
        assertThat(set.questions()).extracting(EvalQuestion::category).contains(
                EvalQuestion.Category.IDENTIFIER,
                EvalQuestion.Category.NATURAL_EN,
                EvalQuestion.Category.PARAPHRASE_DE);
    }

    @Test
    void loadsIbmSetsWithSplitDb2Platforms() throws URISyntaxException {
        Path ibm = Path.of(getClass().getResource("/eval/questions-ibm.yaml").toURI());
        EvalQuestionSet set = loader.load(ibm);

        assertThat(set.questions()).hasSize(162);
        assertThat(set.questions()).extracting(EvalQuestion::id).doesNotHaveDuplicates();
        assertThat(set.questions()).extracting(EvalQuestion::product)
                .contains("db2-luw", "db2-zos")
                .doesNotContain("db2");
        assertThat(set.questions())
                .filteredOn(question -> "db2-sqlcode-911-luw".equals(question.id()))
                .singleElement()
                .satisfies(question -> {
                    assertThat(question.product()).isEqualTo("db2-luw");
                    assertThat(question.externalId()).isEqualTo("db2_perf_tune_115.pdf");
                    assertThat(question.mustContainTerms()).contains("-911");
                });
        assertThat(set.questions())
                .filteredOn(question -> "db2-sqlcode-911-zos".equals(question.id()))
                .singleElement()
                .satisfies(question -> {
                    assertThat(question.product()).isEqualTo("db2-zos");
                    assertThat(question.externalId()).isEqualTo("db2z_12_codesbook.pdf");
                    assertThat(question.mustContainTerms()).contains("-911");
                });

        Path chunking = Path.of(
                getClass().getResource("/eval/questions-ibm-chunking.yaml").toURI());
        assertThat(loader.load(chunking).questions()).hasSize(29)
                .extracting(EvalQuestion::product)
                .containsOnly("db2-luw", "cics", "cobol", "zos");
    }

    @Test
    void assignsIdsWhenMissing(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                version: 1
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                """);

        EvalQuestionSet set = loader.load(file);

        assertThat(set.questions()).singleElement()
                .satisfies(question -> assertThat(question.id()).isEqualTo("q-01"));
    }

    @Test
    void rejectsUnknownFields(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                questions:
                  - question: "How do I lock a table?"
                    category: en-natural
                    source: docs
                    external_id: a.adoc
                    heading_contain: "LOCK TABLE"
                """);

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(EvalException.class)
                .hasMessageContaining("heading_contain");
    }

    @Test
    void rejectsTwoDocumentSelectors(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                questions:
                  - question: "How do I lock a table?"
                    source: docs
                    external_id: a.adoc
                    title_regex: "LOCK.*"
                """);

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(EvalException.class)
                .hasMessageContaining("exactly one");
    }

    @Test
    void rejectsDuplicateIds(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                questions:
                  - id: same
                    question: "one"
                    source: docs
                    external_id: a.adoc
                  - id: same
                    question: "two"
                    source: docs
                    external_id: b.adoc
                """);

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(EvalException.class)
                .hasMessageContaining("Duplicate question id");
    }

    @Test
    void reportsMissingFile() {
        assertThatThrownBy(() -> loader.load(Path.of("does/not/exist.yaml")))
                .isInstanceOf(EvalException.class)
                .hasMessageContaining("not found");
    }

    private static Path write(Path dir, String yaml) throws Exception {
        Path file = dir.resolve("questions.yaml");
        Files.writeString(file, yaml);
        return file;
    }
}
