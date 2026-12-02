package io.github.dkruempe.kb.eval;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;

/**
 * Root of an answerability probe file. {@code version} is reserved for future
 * format changes; the loader assigns missing probe ids.
 */
@JsonIgnoreProperties(ignoreUnknown = false)
public record AnswerabilityProbeSet(Integer version, List<AnswerabilityProbe> probes) {

    public AnswerabilityProbeSet {
        if (probes == null || probes.isEmpty()) {
            throw new IllegalArgumentException("probes must not be empty");
        }
        probes = List.copyOf(probes);
    }
}
