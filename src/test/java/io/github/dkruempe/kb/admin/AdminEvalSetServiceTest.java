package io.github.dkruempe.kb.admin;

import java.nio.file.Path;

import io.github.dkruempe.kb.config.KbProperties;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AdminEvalSetServiceTest {

    @TempDir
    Path home;

    @Test
    void savesAndListsAValidatedSetUnderTheHome() throws Exception {
        AdminEvalSetService service = service();
        AdminEvalSetService.EvalSet saved = service.save("custom.yaml",
                "version: 1\nquestions:\n  - id: example\n    question: \"Example question?\"\n    category: en-natural\n    source: example\n    product: example\n    external_id: example.html\n");

        assertThat(saved.name()).isEqualTo("custom.yaml");
        assertThat(service.list()).extracting(AdminEvalSetService.EvalSet::name)
                .containsExactly("custom.yaml");
        assertThat(home.resolve("eval/custom.yaml")).exists();
    }

    @Test
    void rejectsInvalidNamesAndInvalidYaml() {
        AdminEvalSetService service = service();

        assertThatThrownBy(() -> service.save("../escape.yaml", "version: 1\nquestions:\n  - id: example\n    question: \"Example question?\"\n    category: en-natural\n    source: example\n    product: example\n    external_id: example.html\n"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.save("broken.yaml", "questions: [\n"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void deletesAnExistingSetAndRejectsEscapingNames() throws Exception {
        AdminEvalSetService service = service();
        service.save("custom.yaml",
                "version: 1\nquestions:\n  - id: example\n    question: \"Example question?\"\n    category: en-natural\n    source: example\n    product: example\n    external_id: example.html\n");

        assertThatThrownBy(() -> service.delete("../escape.yaml"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> service.delete("missing.yaml"))
                .isInstanceOf(IllegalArgumentException.class);

        service.delete("custom.yaml");

        assertThat(home.resolve("eval/custom.yaml")).doesNotExist();
        assertThat(service.list()).isEmpty();
    }

    private AdminEvalSetService service() {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        return new AdminEvalSetService(properties);
    }
}
