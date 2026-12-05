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
 * Reads the negative probes for the answerability gate. Unknown properties are
 * rejected so that typos ({@code anchor_term} instead of {@code anchor_terms})
 * fail loudly instead of silently weakening the probe set.
 */
@Component
public class AnswerabilityProbeLoader {

    private final ObjectMapper mapper;

    public AnswerabilityProbeLoader() {
        this.mapper = YAMLMapper.builder()
                .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
                .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
                .build();
    }

    public AnswerabilityProbeSet load(Path file) {
        if (!Files.isRegularFile(file)) {
            throw new EvalException("Answerability probe file not found: " + file.toAbsolutePath());
        }
        AnswerabilityProbeSet raw;
        try {
            raw = mapper.readValue(file.toFile(), AnswerabilityProbeSet.class);
        } catch (JacksonException e) {
            throw new EvalException(
                    "Cannot read answerability probe file " + file + ": " + e.getMessage(), e);
        }
        return withGeneratedIds(raw);
    }

    private static AnswerabilityProbeSet withGeneratedIds(AnswerabilityProbeSet raw) {
        List<AnswerabilityProbe> probes = new ArrayList<>(raw.probes().size());
        Set<String> ids = new HashSet<>();
        for (int index = 0; index < raw.probes().size(); index++) {
            AnswerabilityProbe probe = raw.probes().get(index);
            String id = probe.id() == null || probe.id().isBlank()
                    ? String.format("p-%02d", index + 1)
                    : probe.id().strip();
            if (!ids.add(id)) {
                throw new EvalException("Duplicate probe id '" + id + "'");
            }
            probes.add(new AnswerabilityProbe(id, probe.question(), probe.kind(), probe.lang(),
                    probe.product(), probe.anchorTerms(), probe.why()));
        }
        int version = raw.version() == null ? 1 : raw.version();
        return new AnswerabilityProbeSet(version, probes);
    }
}
