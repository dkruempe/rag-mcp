package io.github.dkruempe.kb.eval;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnswerabilityProbeLoaderTest {

    private static final Path MAIN = Path.of(
            "src/main/resources/eval/answerability-negatives.yaml");
    private static final Path TEST = Path.of(
            "src/test/resources/eval/answerability-negatives.yaml");

    private final AnswerabilityProbeLoader loader = new AnswerabilityProbeLoader();

    @Test
    void loadsNegativeProbeSet() {
        AnswerabilityProbeSet set = loader.load(MAIN);

        assertThat(set.version()).isEqualTo(1);
        assertThat(set.probes()).hasSize(303);
        assertThat(set.probes()).extracting(AnswerabilityProbe::id).doesNotHaveDuplicates();
        assertThat(set.probes().stream()
                .collect(Collectors.groupingBy(
                        AnswerabilityProbe::kind, Collectors.counting())))
                .containsEntry(AnswerabilityProbe.Kind.OFF_CORPUS, 130L)
                .containsEntry(AnswerabilityProbe.Kind.NEAR_MISS, 170L)
                .containsEntry(AnswerabilityProbe.Kind.WRONG_PRODUCT, 3L);
        assertThat(set.probes())
                .filteredOn(probe -> "de".equals(probe.lang()))
                .hasSize(40);
        assertThat(set.probes()).allSatisfy(probe -> {
            assertThat(probe.question()).isNotBlank();
            assertThat(probe.anchorTerms()).isNotEmpty();
            assertThat(probe.anchorTerms()).allSatisfy(anchor -> assertThat(anchor).isNotBlank());
            assertThat(probe.why()).isNotBlank();
        });
    }

    @Test
    void testResourceCopyIsByteIdentical() throws Exception {
        assertThat(Files.isRegularFile(TEST)).isTrue();
        assertThat(Files.readAllBytes(TEST)).isEqualTo(Files.readAllBytes(MAIN));
    }

    @Test
    void assignsIdsWhenMissing(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                version: 1
                probes:
                  - question: "How do I tune PostgreSQL autovacuum?"
                    kind: off-corpus
                    anchor_terms: ["autovacuum"]
                    why: "PostgreSQL is not in the corpus"
                """);

        AnswerabilityProbeSet set = loader.load(file);

        assertThat(set.probes()).singleElement()
                .satisfies(probe -> {
                    assertThat(probe.id()).isEqualTo("p-01");
                    assertThat(probe.lang()).isEqualTo("en");
                    assertThat(probe.product()).isNull();
                });
    }

    @Test
    void rejectsUnknownKind(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                version: 1
                probes:
                  - id: p-01
                    question: "How do I tune PostgreSQL autovacuum?"
                    kind: nonsense
                    lang: en
                    anchor_terms: ["autovacuum"]
                    why: "PostgreSQL is not in the corpus"
                """);

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(EvalException.class)
                .hasMessageContaining("nonsense")
                .hasMessageContaining("off-corpus");
    }

    @Test
    void rejectsUnknownFields(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                version: 1
                probes:
                  - id: p-01
                    question: "How do I tune PostgreSQL autovacuum?"
                    kind: off-corpus
                    lang: en
                    anchor_term: ["autovacuum"]
                    why: "PostgreSQL is not in the corpus"
                """);

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(EvalException.class)
                .hasMessageContaining("anchor_term");
    }

    @Test
    void rejectsDuplicateIds(@TempDir Path tempDir) throws Exception {
        Path file = write(tempDir, """
                version: 1
                probes:
                  - id: same
                    question: "one"
                    kind: off-corpus
                    anchor_terms: ["a"]
                    why: "one"
                  - id: same
                    question: "two"
                    kind: near-miss
                    anchor_terms: ["b"]
                    why: "two"
                """);

        assertThatThrownBy(() -> loader.load(file))
                .isInstanceOf(EvalException.class)
                .hasMessageContaining("Duplicate probe id");
    }

    @Test
    void reportsMissingFile() {
        assertThatThrownBy(() -> loader.load(Path.of("does/not/exist.yaml")))
                .isInstanceOf(EvalException.class)
                .hasMessageContaining("not found");
    }

    private static Path write(Path dir, String yaml) throws Exception {
        Path file = dir.resolve("answerability-negatives.yaml");
        Files.writeString(file, yaml);
        return file;
    }
}
