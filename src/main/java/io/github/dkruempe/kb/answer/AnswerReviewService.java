package io.github.dkruempe.kb.answer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import io.github.dkruempe.kb.config.KbProperties;
import io.github.dkruempe.kb.eval.EvalQuestion;
import io.github.dkruempe.kb.eval.EvalQuestionSet;
import io.github.dkruempe.kb.eval.EvalSetLoader;
import org.springframework.stereotype.Service;

/**
 * Produces the answer-synthesis review package: one row per question with the
 * generated answer, its citations, the verifier verdict and the evidence it was
 * allowed to use. The package is the input for an independent human review; the
 * service never scores itself and never flips {@code kb_answer} on.
 *
 * <p>Answer quality gates (citation precision ≥ 90 %, unsupported claims ≤ 5 %,
 * reliable abstention) are measured on this package by a reviewer, not by the
 * model. Without a configured local provider the mode refuses to run instead of
 * inventing numbers.</p>
 */
@Service
public class AnswerReviewService {

    private final AnswerService answers;
    private final EvalSetLoader loader;
    private final KbProperties properties;

    public AnswerReviewService(AnswerService answers, EvalSetLoader loader,
            KbProperties properties) {
        this.answers = answers;
        this.loader = loader;
        this.properties = properties;
    }

    public record Entry(String id, String question, String product, boolean answerable,
            String answer, List<String> citations, boolean verificationPassed,
            String verificationReason, List<Evidence> evidence) {
    }

    public record Package(String provider, String model, int questions, int answerable,
            int abstained, List<Entry> entries, Path jsonl, Path markdown) {
    }

    /** Runs the review against the configured provider; unavailable providers are an error. */
    public Package run() throws IOException {
        if (!answers.available()) {
            throw new IllegalStateException("no reachable answer provider is configured "
                    + "(kb.answer.provider=" + answers.providerId() + ")");
        }
        KbProperties.Answer answer = properties.getAnswer();
        Path file = Path.of(answer.getReviewFile()).toAbsolutePath().normalize();
        List<EvalQuestion> questions = loadQuestions(file, answer.getReviewFile()).questions();
        int limit = Math.max(1, Math.min(200, answer.getReviewLimit()));
        List<Entry> entries = new ArrayList<>();
        int answerable = 0;
        int abstained = 0;
        for (EvalQuestion question : questions.stream().limit(limit).toList()) {
            AnswerResult result = answers.answer(question.question(), 5, question.product());
            if (result.answerable()) {
                answerable++;
            } else {
                abstained++;
            }
            entries.add(new Entry(question.id(), question.question(), question.product(),
                    result.answerable(), result.answer(), result.citations(),
                    result.verification() != null && result.verification().passed(),
                    result.verification() == null ? ""
                            : String.join("; ", result.verification().reasons()),
                    result.evidence()));
        }
        Path dir = answer.getReviewDir() == null || answer.getReviewDir().isBlank()
                ? Path.of(properties.getHome()).toAbsolutePath().normalize()
                        .resolve("eval/answer-review")
                : Path.of(answer.getReviewDir()).toAbsolutePath().normalize();
        Files.createDirectories(dir);
        Path jsonl = dir.resolve("answer-review.jsonl");
        Path markdown = dir.resolve("answer-review.md");
        StringBuilder json = new StringBuilder();
        for (Entry entry : entries) {
            json.append('{')
                    .append("\"id\":\"").append(escape(entry.id())).append("\",")
                    .append("\"question\":\"").append(escape(entry.question())).append("\",")
                    .append("\"product\":")
                    .append(entry.product() == null ? "null"
                            : "\"" + escape(entry.product()) + "\"").append(',')
                    .append("\"answerable\":").append(entry.answerable()).append(',')
                    .append("\"answer\":\"").append(escape(entry.answer())).append("\",")
                    .append("\"citations\":").append(array(entry.citations())).append(',')
                    .append("\"verification_passed\":").append(entry.verificationPassed())
                    .append(',')
                    .append("\"verification_reason\":\"")
                    .append(escape(entry.verificationReason())).append("\",")
                    .append("\"evidence\":").append(evidenceJson(entry.evidence()))
                    .append("}\n");
        }
        Files.writeString(jsonl, json.toString());
        Files.writeString(markdown, render(entries, answerable, abstained,
                answers.providerId(), answer.getModel()));
        return new Package(answers.providerId(), answer.getModel(), entries.size(), answerable,
                abstained, List.copyOf(entries), jsonl, markdown);
    }

    /**
     * A filesystem path wins (operator-supplied file or repository checkout);
     * the default {@code eval/...} resource is also loadable from the packaged
     * jar so {@code --kb.mode=answer-eval} works outside the repository root.
     */
    EvalQuestionSet loadQuestions(Path file, String configured) {
        if (Files.isRegularFile(file)) {
            return loader.load(file);
        }
        String name = configured == null ? "" : configured.replace('\\', '/').strip();
        if (!name.isEmpty() && !name.startsWith("/") && !name.contains(":")) {
            String resource = name.startsWith("eval/") ? name : "eval/" + name;
            java.io.InputStream stream = AnswerReviewService.class.getClassLoader()
                    .getResourceAsStream(resource);
            if (stream != null) {
                return loader.load(stream, "classpath:" + resource);
            }
        }
        return loader.load(file);
    }

    /**
     * Review sheet with the empty scoring columns a human fills in. The gate
     * numbers stay empty until a reviewer has scored every row.
     */
    private static String render(List<Entry> entries, int answerable, int abstained,
            String provider, String model) {
        StringBuilder markdown = new StringBuilder();
        markdown.append("# Answer synthesis review\n\n");
        markdown.append("Provider: ").append(provider == null ? "" : provider)
                .append(" · model: ").append(model == null ? "" : model)
                .append(" · temperature: 0\n\n");
        markdown.append("Questions: ").append(entries.size()).append(" · answerable: ")
                .append(answerable).append(" · abstained: ").append(abstained).append("\n\n");
        markdown.append("Score each row independently: citation_precision (0-1), "
                + "unsupported_claims (count), numbers_ok (yes/no), complete (0-1), "
                + "abstention_ok (yes/no). Release thresholds: citation precision ≥ 0.90, "
                + "unsupported ≤ 0.05, reliable abstention, no critical security finding.\n\n");
        markdown.append("| id | question | answerable | citations | verification | "
                + "citation_precision | unsupported | complete | notes |\n");
        markdown.append("|---|---|---|---|---|---|---|---|---|\n");
        for (Entry entry : entries) {
            markdown.append("| ").append(cell(entry.id()))
                    .append(" | ").append(cell(entry.question()))
                    .append(" | ").append(entry.answerable())
                    .append(" | ").append(entry.citations().size())
                    .append(" | ").append(entry.verificationPassed() ? "pass" : "fail")
                    .append(" | | | | |\n");
            markdown.append("\n> ").append(cell(entry.answer())).append("\n");
        }
        return markdown.toString();
    }

    private static String evidenceJson(List<Evidence> evidence) {
        StringBuilder json = new StringBuilder("[");
        for (int index = 0; index < evidence.size(); index++) {
            Evidence item = evidence.get(index);
            if (index > 0) {
                json.append(',');
            }
            json.append('{')
                    .append("\"chunk_id\":").append(item.chunkId()).append(',')
                    .append("\"doc_id\":").append(item.docId()).append(',')
                    .append("\"title\":\"").append(escape(item.title())).append("\",")
                    .append("\"citation\":\"").append(escape(item.citation())).append("\",")
                    .append("\"text\":\"").append(escape(truncate(item.text(), 2000)))
                    .append("\"}");
        }
        return json.append(']').toString();
    }

    private static String array(List<String> values) {
        StringBuilder json = new StringBuilder("[");
        for (int index = 0; index < values.size(); index++) {
            if (index > 0) {
                json.append(',');
            }
            json.append('"').append(escape(values.get(index))).append('"');
        }
        return json.append(']').toString();
    }

    private static String truncate(String value, int max) {
        if (value == null) {
            return "";
        }
        return value.length() <= max ? value : value.substring(0, max);
    }

    private static String cell(String value) {
        return value == null ? "" : value.replace("|", "\\|").replace("\n", " ");
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"")
                .replace("\n", "\\n").replace("\r", "");
    }
}
