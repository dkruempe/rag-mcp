package io.github.dkruempe.kb.answer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import io.github.dkruempe.kb.search.DocumentService;
import io.github.dkruempe.kb.search.SearchService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class AnswerReviewServiceTest {

    @Test
    void theDefaultReviewSetIsFiftyQuestionsAcrossProducts() {
        EvalSetLoader loader = new EvalSetLoader();
        EvalQuestionSet set = loader.load(Path.of(
                "src/main/resources/eval/questions-answer-review.yaml"));

        assertThat(set.questions()).hasSize(50);
        assertThat(set.questions()).extracting(question -> question.product())
                .contains("db2-luw", "spring-boot", "spring-batch", "postgresql", "docker",
                        "kubernetes", "maven", "gradle", "typescript", "junit");
        assertThat(set.questions()).extracting(question -> question.id()).doesNotHaveDuplicates();
    }

    @Test
    void theDefaultResourceLoadsFromTheClasspathOutsideARepositoryCheckout() {
        AnswerReviewService service = new AnswerReviewService(
                mock(AnswerService.class), new EvalSetLoader(), new KbProperties());

        EvalQuestionSet set = service.loadQuestions(
                Path.of("eval/questions-answer-review.yaml").toAbsolutePath(),
                "eval/questions-answer-review.yaml");

        assertThat(set.questions()).hasSize(50);
    }

    @Test
    void theReviewPackageContainsOneEntryPerQuestionAndAnEmptyScoreSheet(
            @TempDir Path outputDir) throws Exception {
        AnswerService answers = mock(AnswerService.class);
        when(answers.available()).thenReturn(true);
        when(answers.providerId()).thenReturn("test");
        AnswerVerifier.Verification verification = new AnswerVerifier.Verification(
                true, 1.0, List.of(), List.of());
        when(answers.answer(anyString(), anyInt(), nullable(String.class))).thenReturn(
                new AnswerResult(true, false, "Answer [42:L1-L2].", List.of("[42:L1-L2]"),
                        verification, "test", "model", 12,
                        List.of(new Evidence(7L, 42L, "Manual", "[42:L1-L2]", "Evidence"))));
        KbProperties properties = new KbProperties();
        properties.getAnswer().setReviewDir(outputDir.toString());
        properties.getAnswer().setReviewLimit(50);
        AnswerReviewService service = new AnswerReviewService(
                answers, new EvalSetLoader(), properties);

        AnswerReviewService.Package review = service.run();

        assertThat(review.questions()).isEqualTo(50);
        assertThat(review.entries()).hasSize(50);
        assertThat(review.answerable()).isEqualTo(50);
        assertThat(Files.readAllLines(review.jsonl())).hasSize(50);
        String markdown = Files.readString(review.markdown());
        assertThat(markdown).contains("Questions: 50")
                .contains("citation_precision")
                .contains("unsupported");
    }

    @Test
    void theModeRefusesToRunWithoutAReachableProvider() {
        AnswerService answers = mock(AnswerService.class);
        when(answers.available()).thenReturn(false);
        when(answers.providerId()).thenReturn("ollama");
        AnswerReviewService service = new AnswerReviewService(
                answers, new EvalSetLoader(), new KbProperties());

        assertThatThrownBy(service::run)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("no reachable answer provider");
    }
}
