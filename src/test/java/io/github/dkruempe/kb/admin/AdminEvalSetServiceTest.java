package io.github.dkruempe.kb.admin;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSetLoader;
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

    @Test
    void appendCreatesTheSetAndAppendsFurtherBlocks() throws Exception {
        AdminEvalSetService service = service();

        service.append("custom.yaml", "q1", block("q1"));
        service.append("custom.yaml", "q2", block("q2"));

        EvalQuestionSet saved = new EvalSetLoader().load(home.resolve("eval/custom.yaml"));
        assertThat(saved.questions()).extracting(question -> question.id())
                .containsExactly("q1", "q2");
        assertThatThrownBy(() -> service.append("custom.yaml", "q1", block("q1")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("already exists");
    }

    @Test
    void concurrentAppendsSerializeUnderTheServiceLock() throws Exception {
        AdminEvalSetService service = service();
        int count = 8;
        ExecutorService pool = Executors.newFixedThreadPool(count);
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < count; i++) {
                String id = "q" + i;
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    service.append("custom.yaml", id, block(id));
                    return null;
                }));
            }
            assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
            start.countDown();
            for (Future<?> future : futures) {
                future.get(30, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        EvalQuestionSet saved = new EvalSetLoader().load(home.resolve("eval/custom.yaml"));
        assertThat(saved.questions()).hasSize(count)
                .extracting(question -> question.id())
                .containsExactlyInAnyOrderElementsOf(
                        java.util.stream.IntStream.range(0, count)
                                .mapToObj(i -> "q" + i).toList());
    }

    private static String block(String id) {
        return "  - id: " + id + "\n"
                + "    question: \"Question " + id + "?\"\n"
                + "    category: en-natural\n"
                + "    source: example\n"
                + "    product: example\n"
                + "    external_id: example.html\n";
    }

    private AdminEvalSetService service() {
        KbProperties properties = new KbProperties();
        properties.setHome(home.toString());
        return new AdminEvalSetService(properties);
    }
}
