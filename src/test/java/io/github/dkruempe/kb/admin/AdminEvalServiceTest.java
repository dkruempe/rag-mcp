package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.admin.AdminEvalService.EvalFile;
import io.github.dkruempe.kb.admin.AdminEvalService.ProductCoverage;
import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.domain.DocumentStatus;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import io.github.dkruempe.kb.store.DocumentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AdminEvalServiceTest {

    @Test
    void listsInjectedBundledSetNextToTheDevDirectory(@TempDir Path home,
            @TempDir Path devEval) throws Exception {
        Files.writeString(devEval.resolve("decoy.yaml"), "questions: []");
        Files.writeString(devEval.resolve("decoy.yml"), """
                version: 1
                questions:
                  - id: q1
                    question: "What is a COMMAREA?"
                    category: en-natural
                    source: ibm-cics
                    product: cics
                    external_id: cics.html
                """);
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(0L), new EvalSetLoader(), devEval,
                List.of("questions-home-assistant.yaml"));

        assertThat(service.files()).extracting(EvalFile::name)
                .contains("decoy.yaml", "decoy.yml", "questions-home-assistant.yaml");
        assertThat(service.files())
                .filteredOn(file -> file.name().equals("decoy.yml"))
                .extracting(EvalFile::runnable)
                .containsExactly(true);
    }

    @Test
    void excludesBundledSetsThatAreNotInjected(@TempDir Path home,
            @TempDir Path devEval) throws Exception {
        Files.writeString(devEval.resolve("decoy.yaml"), "questions: []");
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(0L), new EvalSetLoader(), devEval,
                List.of());

        assertThat(service.files()).extracting(EvalFile::name)
                .contains("decoy.yaml")
                .doesNotContain("questions-home-assistant.yaml");
    }

    @Test
    void marksOnlyQuestionSetsAsRunnable(@TempDir Path home, @TempDir Path devEval)
            throws Exception {
        Files.writeString(devEval.resolve("valid.yaml"),
                "version: 1\nquestions:\n  - id: q1\n");
        Files.writeString(devEval.resolve("probes.yaml"),
                "version: 1\nprobes:\n  - id: p1\n");
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(0L), new EvalSetLoader(), devEval,
                List.of("questions-home-assistant.yaml"));

        assertThat(service.files())
                .filteredOn(file -> file.name().equals("valid.yaml"))
                .extracting(EvalFile::runnable)
                .containsExactly(true);
        assertThat(service.files())
                .filteredOn(file -> file.name().equals("probes.yaml"))
                .extracting(EvalFile::runnable)
                .containsExactly(false);
        assertThat(service.files())
                .filteredOn(file -> file.name().equals("questions-home-assistant.yaml"))
                .extracting(EvalFile::runnable)
                .containsExactly(true);
    }

    @Test
    void productionConstructorIncludesHomeAssistantSet(@TempDir Path home) throws Exception {
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(0L), new EvalSetLoader());

        assertThat(service.files()).extracting(EvalFile::name)
                .contains("questions-home-assistant.yaml");
    }

    @Test
    void groupsQuestionsByProductAndKeepsProductsWithoutQuestions(@TempDir Path home,
            @TempDir Path devEval) throws Exception {
        Files.writeString(devEval.resolve("cics.yaml"), """
                version: 1
                questions:
                  - id: c1
                    question: "What is a COMMAREA?"
                    category: en-natural
                    source: ibm-cics
                    product: cics
                    external_id: cics.html
                  - id: c2
                    question: "How does CICS handle locks?"
                    category: en-natural
                    source: ibm-cics
                    product: cics
                    external_id: cics.html
                  - id: d1
                    question: "How do I start DB2?"
                    category: en-natural
                    source: ibm-db2
                    product: db2
                    external_id: db2.html
                """);
        Files.writeString(devEval.resolve("probes.yaml"),
                "version: 1\nprobes:\n  - id: p1\n");
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(6L), new EvalSetLoader(), devEval,
                List.of());

        List<ProductCoverage> coverage = service.productCoverage();

        assertThat(coverage).filteredOn(row -> row.product().equals("cics"))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.questions()).isEqualTo(2);
                    assertThat(row.sets()).containsExactly("cics.yaml");
                    assertThat(row.documents()).isEqualTo(6);
                });
        assertThat(coverage).filteredOn(row -> row.product().equals("db2-luw"))
                .singleElement().extracting(ProductCoverage::questions).isEqualTo(1);
        assertThat(coverage).filteredOn(row -> row.product().equals("db2-zos"))
                .singleElement().extracting(ProductCoverage::questions).isEqualTo(1);
        assertThat(coverage).filteredOn(row -> row.product().equals("docker"))
                .singleElement().satisfies(row -> {
                    assertThat(row.questions()).isZero();
                    assertThat(row.sets()).isEmpty();
                });
    }

    @Test
    void questionsLoadsABundledSetWithoutCopyingIt(@TempDir Path home,
            @TempDir Path devEval) throws Exception {
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(0L), new EvalSetLoader(), devEval,
                List.of("questions-home-assistant.yaml"));

        assertThat(service.questions("questions-home-assistant.yaml").questions()).isNotEmpty();
        assertThat(Files.exists(home.resolve("eval/questions-home-assistant.yaml"))).isFalse();
    }

    @Test
    void questionsLoadsAHomeSet(@TempDir Path home) throws Exception {
        Path eval = Files.createDirectories(home.resolve("eval"));
        Files.writeString(eval.resolve("agent.yaml"), """
                version: 1
                questions:
                  - id: q1
                    question: "What is a COMMAREA?"
                    category: en-natural
                    source: ibm-cics
                    product: cics
                    external_id: cics.html
                """);
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(0L), new EvalSetLoader());

        assertThat(service.questions("agent.yaml").questions())
                .singleElement()
                .satisfies(question -> assertThat(question.id()).isEqualTo("q1"));
    }

    @Test
    void questionsRejectsPathTraversalBeforeResolving(@TempDir Path home) {
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(0L), new EvalSetLoader());

        assertThatThrownBy(() -> service.questions("../questions.yaml"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("must match");
        assertThatThrownBy(() -> service.questions("a..yaml"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid eval set name");
    }

    @Test
    void questionsRejectsUnknownSet(@TempDir Path home) {
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), documents(0L), new EvalSetLoader());

        assertThatThrownBy(() -> service.questions("does-not-exist.yaml"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Unknown eval set");
    }

    private static DocumentRepository documents(long activeDocuments) {
        DocumentRepository documents = mock(DocumentRepository.class);
        when(documents.findDistinctProducts()).thenReturn(List.of("cics", "db2-luw", "db2-zos",
                "docker"));
        when(documents.countSummaries(isNull(), anyList(), isNull(), eq(DocumentStatus.ACTIVE)))
                .thenReturn(activeDocuments);
        return documents;
    }

    private static KbProperties properties(Path home) {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        return properties;
    }
}
