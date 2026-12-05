package io.github.dkruempe.kb.eval;

import tools.jackson.core.JacksonException;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.PropertyNamingStrategies;
import org.springframework.stereotype.Component;
import tools.jackson.dataformat.yaml.YAMLMapper;

/**
 * Reads a YAML evaluation set. Unknown properties are rejected so that typos
 * ({@code heading_contain} instead of {@code heading_contains}) fail loudly
 * instead of silently weakening the gold set.
 */
@Component
public class EvalSetLoader {

    private final ObjectMapper mapper;

    public EvalSetLoader() {
        this.mapper = YAMLMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    public EvalQuestionSet load(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new EvalException("Evaluation file not found: " + file.toAbsolutePath());
        }
        EvalQuestionSet raw;
        try {
            raw = mapper.readValue(file.toFile(), EvalQuestionSet.class);
        } catch (JacksonException e) {
            throw new EvalException("Cannot read evaluation file " + file + ": " + e.getMessage(), e);
        }
        return withGeneratedIds(raw);
    }

    private static EvalQuestionSet withGeneratedIds(EvalQuestionSet raw) {
        List<EvalQuestion> questions = new ArrayList<>(raw.questions().size());
        Set<String> ids = new HashSet<>();
        for (int index = 0; index < raw.questions().size(); index++) {
            EvalQuestion question = raw.questions().get(index);
            String id = question.id() == null || question.id().isBlank()
                    ? String.format("q-%02d", index + 1)
                    : question.id().strip();
            if (!ids.add(id)) {
                throw new EvalException("Duplicate question id '" + id + "'");
            }
            questions.add(new EvalQuestion(id, question.question(), question.category(),
                    question.source(), question.product(), question.externalId(),
                    question.titleRegex(), question.headingContains(), question.mustContainTerms(),
                    question.activateVia()));
        }
        int version = raw.version() == null ? 1 : raw.version();
        return new EvalQuestionSet(version, questions);
    }
}
