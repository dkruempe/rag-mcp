package io.github.dkruempe.kb.eval;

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
    void loadsCuratedTableRetrievalSetsAndKeepsThemConsistent() throws Exception {
        Path fullFile = Path.of(getClass().getResource(
                "/eval/questions-ibm-table-retrieval.yaml").toURI());
        Path headedFile = Path.of(getClass().getResource(
                "/eval/questions-ibm-table-retrieval-headed.yaml").toURI());
        Path tuneFile = Path.of(getClass().getResource(
                "/eval/questions-ibm-table-retrieval-tune.yaml").toURI());
        Path holdoutFile = Path.of(getClass().getResource(
                "/eval/questions-ibm-table-retrieval-holdout.yaml").toURI());

        EvalQuestionSet full = loader.load(fullFile);
        EvalQuestionSet headed = loader.load(headedFile);
        EvalQuestionSet tune = loader.load(tuneFile);
        EvalQuestionSet holdout = loader.load(holdoutFile);

        assertThat(full.questions()).hasSize(36);
        assertThat(headed.questions()).hasSize(36);
        assertThat(tune.questions()).hasSize(24);
        assertThat(holdout.questions()).hasSize(12);
        assertThat(full.questions()).allSatisfy(question ->
                assertThat(question.category()).isEqualTo(EvalQuestion.Category.TABLE));
        assertThat(full.questions()).allSatisfy(question -> {
            assertThat(question.headingContains()).isNotBlank();
            assertThat(question.mustContainTerms()).hasSize(1);
            assertThat(question.question().toLowerCase(java.util.Locale.ROOT))
                    .doesNotContain(question.headingContains().toLowerCase(
                            java.util.Locale.ROOT));
        });
        assertThat(tune.questions()).extracting(EvalQuestion::id)
                .doesNotContainAnyElementsOf(
                        holdout.questions().stream().map(EvalQuestion::id).toList());
        assertThat(java.util.stream.Stream.concat(
                tune.questions().stream(), holdout.questions().stream())
                .map(EvalQuestion::id).collect(java.util.stream.Collectors.toSet()))
                .containsExactlyInAnyOrderElementsOf(
                        full.questions().stream().map(EvalQuestion::id).toList());
    }

    @Test
    void retrievalCurationMatchesTheBlindGoldSet() throws Exception {
        Path fullFile = Path.of(getClass().getResource(
                "/eval/questions-ibm-table-retrieval.yaml").toURI());
        Path curationFile = Path.of(getClass().getResource(
                "/table-eval/retrieval-curation.tsv").toURI());
        EvalQuestionSet full = loader.load(fullFile);

        var rows = Files.readAllLines(curationFile).stream()
                .skip(1)
                .filter(line -> !line.isBlank())
                .map(line -> line.split("\t", -1))
                .toList();
        assertThat(rows).hasSize(full.questions().size());
        for (var row : rows) {
            assertThat(row).hasSize(6);
            assertThat(full.questions())
                    .filteredOn(question -> question.id().equals(row[0]))
                    .singleElement()
                    .satisfies(question -> {
                        assertThat(question.externalId()).isEqualTo(row[1]);
                        assertThat(question.headingContains()).isEqualTo(row[2]);
                        assertThat(question.mustContainTerms()).containsExactly(row[3]);
                        assertThat(question.source()).isEqualTo(row[4]);
                        assertThat(question.product()).isEqualTo(row[5]);
                    });
        }
    }

    @Test
    void loadsParaphrasePositiveSet() throws Exception {
        Path file = Path.of(getClass().getResource(
                "/eval/questions-answerability-paraphrases.yaml").toURI());

        EvalQuestionSet set = loader.load(file);

        assertThat(set.questions()).hasSize(12);
        assertThat(set.questions()).extracting(EvalQuestion::id)
                .contains("boot2", "cobol1", "cobol2")
                .doesNotHaveDuplicates();
        assertThat(set.questions()).allSatisfy(question -> {
            assertThat(question.source()).isNotBlank();
            assertThat(question.product()).isNotBlank();
            assertThat(question.headingContains()).isNotBlank();
        });
    }

    @Test
    void loadsTheProvisionalHomeAssistantSet() throws URISyntaxException {
        Path file = Path.of(getClass().getResource(
                "/eval/questions-home-assistant.yaml").toURI());

        EvalQuestionSet set = loader.load(file);

        assertThat(set.version()).isEqualTo(1);
        assertThat(set.questions()).hasSize(14);
        assertThat(set.questions()).extracting(EvalQuestion::source)
                .containsOnly("home-assistant-docs");
        assertThat(set.questions()).extracting(EvalQuestion::product)
                .containsOnly("home-assistant");
        assertThat(set.questions()).extracting(EvalQuestion::id).doesNotHaveDuplicates();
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
    void acceptsActivateViaAndStillRejectsUnknownFields(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                questions:
                  - id: table-1
                    question: "What is INTERCOM?"
                    source: docs
                    external_id: a.pdf
                    category: table
                    activate_via: cell
                """);
        EvalQuestionSet set = loader.load(file);
        assertThat(set.questions()).singleElement()
                .extracting(EvalQuestion::activateVia).isEqualTo("cell");

        Path unknown = write(tempDir, """
                questions:
                  - id: table-2
                    question: "What is INTERCOM?"
                    source: docs
                    external_id: a.pdf
                    category: table
                    activate_vai: cell
                """);
        assertThatThrownBy(() -> loader.load(unknown))
                .isInstanceOf(EvalException.class);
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
