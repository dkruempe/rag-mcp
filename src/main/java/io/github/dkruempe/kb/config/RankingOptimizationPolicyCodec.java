package io.github.dkruempe.kb.config;

import java.nio.charset.StandardCharsets;

import tools.jackson.core.JacksonException;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;
import org.springframework.stereotype.Component;

/** Parses/validates the optimizer policy JSON; unknown keys are rejected. */
@Component
public class RankingOptimizationPolicyCodec {

    static final int MAX_BYTES = 64 * 1024;

    private final ObjectMapper mapper = JsonMapper.builder()
            .enable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    public RankingOptimizationPolicy parse(String json) {
        if (json == null || json.isBlank()) {
            throw new IllegalArgumentException("Optimizer policy JSON is empty");
        }
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) {
            throw new IllegalArgumentException("Optimizer policy is larger than " + MAX_BYTES
                    + " bytes");
        }
        RankingOptimizationPolicy policy;
        try {
            policy = mapper.readValue(json, RankingOptimizationPolicy.class);
        } catch (JacksonException e) {
            throw new IllegalArgumentException(
                    "Invalid optimizer policy JSON: " + e.getOriginalMessage(), e);
        }
        if (policy == null) {
            throw new IllegalArgumentException("Optimizer policy JSON is empty");
        }
        policy.validate();
        return policy;
    }

    public String write(RankingOptimizationPolicy policy) {
        policy.validate();
        try {
            return mapper.writeValueAsString(policy);
        } catch (JacksonException e) {
            throw new IllegalArgumentException("Cannot write optimizer policy JSON", e);
        }
    }
}
