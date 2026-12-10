package io.github.dkruempe.kb.admin;

import io.github.dkruempe.kb.admin.AdminEvalService.EvalFile;
import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class AdminEvalServiceTest {

    @Test
    void listsInjectedBundledSetNextToTheDevDirectory(@TempDir Path home,
            @TempDir Path devEval) throws Exception {
        Files.writeString(devEval.resolve("decoy.yaml"), "questions: []");
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), devEval,
                List.of("questions-home-assistant.yaml"));

        assertThat(service.files()).extracting(EvalFile::name)
                .contains("decoy.yaml", "questions-home-assistant.yaml");
    }

    @Test
    void excludesBundledSetsThatAreNotInjected(@TempDir Path home,
            @TempDir Path devEval) throws Exception {
        Files.writeString(devEval.resolve("decoy.yaml"), "questions: []");
        AdminEvalService service = new AdminEvalService(properties(home),
                mock(AdminJobService.class), devEval, List.of());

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
                mock(AdminJobService.class), devEval,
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
                mock(AdminJobService.class));

        assertThat(service.files()).extracting(EvalFile::name)
                .contains("questions-home-assistant.yaml");
    }

    private static KbProperties properties(Path home) {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        return properties;
    }
}
